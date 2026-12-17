package ui.clickupservice.banktransction

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.*
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.bankexport.service.BankExportService
import ui.clickupservice.banktransction.service.BankTransactionSyncService
import ui.clickupservice.banktransction.service.LoanPaymentDatePolicy
import ui.clickupservice.banktransction.service.LoanPaymentMatcher
import ui.clickupservice.shared.extension.toDate
import ui.clickupservice.sheet.service.UICashSheetService
import ui.clickupservice.taskreminder.data.LoanTask
import ui.clickupservice.taskreminder.data.PaymentTask
import ui.clickupservice.taskreminder.data.Tasks
import ui.clickupservice.taskreminder.service.TaskService
import java.math.BigDecimal
import java.time.LocalDate

class BankTransactionSyncServiceTest {

    private val taskService = mock(TaskService::class.java)
    private val uiCashSheetService = mock(UICashSheetService::class.java)
    private val service = BankTransactionSyncService(taskService, uiCashSheetService, LoanPaymentMatcher(LoanPaymentDatePolicy()))
    private val bankExportService = BankExportService()

    val csv = """
            Bank Account,Date,Narrative,Debit Amount,Credit Amount
            000000508462,01/01/2026,Debit payment,123.45,
            000000159960,02/01/2026,Credit payment,,456.78
            000000537677,03/01/2026,Zero row,,
        """.trimIndent()

    // Characterization tests: preserve current behavior, including surprising matches,
    // until the corresponding business rules are deliberately changed.

    @Nested
    @DisplayName("Payment matching")
    inner class PaymentMatching {

        @ParameterizedTest(name = "payment due {0}, paid {1}: matches={2}")
        @CsvSource(
            "2026-10-30, 2026-10-30, true",
            "2026-10-31, 2026-10-31, true",
            "2026-11-01, 2026-11-01, true",
            "2026-10-31, 2026-11-02, true",
            "2026-11-01, 2026-11-02, true",
            "2026-10-30, 2026-11-02, false",
            "2026-11-02, 2026-11-03, false",
            "2026-10-31, 2026-10-30, false",
            "2026-10-31, 2026-11-01, false",
            "2026-11-01, 2026-11-03, false"
        )
        fun acceptsExactDatesAndMondayAfterWeekend(due: LocalDate, paid: LocalDate, matches: Boolean) {
            val payment = paymentTask("payment", "cf3-bundaberg", due, "40905.860")
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(payment))

            assertEquals(if (matches) 1 else 0,
                service.syncBankTransactions(listOf(debitTransaction("CF3", paid, "40905.86"))))

            assertPaidTasks(*if (matches) arrayOf("payment") else emptyArray())
            assertEquals(due.toDate(), payment.task.dueDate)
            verify(uiCashSheetService).syncPlannedPayments()
        }

        @ParameterizedTest
        @CsvSource("CF, 100.00", "BAB, 100.01")
        fun rejectsDifferentEntityOrAmount(entity: String, amount: String) {
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(
                paymentTask("payment", "bab", LocalDate.of(2026, 11, 1), "100.00")
            ))
            assertEquals(0, service.syncBankTransactions(listOf(
                debitTransaction(entity, LocalDate.of(2026, 11, 2), amount)
            )))
            assertPaidTasks()
        }

        @ParameterizedTest
        @ValueSource(strings = ["2026-11-01", "2026-11-02"])
        fun skipsAmbiguousWeekendAndExactMatches(secondDueDate: LocalDate) {
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(
                paymentTask("first", "bab", LocalDate.of(2026, 11, 1), "100.00"),
                paymentTask("second", "bab", secondDueDate, "100.00")
            ))
            assertEquals(0, service.syncBankTransactions(listOf(
                debitTransaction("BAB", LocalDate.of(2026, 11, 2), "100.00")
            )))
            assertPaidTasks()
        }

        @Test
        fun doesNotPayAlreadyPaidTasksOrReuseTasksWithinImport() {
            val due = LocalDate.of(2026, 11, 1)
            val paidTask = paymentTask("already-paid", "bab", due, "100.00").apply {
                task.taskStatus = "paid"
            }
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(
                paidTask, paymentTask("payment", "bab", due, "100.00")
            ))
            assertEquals(1, service.syncBankTransactions(listOf(
                debitTransaction("BAB", due, "100.00"),
                debitTransaction("BAB", due.plusDays(1), "100.00"),
                debitTransaction("BAB", due.plusDays(1), "100.00")
            )))
            assertPaidTasks("payment")
        }

        @Test
        fun syncBankTransactions() {

            `when`(taskService.getLoanTasks()).thenReturn(
                listOf(
                    loanTask("loan-1", "bab", loan = "100000", payment = "111.11"),
                    loanTask("loan-2", "cf-bribie", loan = "200000", payment = "222.22")
                )
            )
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(
                listOf(
                    paymentTask("payment-1", "bab", LocalDate.of(2026, 1, 1), "123.45"),
                    paymentTask("refund-2", "cf-bribie", LocalDate.of(2026, 1, 2), "-456.78")
                )
            )

            bankExportService.readDebitTransactions(csv.byteInputStream()).let {
                service.syncBankTransactions(it)
            }

            verify(taskService).getLoanTasks()
            verify(taskService).getPlannedPaymentTasks()
            assertPaidTasks("payment-1", "refund-2")
            verify(uiCashSheetService).syncPlannedPayments()

        }

        @Test
        fun oneTransactionCanPayBothAnOrdinaryPaymentAndALoan() {
            val date = LocalDate.of(2026, 1, 5)
            `when`(taskService.getLoanTasks()).thenReturn(listOf(
                loanTask("loan", "bab", date, "100000", "100.00")
            ))
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(
                paymentTask("payment", "bab", date, "100.00")
            ))

            assertEquals(2, service.syncBankTransactions(listOf(debitTransaction("BAB", date, "100.00"))))

            assertPaidTasks("payment", "loan", inOrder = true)
            verify(uiCashSheetService).syncPlannedPayments()
        }
    }

    @Nested
    @DisplayName("Due-date matching")
    inner class DueDateMatching {

        @Test
        fun syncBankTransactionsMatchesLoanPaymentOnNextBusinessDay() {
            // A second task with the same due date and loan value prevents both grouped
            // rules from matching. With no bank and a date away from month-end, only the individual
            // next-business-day rule can select loan-1.
            assertLoanMatches(listOf(
                loanTask("loan-1", "bab", LocalDate.of(2026, 1, 2), "100000", "123.45"),
                loanTask("same-group", "bab", LocalDate.of(2026, 1, 2), "100000", "200.00"),
                loanTask("other-entity", "cf-bribie", LocalDate.of(2026, 1, 2), "200000", "456.78")
            ), LocalDate.of(2026, 1, 5), "123.45", "loan-1")
        }

        @Test
        fun syncBankTransactionsMatchesCombinedLoanPaymentOnDueDate() {

            `when`(taskService.getLoanTasks()).thenReturn(
                listOf(
                    loanTask("loan-1", "bab", LocalDate.of(2026, 1, 15), "100000", "123.45"),
                    loanTask("loan-2", "bab", LocalDate.of(2026, 1, 15), "200000", "456.78"),
                    loanTask("loan-3", "cf-bribie", LocalDate.of(2026, 1, 15), "300000", "100.00")
                )
            )
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())

            service.syncBankTransactions(
                listOf(
                    debitTransaction("BAB", LocalDate.of(2026, 1, 15), "580.23")
                )
            )

            assertPaidTasks("loan-1", "loan-2")
        }

        @ParameterizedTest(name = "due {0}: paid on previous Friday without changing due date")
        @ValueSource(strings = ["2026-10-31", "2026-11-01"])
        fun matchesWeekendPaymentOnPreviousFriday(dueDate: LocalDate) {
            val loan = loanTask("weekend", "bab", dueDate, "100000", "123.45")
            assertLoanMatches(listOf(loan), LocalDate.of(2026, 10, 30), "123.45", "weekend")
            assertEquals(dueDate.toDate(), loan.task.dueDate)
        }

        @Test
        fun matchesCombinedSundayPaymentsOnPreviousFriday() {
            assertLoanMatches(listOf(
                loanTask("first", "bab", LocalDate.of(2026, 11, 1), "100000", "123.45"),
                loanTask("second", "bab", LocalDate.of(2026, 11, 1), "200000", "456.78"),
                loanTask("other-entity", "cf-bribie", LocalDate.of(2026, 11, 1), "300000", "580.23")
            ), LocalDate.of(2026, 10, 30), "580.23", "first", "second")
        }

        @Test
        fun rejectsThursdayBeforeSundayDueDate() {
            assertLoanMatches(listOf(
                loanTask("sunday", "bab", LocalDate.of(2026, 11, 1), "100000", "123.45")
            ), LocalDate.of(2026, 10, 29), "123.45")
        }

        @Test
        fun rejectsEarlyPaymentForWeekdayDueDate() {
            assertLoanMatches(listOf(
                loanTask("monday", "bab", LocalDate.of(2026, 11, 2), "100000", "123.45")
            ), LocalDate.of(2026, 10, 30), "123.45")
        }
    }

    @Nested
    @DisplayName("Loan grouping")
    inner class LoanGrouping {

        @Test
        fun matchesSingleLoanLaterInMonthThroughGroupedLoanWindow() {
            assertLoanMatches(listOf(
                loanTask("single", "bab", LocalDate.of(2026, 1, 5), "100000", "100.00")
            ), LocalDate.of(2026, 1, 15), "100.00", "single")
        }

        @ParameterizedTest
        @CsvSource("500000.0, 500000.0, 2", "500000.0, 500000.00, 0")
        fun loanValueGroupingIsScaleSensitive(firstLoan: String, secondLoan: String, expectedCount: Int) {
            val expectedIds = if (expectedCount == 2) arrayOf("first", "second") else emptyArray()
            // Different due dates, no bank, and a mid-month transaction isolate loan-value grouping.
            assertLoanMatches(listOf(
                loanTask("first", "bab", LocalDate.of(2026, 1, 5), firstLoan, "100.00"),
                loanTask("second", "bab", LocalDate.of(2026, 1, 6), secondLoan, "200.00")
            ), LocalDate.of(2026, 1, 15), "300.00", *expectedIds)
        }

        @Test
        fun paymentAmountComparisonIgnoresDecimalScale() {
            assertLoanMatches(listOf(
                loanTask("single", "bab", LocalDate.of(2026, 1, 5), "100000", "100.0")
            ), LocalDate.of(2026, 1, 5), "100.00", "single")
        }

        @Test
        fun matchesSameLoanAcrossWeekendDueDates() {
            assertLoanMatches(listOf(
                loanTask("saturday", "bab", LocalDate.of(2026, 10, 31), "100000", "123.45"),
                loanTask("sunday", "bab", LocalDate.of(2026, 11, 1), "100000", "456.78")
            ), LocalDate.of(2026, 10, 30), "580.23", "saturday", "sunday")
        }

        @ParameterizedTest(name = "loan window {0} to month-end of {1}, paid {2}: match={3}")
        @CsvSource(
            "2026-09-30, 2026-10-01, 2026-10-15, true",
            "2026-01-05, 2026-04-06, 2026-01-04, false",
            "2026-01-05, 2026-04-06, 2026-01-05, true",
            "2026-01-05, 2026-04-06, 2026-02-15, true",
            "2026-01-05, 2026-04-06, 2026-04-30, true",
            "2026-01-05, 2026-04-06, 2026-05-01, false"
        )
        fun matchesSameLoanAcrossMonthsWithinInclusiveWindow(
            firstDueDate: LocalDate, lastDueDate: LocalDate, date: LocalDate, matches: Boolean
        ) {
            val expectedIds = if (matches) arrayOf("first", "last") else emptyArray()
            assertLoanMatches(listOf(
                loanTask("first", "bab", firstDueDate, "500000", "123.45"),
                loanTask("last", "bab", lastDueDate, "500000", "456.78"),
                loanTask("other-loan", "bab", lastDueDate, "600000", "100.00")
            ), date, "580.23", *expectedIds)
        }

        @Test
        fun futureTaskInSameLoanGroupPreventsOtherwiseMatchingLatePayment() {
            assertLoanMatches(listOf(
                loanTask("january", "bab", LocalDate.of(2026, 1, 5), "100000", "100.00"),
                loanTask("february", "bab", LocalDate.of(2026, 2, 5), "100000", "200.00")
            ), LocalDate.of(2026, 1, 15), "100.00")
        }
    }

    @Nested
    @DisplayName("Bank grouping")
    inner class BankGrouping {

        @Test
        fun matchesSingleBankTaskEvenWhenSameLoanGroupDoesNotMatch() {
            // The second task prevents the loan-value group from totaling 100.
            // Only the singleton CBA bank group can match on January 15.
            assertLoanMatches(listOf(
                loanTask("cba", "bab", LocalDate.of(2026, 1, 5), "100000", "100.00", "CBA"),
                loanTask("nab", "bab", LocalDate.of(2026, 2, 5), "100000", "200.00", "NAB")
            ), LocalDate.of(2026, 1, 15), "100.00", "cba")
        }

        @Test
        fun matchesSameBankAcrossWeekendDueDates() {
            assertLoanMatches(listOf(
                loanTask("saturday", "bab", LocalDate.of(2026, 10, 31), "100000", "123.45", "CBA"),
                loanTask("sunday", "bab", LocalDate.of(2026, 11, 1), "200000", "456.78", "CBA"),
                loanTask("other-bank", "bab", LocalDate.of(2026, 11, 1), "300000", "999.00", "NAB")
            ), LocalDate.of(2026, 10, 30), "580.23", "saturday", "sunday")
        }

        @ParameterizedTest(name = "bank window {0} to month-end of {1}, paid {2}, third payment={3}")
        @CsvSource(
            "2026-09-30, 2026-10-01, 2026-10-15, true",
            "2026-01-05, 2026-04-06, 2026-02-15, false"
        )
        fun matchesSameBankAcrossMonthsExcludingOtherBanks(
            firstDueDate: LocalDate, lastDueDate: LocalDate, date: LocalDate, includeThirdPayment: Boolean
        ) {
            val loans = mutableListOf(
                loanTask("first", "bab", firstDueDate, "500000", "123.45", "CBA"),
                loanTask("last", "bab", lastDueDate, "600000", "456.78", "CBA"),
                loanTask("other-bank", "bab", lastDueDate, "800000", "999.00", "NAB")
            )
            if (includeThirdPayment) {
                loans.add(loanTask("third", "bab", lastDueDate, "700000", "100.00", "CBA"))
            }
            val expectedIds = if (includeThirdPayment) arrayOf("first", "last", "third") else arrayOf("first", "last")
            val amount = if (includeThirdPayment) "680.23" else "580.23"
            assertLoanMatches(loans, date, amount, *expectedIds)
        }
    }

    @Nested
    @DisplayName("Month-end matching")
    inner class MonthEndMatching {

        @Test
        fun syncBankTransactionsMatchesCombinedLoanPaymentAtEndOfMonth() {

            `when`(taskService.getLoanTasks()).thenReturn(
                listOf(
                    loanTask("loan-1", "bab", LocalDate.of(2026, 1, 15), "100000", "123.45"),
                    loanTask("loan-2", "bab", LocalDate.of(2026, 1, 20), "200000", "456.78"),
                    loanTask("loan-3", "cf-bribie", LocalDate.of(2026, 1, 20), "300000", "100.00")
                )
            )
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())

            service.syncBankTransactions(
                listOf(
                    debitTransaction("BAB", LocalDate.of(2026, 1, 30), "580.23")
                )
            )

            assertPaidTasks("loan-1", "loan-2")
        }

        @Test
        fun doesNotTreatAllNovemberPaymentsAsOctoberMonthEndPayments() {
            assertLoanMatches(listOf(
                loanTask("mid-month", "bab", LocalDate.of(2026, 11, 15), "100000", "123.45"),
                loanTask("late-month", "bab", LocalDate.of(2026, 11, 20), "200000", "456.78")
            ), LocalDate.of(2026, 10, 30), "580.23")
        }
    }

    @Nested
    @DisplayName("Ambiguity and ordering")
    inner class AmbiguityAndOrdering {

        @Test
        fun rejectsAmbiguousOctoberAndNovemberPayments() {
            assertLoanMatches(listOf(
                loanTask("october", "bab", LocalDate.of(2026, 10, 30), "100000", "123.45"),
                loanTask("november", "bab", LocalDate.of(2026, 11, 1), "100000", "123.45")
            ), LocalDate.of(2026, 10, 30), "123.45")
        }

        @Test
        fun rejectsAmbiguousCombinedPayments() {
            assertLoanMatches(listOf(
                loanTask("october-1", "bab", LocalDate.of(2026, 10, 30), "100000", "100.00"),
                loanTask("october-2", "bab", LocalDate.of(2026, 10, 30), "200000", "200.00"),
                loanTask("november-1", "bab", LocalDate.of(2026, 11, 1), "300000", "125.00"),
                loanTask("november-2", "bab", LocalDate.of(2026, 11, 1), "400000", "175.00")
            ), LocalDate.of(2026, 10, 30), "300.00")
        }

        @Test
        fun doesNotUpdateLoanTwiceForDuplicateTransactions() {
            `when`(taskService.getLoanTasks()).thenReturn(listOf(
                loanTask("november", "bab", LocalDate.of(2026, 11, 1), "100000", "123.45")
            ))
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())
            val transaction = debitTransaction("BAB", LocalDate.of(2026, 10, 30), "123.45")
            assertEquals(1, service.syncBankTransactions(listOf(transaction, transaction)))
            assertPaidTasks("november")
        }

        @ParameterizedTest
        @ValueSource(booleans = [false, true])
        fun transactionOrderChangesWhichLoansAreMatched(combinedFirst: Boolean) {
            `when`(taskService.getLoanTasks()).thenReturn(listOf(
                loanTask("first", "bab", LocalDate.of(2026, 1, 5), "100000", "100.00"),
                loanTask("second", "bab", LocalDate.of(2026, 1, 6), "100000", "200.00")
            ))
            `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())
            val individual = debitTransaction("BAB", LocalDate.of(2026, 1, 5), "100.00")
            val combined = debitTransaction("BAB", LocalDate.of(2026, 1, 15), "300.00")
            val transactions = if (combinedFirst) listOf(combined, individual) else listOf(individual, combined)
            val expectedIds = if (combinedFirst) listOf("first", "second") else listOf("first")

            assertEquals(expectedIds.size, service.syncBankTransactions(transactions))

            assertPaidTasks(*expectedIds.toTypedArray(), inOrder = true)
            verify(uiCashSheetService).syncPlannedPayments()
        }
    }

    private fun assertLoanMatches(
        loans: List<LoanTask>, date: LocalDate, amount: String, vararg expectedIds: String
    ) {
        `when`(taskService.getLoanTasks()).thenReturn(loans)
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())
        assertEquals(expectedIds.size, service.syncBankTransactions(listOf(debitTransaction("BAB", date, amount))))
        assertPaidTasks(*expectedIds)
        verify(uiCashSheetService).syncPlannedPayments()
    }

    private fun assertPaidTasks(vararg expectedIds: String, inOrder: Boolean = false) {
        val tasks = ArgumentCaptor.forClass(Tasks.Task::class.java)
        val statuses = ArgumentCaptor.forClass(String::class.java)
        // Java Mockito captors return null while registering matchers. Supply non-null
        // placeholders for Kotlin parameters; Mockito matches using the captors.
        verify(taskService, times(expectedIds.size)).updateTaskStatus(
            tasks.capture() ?: task("captured-task", "bab"),
            statuses.capture() ?: ""
        )
        assertEquals(List(expectedIds.size) { "PAID" }, statuses.allValues)
        val actualIds = tasks.allValues.map { it.id }
        assertEquals(
            if (inOrder) expectedIds.toList() else expectedIds.sorted(),
            if (inOrder) actualIds else actualIds.sorted()
        )
    }

    private fun loanTask(
        id: String,
        tag: String,
        dueDate: LocalDate = LocalDate.of(2026, 1, 1),
        loan: String,
        payment: String,
        bank: String = ""
    ): LoanTask = LoanTask(task(id, tag, dueDate), BigDecimal(loan), BigDecimal(payment), bank)

    private fun paymentTask(id: String, tag: String, dueDate: LocalDate, payment: String): PaymentTask {
        return PaymentTask(task(id, tag, dueDate), PaymentTask.Type.NA, BigDecimal(payment))
    }

    private fun task(id: String, tag: String, dueDate: LocalDate = LocalDate.of(2026, 1, 1)): Tasks.Task {
        return Tasks.Task(
            id = id,
            name = id,
            dueDate = dueDate.toDate(),
            taskStatus = "scheduled",
            tags = listOf(Tasks.Task.Tag(tag)),
            customFields = emptyList()
        )
    }

    private fun debitTransaction(entity: String, date: LocalDate, amount: String): BankTransaction {
        return BankTransaction(
            account = "",
            entity = entity,
            debitAmount = BigDecimal(amount),
            creditAmount = BigDecimal.ZERO,
            date = date
        )
    }
}

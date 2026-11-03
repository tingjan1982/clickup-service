package ui.clickupservice.banktransction

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.*
import ui.clickupservice.bankexport.data.DebitBankTransaction
import ui.clickupservice.bankexport.service.BankExportService
import ui.clickupservice.banktransction.service.BankTransactionSyncService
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
    private val service = BankTransactionSyncService(taskService, uiCashSheetService)
    private val bankExportService = BankExportService()

    val csv = """
            Bank Account,Date,Narrative,Debit Amount,Credit Amount
            000000508462,01/01/2026,Debit payment,123.45,
            000000159960,02/01/2026,Credit payment,,456.78
            000000537677,03/01/2026,Zero row,,
        """.trimIndent()

    @Test
    fun syncBankTransactions() {

        `when`(taskService.getLoanTasks()).thenReturn(
            listOf(
                loanTask("loan-1", "bab", "100000", "111.11"),
                loanTask("loan-2", "cf-bribie", "200000", "222.22")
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
        verify(taskService, times(2)).updateTaskStatus(anyTask(), eqPaidStatus())
        verify(uiCashSheetService).syncPlannedPayments()

    }

    @Test
    fun syncBankTransactionsMatchesLoanPaymentOnNextBusinessDay() {

        `when`(taskService.getLoanTasks()).thenReturn(
            listOf(
                loanTask("loan-1", "bab", LocalDate.of(2026, 1, 2), "100000", "123.45"),
                loanTask("loan-2", "cf-bribie", LocalDate.of(2026, 1, 2), "200000", "456.78")
            )
        )
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())

        service.syncBankTransactions(
            listOf(
                debitTransaction("BAB", LocalDate.of(2026, 1, 5), "123.45")
            )
        )

        verify(taskService, times(1)).updateTaskStatus(anyTask(), eqPaidStatus())
    }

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

        verify(taskService, times(2)).updateTaskStatus(anyTask(), eqPaidStatus())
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

        verify(taskService, times(2)).updateTaskStatus(anyTask(), eqPaidStatus())
    }

    @Test
    fun syncBankTransactionsMatchesSameLoanPaymentAcrossMonths() {

        `when`(taskService.getLoanTasks()).thenReturn(
            listOf(
                loanTask("loan-1", "bab", LocalDate.of(2026, 9, 30), "500000", "123.45"),
                loanTask("loan-2", "bab", LocalDate.of(2026, 10, 1), "500000", "456.78"),
                loanTask("loan-3", "bab", LocalDate.of(2026, 10, 1), "600000", "100.00")
            )
        )
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())

        service.syncBankTransactions(
            listOf(
                debitTransaction("BAB", LocalDate.of(2026, 10, 15), "580.23")
            )
        )

        verify(taskService, times(2)).updateTaskStatus(anyTask(), eqPaidStatus())
    }

    @Test
    fun syncBankTransactionsMatchesSameBankPaymentAcrossMonths() {

        `when`(taskService.getLoanTasks()).thenReturn(
            listOf(
                loanTask("loan-1", "bab", LocalDate.of(2026, 9, 30), "500000", "123.45", "CBA"),
                loanTask("loan-2", "bab", LocalDate.of(2026, 10, 1), "600000", "456.78", "CBA"),
                loanTask("loan-3", "bab", LocalDate.of(2026, 10, 1), "700000", "100.00", "CBA"),
                loanTask("loan-4", "bab", LocalDate.of(2026, 10, 1), "800000", "999.00", "NAB")
            )
        )
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())

        service.syncBankTransactions(
            listOf(
                debitTransaction("BAB", LocalDate.of(2026, 10, 15), "680.23")
            )
        )

        val taskCaptor = ArgumentCaptor.forClass(Tasks.Task::class.java)
        verify(taskService, times(3)).updateTaskStatus(captureTask(taskCaptor), eqPaidStatus())

        val updatedTaskIds = taskCaptor.allValues.map { it.id }
        assertEquals(listOf("loan-1", "loan-2", "loan-3"), updatedTaskIds)
        assertFalse(updatedTaskIds.contains("loan-4"))
    }

    @Test
    fun matchesSundayPaymentOnPreviousFridayAcrossMonths() {
        val loan = loanTask("november", "bab", LocalDate.of(2026, 11, 1), "100000", "123.45")
        assertLoanMatches(listOf(loan), LocalDate.of(2026, 10, 30), "123.45", "november")
        assertEquals(LocalDate.of(2026, 11, 1).toDate(), loan.task.dueDate)
    }

    @Test
    fun matchesSaturdayPaymentOnPreviousFriday() {
        assertLoanMatches(listOf(
            loanTask("saturday", "bab", LocalDate.of(2026, 10, 31), "100000", "123.45")
        ), LocalDate.of(2026, 10, 30), "123.45", "saturday")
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
    fun matchesSameLoanAcrossWeekendDueDates() {
        assertLoanMatches(listOf(
            loanTask("saturday", "bab", LocalDate.of(2026, 10, 31), "100000", "123.45"),
            loanTask("sunday", "bab", LocalDate.of(2026, 11, 1), "100000", "456.78")
        ), LocalDate.of(2026, 10, 30), "580.23", "saturday", "sunday")
    }

    @Test
    fun matchesSameBankAcrossWeekendDueDates() {
        assertLoanMatches(listOf(
            loanTask("saturday", "bab", LocalDate.of(2026, 10, 31), "100000", "123.45", "CBA"),
            loanTask("sunday", "bab", LocalDate.of(2026, 11, 1), "200000", "456.78", "CBA"),
            loanTask("other-bank", "bab", LocalDate.of(2026, 11, 1), "300000", "999.00", "NAB")
        ), LocalDate.of(2026, 10, 30), "580.23", "saturday", "sunday")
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
    fun doesNotTreatAllNovemberPaymentsAsOctoberMonthEndPayments() {
        assertLoanMatches(listOf(
            loanTask("mid-month", "bab", LocalDate.of(2026, 11, 15), "100000", "123.45"),
            loanTask("late-month", "bab", LocalDate.of(2026, 11, 20), "200000", "456.78")
        ), LocalDate.of(2026, 10, 30), "580.23")
    }

    @Test
    fun doesNotUpdateLoanTwiceForDuplicateTransactions() {
        `when`(taskService.getLoanTasks()).thenReturn(listOf(
            loanTask("november", "bab", LocalDate.of(2026, 11, 1), "100000", "123.45")
        ))
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())
        val transaction = debitTransaction("BAB", LocalDate.of(2026, 10, 30), "123.45")
        assertEquals(1, service.syncBankTransactions(listOf(transaction, transaction)))
        verify(taskService, times(1)).updateTaskStatus(anyTask(), eqPaidStatus())
    }

    private fun assertLoanMatches(
        loans: List<LoanTask>, date: LocalDate, amount: String, vararg expectedIds: String
    ) {
        `when`(taskService.getLoanTasks()).thenReturn(loans)
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(emptyList())
        assertEquals(expectedIds.size, service.syncBankTransactions(listOf(debitTransaction("BAB", date, amount))))
        if (expectedIds.isEmpty()) {
            verify(taskService, never()).updateTaskStatus(anyTask(), eqPaidStatus())
        } else {
            val captor = ArgumentCaptor.forClass(Tasks.Task::class.java)
            verify(taskService, times(expectedIds.size)).updateTaskStatus(captureTask(captor), eqPaidStatus())
            assertEquals(expectedIds.toSet(), captor.allValues.map { it.id }.toSet())
        }
        verify(uiCashSheetService).syncPlannedPayments()
    }

    private fun loanTask(id: String, tag: String, loan: String, payment: String): LoanTask {
        return loanTask(id, tag, LocalDate.of(2026, 1, 1), loan, payment)
    }

    private fun loanTask(id: String, tag: String, dueDate: LocalDate, loan: String, payment: String): LoanTask {
        return loanTask(id, tag, dueDate, loan, payment, null)
    }

    private fun loanTask(id: String, tag: String, dueDate: LocalDate, loan: String, payment: String, bank: String?): LoanTask {
        return LoanTask(task(id, tag, dueDate), BigDecimal(loan), BigDecimal(payment), bank.orEmpty())
    }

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

    private fun anyTask(): Tasks.Task {
        any(Tasks.Task::class.java)
        return task("any-task", "bab")
    }

    private fun captureTask(taskCaptor: ArgumentCaptor<Tasks.Task>): Tasks.Task {
        taskCaptor.capture()
        return task("captured-task", "bab")
    }

    private fun eqPaidStatus(): String {
        eq("PAID")
        return "PAID"
    }

    private fun debitTransaction(entity: String, date: LocalDate, amount: String): DebitBankTransaction {
        return DebitBankTransaction(
            account = "",
            entity = entity,
            debitAmount = BigDecimal(amount),
            creditAmount = BigDecimal.ZERO,
            date = date
        )
    }
}

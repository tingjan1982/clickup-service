package ui.clickupservice.banktransction

import org.junit.jupiter.api.Test
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.banktransction.service.LoanPaymentDatePolicy
import ui.clickupservice.banktransction.service.LoanPaymentMatcher
import ui.clickupservice.banktransction.service.LoanPaymentMatcher.*
import ui.clickupservice.shared.extension.toDate
import ui.clickupservice.taskreminder.data.LoanTask
import ui.clickupservice.taskreminder.data.Tasks
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LoanPaymentMatcherTest {
    private val matcher = LoanPaymentMatcher(LoanPaymentDatePolicy())
    private val date = LocalDate.of(2026, 1, 5)
    private val transaction = BankTransaction(
        account = "", entity = "BAB", date = date, debitAmount = BigDecimal("100.00")
    )

    @Test
    fun `multiple rules matching the same tasks produce one match retaining every reason`() {
        val candidate = candidate("loan", "100000")
        val result = assertIs<Result.Matched>(matcher.match(transaction, listOf(candidate)))

        assertEquals(listOf(candidate.task), result.match.tasks)
        assertEquals(setOf(Rule.INDIVIDUAL, Rule.SAME_DUE_DATE, Rule.SAME_LOAN_VALUE, Rule.SAME_BANK), result.match.rules)
        assertEquals("scheduled", candidate.task.task.taskStatus)
    }

    @Test
    fun `different matching task sets return ambiguity with their reasons`() {
        val first = candidate("first", "100000")
        val second = candidate("second", "200000")
        val result = assertIs<Result.Ambiguous>(matcher.match(transaction, listOf(first, second)))

        assertEquals(listOf(listOf("first"), listOf("second")), result.matches.map { match -> match.tasks.map { it.task.id } })
        result.matches.forEach { match ->
            assertEquals(setOf(Rule.INDIVIDUAL, Rule.SAME_LOAN_VALUE), match.rules)
        }
        assertEquals(listOf("scheduled", "scheduled"), listOf(first, second).map { it.task.task.taskStatus })
    }

    @Test
    fun `no matching candidates returns no match rather than ambiguity`() {
        assertEquals(Result.NoMatch, matcher.match(transaction, emptyList()))
        assertEquals(Result.NoMatch, matcher.match(transaction.copy(entity = "CF"), listOf(candidate("loan", "100000"))))
        assertEquals(Result.NoMatch, matcher.match(transaction.copy(debitAmount = BigDecimal("99.00")), listOf(candidate("loan", "100000"))))
    }

    private fun candidate(id: String, loan: String): LoanCandidate = LoanCandidate.from(
        LoanTask(
            Tasks.Task(
                id = id, name = id, dueDate = date.toDate(), taskStatus = "scheduled",
                tags = listOf(Tasks.Task.Tag("bab")), customFields = emptyList()
            ),
            BigDecimal(loan), BigDecimal("100.00"), "CBA"
        )
    )
}

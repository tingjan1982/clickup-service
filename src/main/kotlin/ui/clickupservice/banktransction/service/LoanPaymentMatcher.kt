package ui.clickupservice.banktransction.service

import org.springframework.stereotype.Component
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.shared.TagConversionUtils
import ui.clickupservice.shared.extension.toLocalDate
import ui.clickupservice.taskreminder.data.LoanTask
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/** Evaluates loan rules without fetching data, updating tasks, or logging decisions. */
@Component
class LoanPaymentMatcher(private val datePolicy: LoanPaymentDatePolicy) {
    enum class Rule { INDIVIDUAL, SAME_DUE_DATE, SAME_LOAN_VALUE, SAME_BANK, SAME_PAYMENT_MONTH }

    data class Match(val tasks: List<LoanTask>, val rules: Set<Rule>)

    sealed interface Result {
        data class Matched(val match: Match) : Result
        data class Ambiguous(val matches: List<Match>) : Result
        data object NoMatch : Result
    }

    fun match(transaction: BankTransaction, candidates: List<LoanCandidate>): Result {
        val sameEntity = candidates.filter { it.entity == transaction.entity }
        val matches = buildList {
            addAll(individualPayments(transaction, sameEntity).map { Rule.INDIVIDUAL to it })
            addAll(sameDueDatePayments(transaction, sameEntity).map { Rule.SAME_DUE_DATE to it })
            addAll(sameLoanValuePayments(transaction, sameEntity).map { Rule.SAME_LOAN_VALUE to it })
            addAll(sameBankPayments(transaction, sameEntity).map { Rule.SAME_BANK to it })
            addAll(samePaymentMonthPayments(transaction, sameEntity).map { Rule.SAME_PAYMENT_MONTH to it })
        }
        // Multiple rules identifying the same task set are one match, with all reasons retained.
        val distinctMatches = matches.groupBy { (_, tasks) -> tasks.map { it.task.task.id }.toSet() }
            .values.map { alternatives ->
                Match(alternatives.first().second.map { it.task }, alternatives.map { it.first }.toSet())
            }
        return when (distinctMatches.size) {
            0 -> Result.NoMatch
            1 -> Result.Matched(distinctMatches.single())
            else -> Result.Ambiguous(distinctMatches)
        }
    }

    private fun individualPayments(transaction: BankTransaction, tasks: List<LoanCandidate>) = tasks
        .filter { it.payment.isEqualTo(transaction.amount) }
        .filter { datePolicy.isLoanPaymentDate(transaction.date, it.dueDate) }
        .map { listOf(it) }

    private fun sameDueDatePayments(transaction: BankTransaction, tasks: List<LoanCandidate>) = tasks
        .groupBy { it.dueDate }
        .filter { (dueDate, _) -> datePolicy.isLoanPaymentDate(transaction.date, dueDate) }
        .values.filter { group -> group.sumOf { it.payment }.isEqualTo(transaction.amount) }

    private fun sameLoanValuePayments(transaction: BankTransaction, tasks: List<LoanCandidate>) = tasks
        // Preserve scale-sensitive BigDecimal grouping and whole-group totals.
        .groupBy { it.loan }.values.filter { matchesGroupWindow(transaction, it) }

    private fun sameBankPayments(transaction: BankTransaction, tasks: List<LoanCandidate>) = tasks
        .filter { it.bank.isNotBlank() }
        .groupBy { it.bank }.values.filter { matchesGroupWindow(transaction, it) }

    private fun samePaymentMonthPayments(transaction: BankTransaction, tasks: List<LoanCandidate>) = tasks
        .groupBy { it.paymentCycle }
        .filter { (cycle, _) -> datePolicy.isMonthEndPaymentDate(transaction.date, cycle) }
        .values.filter { group -> group.sumOf { it.payment }.isEqualTo(transaction.amount) }

    private fun matchesGroupWindow(transaction: BankTransaction, tasks: List<LoanCandidate>): Boolean =
        tasks.sumOf { it.payment }.isEqualTo(transaction.amount) &&
            datePolicy.isWithinPaymentWindow(transaction.date, tasks.map { it.dueDate })

    private fun BigDecimal.isEqualTo(other: BigDecimal): Boolean = compareTo(other) == 0

    data class LoanCandidate(
        val task: LoanTask,
        val entity: String,
        val dueDate: LocalDate,
        val loan: BigDecimal,
        val payment: BigDecimal,
        val bank: String,
        val paymentCycle: YearMonth
    ) {
        companion object {
            fun from(task: LoanTask): LoanCandidate {
                val dueDate = task.task.dueDate.toLocalDate()
                return LoanCandidate(
                    task,
                    TagConversionUtils.convertTag(task.task.toTagString()),
                    dueDate,
                    task.loan,
                    task.payment,
                    task.bank,
                    YearMonth.from(dueDate)
                )
            }
        }
    }
}

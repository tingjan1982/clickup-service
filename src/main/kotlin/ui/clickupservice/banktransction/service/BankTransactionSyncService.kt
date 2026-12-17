package ui.clickupservice.banktransction.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.banktransction.service.LoanPaymentMatcher.LoanCandidate
import ui.clickupservice.shared.TagConversionUtils
import ui.clickupservice.shared.extension.formatNumber
import ui.clickupservice.shared.extension.toDateFormat
import ui.clickupservice.shared.extension.toLocalDate
import ui.clickupservice.sheet.service.UICashSheetService
import ui.clickupservice.taskreminder.service.TaskService
import java.time.DayOfWeek
import java.time.LocalDate

@Service
class BankTransactionSyncService(
    private val taskService: TaskService,
    private val uiCashSheetService: UICashSheetService,
    private val loanPaymentMatcher: LoanPaymentMatcher
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun syncBankTransactions(transactions: List<BankTransaction>): Int {

        val loanTasks = taskService.getLoanTasks()
            .filter { it.task.taskStatus != "paid" }
            .map { LoanCandidate.from(it) }

        val paymentTasks = taskService.getPlannedPaymentTasks()
            .filter { it.task.taskStatus != "paid" }
            .groupBy { TagConversionUtils.convertTag(it.task.toTagString()) to it.payment.formatNumber() }

        var taskCount = 0
        val matchedLoanTaskIds = mutableSetOf<String>()
        val matchedPaymentTaskIds = mutableSetOf<String>()

        transactions.forEach { it ->
            val transactionAmount = it.amount
            val keyToSearch = "${it.entity}-${it.date.toDateFormat()}-${transactionAmount.formatNumber()}"

            val paymentMatches = paymentTasks[it.entity to transactionAmount.formatNumber()].orEmpty()
                .filter { payment ->
                    payment.task.id !in matchedPaymentTaskIds &&
                        isPaymentDate(it.date, payment.task.dueDate.toLocalDate())
                }
                .distinctBy { payment -> payment.task.id }

            if (paymentMatches.size > 1) {
                logger.warn(
                    "Ambiguous payment for entity {} on {}: candidates {}. No payment tasks updated.",
                    it.entity, it.date, paymentMatches.map { payment -> payment.task.id }
                )
            }
            paymentMatches.singleOrNull()?.let {
                val task = it.getWrappedTask()
                println("Found a payment task to update: ${task.id} - $keyToSearch")

                taskService.updateTaskStatus(task, "PAID")
                matchedPaymentTaskIds.add(task.id)

                println(" Updated to PAID ${task.id}")
                taskCount++
            }

            val result = loanPaymentMatcher.match(
                it, loanTasks.filterNot { candidate -> candidate.task.task.id in matchedLoanTaskIds }
            )
            val loanMatches = when (result) {
                is LoanPaymentMatcher.Result.Matched -> result.match.tasks
                is LoanPaymentMatcher.Result.Ambiguous -> {
                    logger.warn(
                        "Ambiguous loan payment for entity {} on {}: candidates {}. No loan tasks updated.",
                        it.entity, it.date,
                        result.matches.map { match -> match.tasks.map { loan -> loan.task.id } to match.rules }
                    )
                    emptyList()
                }
                LoanPaymentMatcher.Result.NoMatch -> emptyList()
            }

            loanMatches.forEach { loanMatch ->
                val task = loanMatch.getWrappedTask()
                println("Found a loan task to update: ${task.id} - ${it.entity}-${it.date.toDateFormat()}-${transactionAmount.formatNumber()}")

                taskService.updateTaskStatus(task, "PAID")
                matchedLoanTaskIds.add(task.id)
                println(" Updated to PAID ${task.id}")
                taskCount++
            }
        }

        uiCashSheetService.syncPlannedPayments()
        return taskCount
    }

    private fun isPaymentDate(transactionDate: LocalDate, dueDate: LocalDate): Boolean {
        val adjustedDueDate = when (dueDate.dayOfWeek) {
            DayOfWeek.SATURDAY -> dueDate.plusDays(2)
            DayOfWeek.SUNDAY -> dueDate.plusDays(1)
            else -> dueDate
        }
        return transactionDate == dueDate || transactionDate == adjustedDueDate
    }

}

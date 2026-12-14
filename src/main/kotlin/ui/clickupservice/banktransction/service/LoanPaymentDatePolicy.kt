package ui.clickupservice.banktransction.service

import org.springframework.stereotype.Component
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** Payment date rules use weekdays only; public holidays are not accounted for. */
@Component
class LoanPaymentDatePolicy {
    fun isLoanPaymentDate(transactionDate: LocalDate, dueDate: LocalDate): Boolean {
        return transactionDate == dueDate ||
            transactionDate == nextBusinessDay(dueDate) ||
            transactionDate == weekendAdjustedDueDate(dueDate)
    }

    private fun weekendAdjustedDueDate(dueDate: LocalDate): LocalDate = when (dueDate.dayOfWeek) {
        DayOfWeek.SATURDAY -> dueDate.minusDays(1)
        DayOfWeek.SUNDAY -> dueDate.minusDays(2)
        else -> dueDate
    }

    fun isWithinPaymentWindow(transactionDate: LocalDate, dueDates: List<LocalDate>): Boolean {
        val earliestDueDate = dueDates.minOf { weekendAdjustedDueDate(it) }
        val latestDueMonthEnd = YearMonth.from(dueDates.max()).atEndOfMonth()

        return !transactionDate.isBefore(earliestDueDate) && !transactionDate.isAfter(latestDueMonthEnd)
    }

    fun isMonthEndPaymentDate(transactionDate: LocalDate, paymentCycle: YearMonth): Boolean {
        val monthEnd = paymentCycle.atEndOfMonth()
        return transactionDate == monthEnd ||
            transactionDate == lastBusinessDayOfMonth(paymentCycle) ||
            transactionDate == nextBusinessDay(monthEnd)
    }

    private fun lastBusinessDayOfMonth(paymentCycle: YearMonth): LocalDate {
        var date = paymentCycle.atEndOfMonth()
        while (date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY) {
            date = date.minusDays(1)
        }
        return date
    }

    private fun nextBusinessDay(date: LocalDate): LocalDate {
        var nextDate = date.plusDays(1)
        while (nextDate.dayOfWeek == DayOfWeek.SATURDAY || nextDate.dayOfWeek == DayOfWeek.SUNDAY) {
            nextDate = nextDate.plusDays(1)
        }
        return nextDate
    }

}

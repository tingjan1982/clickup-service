package ui.clickupservice.banktransction

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import ui.clickupservice.banktransction.service.LoanPaymentDatePolicy
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

class LoanPaymentDatePolicyTest {
    private val policy = LoanPaymentDatePolicy()

    @ParameterizedTest
    @CsvSource(
        "2026-10-29, false", "2026-10-30, true", "2026-10-31, false",
        "2026-11-01, true", "2026-11-02, true", "2026-11-03, false"
    )
    fun `Sunday due date accepts Friday Sunday and Monday only`(date: LocalDate, expected: Boolean) {
        assertEquals(expected, policy.isLoanPaymentDate(date, LocalDate.of(2026, 11, 1)))
    }

    @ParameterizedTest
    @CsvSource(
        "2026-01-29, false", "2026-01-30, true", "2026-01-31, true",
        "2026-02-01, false", "2026-02-02, true", "2026-02-03, false"
    )
    fun `Saturday month end accepts Friday Saturday and Monday only`(date: LocalDate, expected: Boolean) {
        assertEquals(expected, policy.isMonthEndPaymentDate(date, YearMonth.of(2026, 1)))
    }

    @ParameterizedTest
    @CsvSource("2026-10-29, false", "2026-10-30, true", "2027-01-31, true", "2027-02-01, false")
    fun `group window includes adjusted start and calendar month end across years`(date: LocalDate, expected: Boolean) {
        assertEquals(expected, policy.isWithinPaymentWindow(date, listOf(LocalDate.of(2026, 11, 1), LocalDate.of(2027, 1, 5))))
    }
}

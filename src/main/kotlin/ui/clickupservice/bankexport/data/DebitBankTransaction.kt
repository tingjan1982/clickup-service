package ui.clickupservice.bankexport.data

import java.math.BigDecimal
import java.time.LocalDate

data class DebitBankTransaction(
    val account: String,
    val entity: String,
    val description: String = "",
    val date: LocalDate,
    val debitAmount: BigDecimal,
    val creditAmount: BigDecimal = BigDecimal.ZERO
) {
    /** A credit has a positive incoming amount and no debit amount. */
    val isCredit: Boolean
        get() = creditAmount > BigDecimal.ZERO && debitAmount.signum() == 0

    val amount: BigDecimal
        get() = if (debitAmount > BigDecimal.ZERO) debitAmount else creditAmount.negate()
}

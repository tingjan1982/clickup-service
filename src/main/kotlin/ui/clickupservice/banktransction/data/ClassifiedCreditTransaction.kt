package ui.clickupservice.banktransction.data

import ui.clickupservice.bankexport.data.BankTransaction

/** Classification is derived separately from the original CSV record. */
data class ClassifiedCreditTransaction(
    val transaction: BankTransaction,
    val type: CreditTransactionType
)

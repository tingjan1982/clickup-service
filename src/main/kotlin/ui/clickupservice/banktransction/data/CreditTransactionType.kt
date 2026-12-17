package ui.clickupservice.banktransction.data

/** Business classification, independent of the bank transaction's debit/credit direction. */
enum class CreditTransactionType(val displayName: String) {
    LOAN("Loan"),
    RECURRING("Recurring"),
    ONE_OFF("One Off"),
    TRANSFER("Transfer"),
    REFUND("Refund"),
    UNCLASSIFIED("Unclassified")
}

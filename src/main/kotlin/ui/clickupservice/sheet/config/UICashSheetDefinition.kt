package ui.clickupservice.sheet.config

/** Shared identity and ranges of the UI cash spreadsheet, independent of its services. */
object UICashSheetDefinition {
    const val SHEET_ID = "106RJju-J-NNvnu_TdfbxbZZUFUgIAp_Xheu3KKzE2dU"
    const val TRANSACTIONS_RANGE = "Cashflow Planning!Transactions"
    const val INCOME_RANGE = "'Credit Transactions'!A:E"
    const val INCOME_DATA_START_ROW = 2
    const val INCOME_DATA_RANGE = "'Credit Transactions'!A2:E"

    fun incomeTypeRange(row: Int) = "'Credit Transactions'!D$row"
}

package ui.clickupservice.banktransction.service

import org.springframework.stereotype.Service
import ui.clickupservice.bankexport.data.DebitBankTransaction
import ui.clickupservice.shared.extension.toDateFormat
import ui.clickupservice.sheet.config.UICashSheetDefinition.INCOME_RANGE
import ui.clickupservice.sheet.config.UICashSheetDefinition.SHEET_ID
import ui.clickupservice.sheet.service.GoogleSheetTableService

@Service
class CreditTransactionService(val googleSheetTableService: GoogleSheetTableService) {

    fun syncCreditTransactions(transactions: List<DebitBankTransaction>) {
        val rows = transactions
            .filter { it.isCredit }
            .filter { !it.description.contains("TFR Westpac Bus") }
            .map { listOf(it.entity, it.date.toDateFormat(), it.description, it.creditAmount) }

        if (rows.isEmpty()) return

        googleSheetTableService.insert(
            SHEET_ID,
            INCOME_RANGE,
            rows,
            GoogleSheetTableService.ValueInputOption.USER_ENTERED
        )
    }
}

package ui.clickupservice.banktransction.service

import org.springframework.stereotype.Service
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.banktransction.data.CreditTransactionType
import ui.clickupservice.shared.extension.toDateFormat
import ui.clickupservice.sheet.config.UICashSheetDefinition
import ui.clickupservice.sheet.config.UICashSheetDefinition.INCOME_RANGE
import ui.clickupservice.sheet.config.UICashSheetDefinition.SHEET_ID
import ui.clickupservice.sheet.service.GoogleSheetTableService

@Service
class CreditTransactionService(
    private val googleSheetTableService: GoogleSheetTableService,
    private val classifier: CreditTransactionClassifier
) {

    /**
     * Reclassifies existing credit rows and returns the number of changed rows.
     * Assigned types are preserved unless [overwriteExisting] is true, including manual types.
     * Only Transaction Type cells are written; rows without an entity are ignored.
     */
    fun reclassifyExistingTransactions(overwriteExisting: Boolean = false): Int {
        val rows = googleSheetTableService.read(SHEET_ID, UICashSheetDefinition.INCOME_DATA_RANGE)
        var updated = 0
        rows.forEachIndexed { index, row ->
            val entity = row.getOrNull(0)?.toString().orEmpty()
            if (entity.isBlank()) return@forEachIndexed
            val existingType = row.getOrNull(3)?.toString().orEmpty()
            if (!overwriteExisting && existingType.isNotBlank() &&
                !existingType.trim().equals(CreditTransactionType.UNCLASSIFIED.displayName, ignoreCase = true)) {
                return@forEachIndexed
            }
            val type = classifier.classify(entity, row.getOrNull(2)?.toString().orEmpty()).displayName
            if (type == existingType) return@forEachIndexed
            googleSheetTableService.update(
                SHEET_ID,
                UICashSheetDefinition.incomeTypeRange(index + UICashSheetDefinition.INCOME_DATA_START_ROW),
                listOf(listOf(type)),
                GoogleSheetTableService.ValueInputOption.RAW
            )
            updated++
        }
        return updated
    }

    fun syncCreditTransactions(transactions: List<BankTransaction>) {
        val rows = transactions
            .filter { it.isCredit }
            .map { classifier.classify(it) }
            .map { (transaction, type) ->
                listOf(transaction.entity, transaction.date.toDateFormat(), transaction.description,
                    type.displayName, transaction.creditAmount)
            }

        if (rows.isEmpty()) return

        googleSheetTableService.insert(
            SHEET_ID,
            INCOME_RANGE,
            rows,
            GoogleSheetTableService.ValueInputOption.USER_ENTERED
        )
    }
}

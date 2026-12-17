package ui.clickupservice.banktransction

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockMultipartFile
import ui.clickupservice.bankexport.service.BankExportService
import ui.clickupservice.banktransction.data.CreditTransactionType
import ui.clickupservice.banktransction.service.CreditTransactionClassifier
import ui.clickupservice.banktransction.web.BankTransactionController
import ui.clickupservice.shared.FileProcessingUtils
import ui.clickupservice.sheet.config.UICashSheetDefinition
import ui.clickupservice.sheet.service.GoogleSheetTableService
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Live integration tests: append CSV credits or reclassify existing rows in the configured Google Sheet.
 * Set CREDIT_TRANSACTIONS_CSV to select a file, or use the existing transactions import folder.
 * The source file is left unchanged. Repeated runs can append duplicate rows.
 * Calls the controller directly; HTTP routing and security are not exercised.
 */
@SpringBootTest
@Tag("integration")
class BankTransactionControllerIntegrationTest @Autowired constructor(
    private val controller: BankTransactionController,
    private val bankExportService: BankExportService,
    private val sheets: GoogleSheetTableService,
    private val classifier: CreditTransactionClassifier
) {

    @Test
    fun synchronizeCreditTransactions() {
        val csvFile = System.getenv("CREDIT_TRANSACTIONS_CSV")
            ?.takeIf { it.isNotBlank() }
            ?.let { File(it) }
            ?: FileProcessingUtils.getCsvFile(File("${FileProcessingUtils.CSV_DIR}"))

        assertTrue(csvFile.isFile && csvFile.canRead(), "CSV file must exist and be readable: $csvFile")

        val upload = csvFile.inputStream().use { input ->
            MockMultipartFile("file", csvFile.name, "text/csv", input)
        }
        val transactions = upload.inputStream.use { bankExportService.readDebitTransactions(it) }
        val creditCount = transactions.count { it.isCredit }
        assertTrue(creditCount > 0, "CSV must contain at least one credit for a recognized bank account")

        val response = assertDoesNotThrow {
            controller.synchronizeCreditTransactions(upload)
        }

        println("Submitted $creditCount credit transactions from ${csvFile.absolutePath}: ${response.message}")
    }

    /** No CSV required. Set CREDIT_RECLASSIFY_OVERWRITE=true to replace assigned types too. */
    @Test
    fun reclassifyCreditTransactions() {
        val overwriteExisting = System.getenv("CREDIT_RECLASSIFY_OVERWRITE")?.toBooleanStrict() ?: false
        val before = sheets.read(UICashSheetDefinition.SHEET_ID, UICashSheetDefinition.INCOME_DATA_RANGE)
        assertTrue(before.any { it.getOrNull(0)?.toString()?.isNotBlank() == true },
            "The credit sheet must contain at least one record")

        val expected = before.map { row ->
            val entity = row.getOrNull(0)?.toString().orEmpty()
            val existing = row.getOrNull(3)?.toString().orEmpty()
            val eligible = entity.isNotBlank() && (overwriteExisting || existing.isBlank() ||
                existing.trim().equals(CreditTransactionType.UNCLASSIFIED.displayName, ignoreCase = true))
            if (eligible) classifier.classify(entity, row.getOrNull(2)?.toString().orEmpty()).displayName
            else existing
        }
        val changed = before.indices.count { before[it].getOrNull(3)?.toString().orEmpty() != expected[it] }

        val response = controller.reclassifyCreditTransactions(overwriteExisting)

        val after = sheets.read(UICashSheetDefinition.SHEET_ID, UICashSheetDefinition.INCOME_DATA_RANGE)
        assertEquals("Reclassified credit transactions: $changed", response.message)
        assertEquals(before.size, after.size, "Reclassification must preserve row count")
        before.indices.forEach { index ->
            val sheetRow = index + UICashSheetDefinition.INCOME_DATA_START_ROW
            assertEquals(expected[index], after[index].getOrNull(3)?.toString().orEmpty(), "Type at row $sheetRow")
            listOf(0, 1, 2, 4).forEach { column ->
                assertEquals(before[index].getOrNull(column) ?: "", after[index].getOrNull(column) ?: "",
                    "Reclassification must preserve column ${column + 1} at row $sheetRow")
            }
        }
        println("${response.message} (overwriteExisting=$overwriteExisting)")
    }
}

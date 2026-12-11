package ui.clickupservice.banktransction

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockMultipartFile
import ui.clickupservice.bankexport.service.BankExportService
import ui.clickupservice.banktransction.web.BankTransactionController
import ui.clickupservice.shared.FileProcessingUtils
import java.io.File
import kotlin.test.assertTrue

/**
 * Live integration test: reads a real CSV and appends its credits to the configured Google Sheet.
 * Set CREDIT_TRANSACTIONS_CSV to select a file, or use the existing transactions import folder.
 * The source file is left unchanged. Repeated runs can append duplicate rows.
 * Calls the controller directly; HTTP routing and security are not exercised.
 */
@SpringBootTest
@Tag("integration")
class BankTransactionControllerIntegrationTest @Autowired constructor(
    private val controller: BankTransactionController,
    private val bankExportService: BankExportService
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
}

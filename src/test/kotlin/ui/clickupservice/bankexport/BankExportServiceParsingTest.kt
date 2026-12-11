package ui.clickupservice.bankexport

import org.junit.jupiter.api.Test
import ui.clickupservice.bankexport.service.BankExportService
import kotlin.test.assertEquals

class BankExportServiceParsingTest {
    private val service = BankExportService()

    @Test
    fun `maps narrative to description for debit and credit transactions`() {
        val csv = """
            Account Number,Date,Narrative,Debit Amount,Credit Amount
            000000508462,01/01/2026,Debit payment,123.45,
            000000159960,02/01/2026,"Credit payment, invoice 123",,456.78
            000000537677,03/01/2026,,,10.00
        """.trimIndent()

        val transactions = service.readDebitTransactions(csv.byteInputStream())

        assertEquals(
            listOf("Debit payment", "Credit payment, invoice 123", ""),
            transactions.map { it.description }
        )
    }
}

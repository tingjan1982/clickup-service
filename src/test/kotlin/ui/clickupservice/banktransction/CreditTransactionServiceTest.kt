package ui.clickupservice.banktransction

import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import ui.clickupservice.bankexport.data.DebitBankTransaction
import ui.clickupservice.banktransction.service.CreditTransactionService
import ui.clickupservice.sheet.config.UICashSheetDefinition.INCOME_RANGE
import ui.clickupservice.sheet.config.UICashSheetDefinition.SHEET_ID
import ui.clickupservice.sheet.service.GoogleSheetTableService
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CreditTransactionServiceTest {
    private val sheets = mock(GoogleSheetTableService::class.java)
    private val service = CreditTransactionService(sheets)

    @Test
    fun `appends only credit transactions with entity date and positive amount in input order`() {
        service.syncCreditTransactions(listOf(
            transaction("CF", credit = "123.45"),
            transaction("BAB", debit = "50.00"),
            transaction("UI", credit = "0.01", date = LocalDate.of(2027, 1, 2)),
            transaction("ZERO"),
            transaction("AMBIGUOUS", debit = "10.00", credit = "20.00")
        ))

        verify(sheets).insert(
            SHEET_ID,
            INCOME_RANGE,
            listOf(
                listOf("CF", "12/12/2026", BigDecimal("123.45")),
                listOf("UI", "02/01/2027", BigDecimal("0.01"))
            ),
            GoogleSheetTableService.ValueInputOption.RAW
        )
        verifyNoMoreInteractions(sheets)
    }

    @Test
    fun `does not call sheets for an empty list`() {
        service.syncCreditTransactions(emptyList())
        verifyNoInteractions(sheets)
    }

    @Test
    fun `does not call sheets when no transactions qualify as credits`() {
        service.syncCreditTransactions(listOf(
            transaction("DEBIT", debit = "25.00"),
            transaction("ZERO"),
            transaction("NEGATIVE", credit = "-25.00"),
            transaction("AMBIGUOUS", debit = "10.00", credit = "20.00")
        ))
        verifyNoInteractions(sheets)
    }

    @Test
    fun `credit classification is derived from amounts regardless of zero scale`() {
        assertTrue(transaction("CF", debit = "0.00", credit = "10.00").isCredit)
        assertFalse(transaction("CF", debit = "10.00").isCredit)
        assertFalse(transaction("CF").isCredit)
        assertFalse(transaction("CF", credit = "-10.00").isCredit)
        assertFalse(transaction("CF", debit = "10.00", credit = "10.00").isCredit)
    }

    private fun transaction(
        entity: String,
        debit: String = "0",
        credit: String = "0",
        date: LocalDate = LocalDate.of(2026, 12, 12)
    ) = DebitBankTransaction(
        account = "account-$entity",
        entity = entity,
        debitAmount = BigDecimal(debit),
        creditAmount = BigDecimal(credit),
        date = date
    )
}

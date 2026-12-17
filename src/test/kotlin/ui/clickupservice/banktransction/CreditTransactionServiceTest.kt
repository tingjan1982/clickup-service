package ui.clickupservice.banktransction

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.banktransction.config.CreditTransactionClassificationProperties
import ui.clickupservice.banktransction.data.CreditTransactionType
import ui.clickupservice.banktransction.service.CreditTransactionClassifier
import ui.clickupservice.banktransction.service.CreditTransactionService
import ui.clickupservice.sheet.config.UICashSheetDefinition.INCOME_DATA_RANGE
import ui.clickupservice.sheet.config.UICashSheetDefinition.INCOME_RANGE
import ui.clickupservice.sheet.config.UICashSheetDefinition.SHEET_ID
import ui.clickupservice.sheet.service.GoogleSheetTableService
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CreditTransactionServiceTest {
    private val sheets = mock(GoogleSheetTableService::class.java)
    private val service = CreditTransactionService(sheets, CreditTransactionClassifier(CreditTransactionClassificationProperties()))

    @Test
    fun `appends credits as entity date description type and amount in input order`() {
        service.syncCreditTransactions(listOf(
            transaction("CF", credit = "123.45", description = "Customer payment"),
            transaction("BAB", debit = "50.00"),
            transaction("UI", credit = "0.01", date = LocalDate.of(2027, 1, 2)),
            transaction("ZERO"),
            transaction("AMBIGUOUS", debit = "10.00", credit = "20.00")
        ))

        verify(sheets).insert(
            SHEET_ID,
            INCOME_RANGE,
            listOf(
                listOf("CF", "12/12/2026", "Customer payment", "Unclassified", BigDecimal("123.45")),
                listOf("UI", "02/01/2027", "", "Unclassified", BigDecimal("0.01"))
            ),
            GoogleSheetTableService.ValueInputOption.USER_ENTERED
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

    @Test
    fun `imports transfer narratives without hard coded exclusions`() {
        service.syncCreditTransactions(listOf(
            transaction("CF", credit = "100", description = "DEPOSIT TFR Westpac Bus account"),
            transaction("CF", credit = "200", description = "DEPOSIT TFR Westpac 55+ account")
        ))
        verify(sheets).insert(
            SHEET_ID, INCOME_RANGE,
            listOf(
                listOf("CF", "12/12/2026", "DEPOSIT TFR Westpac Bus account", "Unclassified", BigDecimal("100")),
                listOf("CF", "12/12/2026", "DEPOSIT TFR Westpac 55+ account", "Unclassified", BigDecimal("200"))
            ),
            GoogleSheetTableService.ValueInputOption.USER_ENTERED
        )
        verifyNoMoreInteractions(sheets)
    }

    @Test
    fun `writes a configured classification before the amount`() {
        val properties = CreditTransactionClassificationProperties().apply {
            rules = listOf(CreditTransactionClassificationProperties.Rule().apply {
                descriptionContains = "known lender reference"
                type = CreditTransactionType.LOAN
                entity = "CF"
            })
        }
        val classifiedService = CreditTransactionService(sheets, CreditTransactionClassifier(properties))
        classifiedService.syncCreditTransactions(listOf(
            transaction("CF", credit = "123.45", description = "DEPOSIT known lender reference")
        ))
        verify(sheets).insert(
            SHEET_ID, INCOME_RANGE,
            listOf(listOf("CF", "12/12/2026", "DEPOSIT known lender reference", "Loan", BigDecimal("123.45"))),
            GoogleSheetTableService.ValueInputOption.USER_ENTERED
        )
        verifyNoMoreInteractions(sheets)
    }

    @Nested
    inner class Reclassification {
        private val reclassificationService = CreditTransactionService(sheets, CreditTransactionClassifier(
            CreditTransactionClassificationProperties().apply {
                rules = listOf(CreditTransactionClassificationProperties.Rule().apply {
                    descriptionContains = "rent"
                    type = CreditTransactionType.RECURRING
                })
            }
        ))

        @Test
        fun `classifies blank and unclassified types across entities preserving row positions`() {
            `when`(sheets.read(SHEET_ID, INCOME_DATA_RANGE)).thenReturn(listOf(
                listOf("CF", 46357, "RENT received", "", 100),
                emptyList(),
                listOf("UI", "01/12/2026", "monthly rent", "Unclassified", 200),
                listOf("CF", 46357, "rent", "Loan", 300),
                listOf("CF", 46357, "rent", "Recurring", 400),
                listOf("CF", 46357, "unknown", "Unclassified", 500)
            ))

            assertEquals(2, reclassificationService.reclassifyExistingTransactions())

            verify(sheets).read(SHEET_ID, INCOME_DATA_RANGE)
            verifyTypeUpdate(2, "Recurring")
            verifyTypeUpdate(4, "Recurring")
            verifyNoMoreInteractions(sheets)
        }

        @Test
        fun `overwrite reruns assigned types including fallback to unclassified`() {
            `when`(sheets.read(SHEET_ID, INCOME_DATA_RANGE)).thenReturn(listOf(
                listOf("CF", 46357, "rent", "Loan", 100),
                listOf("UI", 46357, "unknown", "Refund", 200),
                listOf("CF", 46357, "rent", "Recurring", 300)
            ))

            assertEquals(2, reclassificationService.reclassifyExistingTransactions(overwriteExisting = true))

            verify(sheets).read(SHEET_ID, INCOME_DATA_RANGE)
            verifyTypeUpdate(2, "Recurring")
            verifyTypeUpdate(3, "Unclassified")
            verifyNoMoreInteractions(sheets)
        }

        @Test
        fun `empty sheet performs no writes`() {
            `when`(sheets.read(SHEET_ID, INCOME_DATA_RANGE)).thenReturn(emptyList())
            assertEquals(0, reclassificationService.reclassifyExistingTransactions())
            verify(sheets).read(SHEET_ID, INCOME_DATA_RANGE)
            verifyNoMoreInteractions(sheets)
        }

        @Test
        fun `handles missing trailing cells and skips rows without an entity`() {
            `when`(sheets.read(SHEET_ID, INCOME_DATA_RANGE)).thenReturn(listOf(
                listOf("CF", 46357, "rent"),
                listOf("UI"),
                listOf(" ", 46357, "rent", "", 100)
            ))
            assertEquals(2, reclassificationService.reclassifyExistingTransactions())
            verify(sheets).read(SHEET_ID, INCOME_DATA_RANGE)
            verifyTypeUpdate(2, "Recurring")
            verifyTypeUpdate(3, "Unclassified")
            verifyNoMoreInteractions(sheets)
        }

        private fun verifyTypeUpdate(row: Int, type: String) {
            verify(sheets).update(
                SHEET_ID, "'Credit Transactions'!D$row", listOf(listOf(type)),
                GoogleSheetTableService.ValueInputOption.RAW
            )
        }
    }

    private fun transaction(
        entity: String,
        debit: String = "0",
        credit: String = "0",
        date: LocalDate = LocalDate.of(2026, 12, 12),
        description: String = ""
    ) = BankTransaction(
        account = "account-$entity",
        entity = entity,
        description = description,
        debitAmount = BigDecimal(debit),
        creditAmount = BigDecimal(credit),
        date = date
    )
}

package ui.clickupservice.banktransction

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.banktransction.config.CreditTransactionClassificationProperties
import ui.clickupservice.banktransction.config.CreditTransactionClassificationProperties.Rule
import ui.clickupservice.banktransction.data.CreditTransactionType
import ui.clickupservice.banktransction.data.CreditTransactionType.*
import ui.clickupservice.banktransction.service.CreditTransactionClassifier
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertSame

class CreditTransactionClassifierTest {
    private val transaction = BankTransaction(
        account = "123", entity = "CF", description = "DEPOSIT known reference",
        date = LocalDate.of(2026, 12, 12), debitAmount = BigDecimal.ZERO, creditAmount = BigDecimal("100.00")
    )

    @Test
    fun `unmatched credits remain unclassified and retain the original record`() {
        val result = classifier().classify(transaction)
        assertEquals(UNCLASSIFIED, result.type)
        assertSame(transaction, result.transaction)
        assertEquals(UNCLASSIFIED, classifier(rule(LOAN, "different reference")).classify(transaction).type)
    }

    @ParameterizedTest
    @EnumSource(value = CreditTransactionType::class, names = ["UNCLASSIFIED"], mode = EnumSource.Mode.EXCLUDE)
    fun `each concrete type can be assigned by an explicit rule`(type: CreditTransactionType) {
        assertEquals(type, classifier(rule(type, "KNOWN REFERENCE")).classify(transaction).type)
    }

    @Test
    fun `entity restricts a narrative match independently of the source account`() {
        val rule = rule(REFUND).apply { entity = "cf" }
        val classifier = classifier(rule)
        assertEquals(REFUND, classifier.classify(transaction).type)
        assertEquals(UNCLASSIFIED, classifier.classify(transaction.copy(entity = "BAB")).type)
        assertEquals(REFUND, classifier.classify(transaction.copy(account = "456")).type)
    }

    @ParameterizedTest
    @CsvSource("CF, Monthly rent", "PHKD, DEPOSIT MotelRent Comfort", "BAB, RENT RECEIVED", "UI, rental payment")
    fun `global rent rule matches narratives across entities ignoring case`(entity: String, description: String) {
        assertEquals(RECURRING, classifier(rule(RECURRING, "rent"))
            .classify(transaction.copy(entity = entity, description = description)).type)
    }

    @Test
    fun `global rule still requires its narrative and can coexist with scoped rules`() {
        val classifier = classifier(rule(RECURRING, "rent"), rule(REFUND, "rent refund").apply { entity = "CF" })
        assertEquals(UNCLASSIFIED, classifier.classify(transaction).type)
        assertEquals(REFUND, classifier.classify(transaction.copy(description = "rent refund")).type)
        assertEquals(RECURRING, classifier.classify(transaction.copy(entity = "BAB", description = "rent refund")).type)
    }

    @Test
    fun `omitting entity in configuration binds a global rule`() {
        val source = MapConfigurationPropertySource(mapOf(
            "credit-transactions.classification.rules[0].description-contains" to "rent",
            "credit-transactions.classification.rules[0].type" to "RECURRING"
        ))
        val properties = Binder(source).bind(
            "credit-transactions.classification", Bindable.of(CreditTransactionClassificationProperties::class.java)
        ).get()
        assertEquals(null, properties.rules.single().entity)
        val classifier = CreditTransactionClassifier(properties)
        listOf("CF", "PHKD", "BAB").forEach { entity ->
            assertEquals(RECURRING, classifier.classify(transaction.copy(entity = entity, description = "Rent")).type)
        }
    }

    @Test
    fun `duplicate matching rules for one type do not create a conflict`() {
        assertEquals(REFUND, classifier(rule(REFUND), rule(REFUND, "DEPOSIT")).classify(transaction).type)
    }

    @ParameterizedTest
    @EnumSource(value = CreditTransactionType::class, names = ["LOAN", "TRANSFER", "REFUND"])
    fun `specific purposes take precedence over frequency labels`(type: CreditTransactionType) {
        assertEquals(type, classifier(rule(RECURRING), rule(ONE_OFF), rule(type)).classify(transaction).type)
    }

    @Test
    fun `conflicting purposes or frequencies remain unclassified regardless of rule order`() {
        assertEquals(UNCLASSIFIED, classifier(rule(LOAN), rule(REFUND), rule(RECURRING)).classify(transaction).type)
        assertEquals(UNCLASSIFIED, classifier(rule(REFUND), rule(LOAN)).classify(transaction).type)
        assertEquals(UNCLASSIFIED, classifier(rule(RECURRING), rule(ONE_OFF)).classify(transaction).type)
    }

    @Test
    fun `invalid rules fail during construction`() {
        assertThrows<IllegalArgumentException> { classifier(rule(LOAN, " ")) }
        assertThrows<IllegalArgumentException> { classifier(rule(UNCLASSIFIED)) }
        assertThrows<IllegalArgumentException> { classifier(rule(LOAN).apply { entity = " " }) }
    }

    @Test
    fun `debits cannot be classified as credit receipts`() {
        assertThrows<IllegalArgumentException> {
            classifier().classify(transaction.copy(debitAmount = BigDecimal.TEN, creditAmount = BigDecimal.ZERO))
        }
    }

    @Test
    fun `rules bind from the documented Spring configuration keys`() {
        val source = MapConfigurationPropertySource(mapOf(
            "credit-transactions.classification.rules[0].description-contains" to "known reference",
            "credit-transactions.classification.rules[0].entity" to "CF",
            "credit-transactions.classification.rules[0].type" to "ONE_OFF"
        ))
        val properties = Binder(source).bind(
            "credit-transactions.classification", Bindable.of(CreditTransactionClassificationProperties::class.java)
        ).get()
        assertEquals(ONE_OFF, CreditTransactionClassifier(properties).classify(transaction).type)
    }

    private fun rule(type: CreditTransactionType, description: String = "known reference") = Rule().apply {
        this.type = type
        descriptionContains = description
    }

    private fun classifier(vararg rules: Rule) = CreditTransactionClassifier(
        CreditTransactionClassificationProperties().apply { this.rules = rules.toList() }
    )
}

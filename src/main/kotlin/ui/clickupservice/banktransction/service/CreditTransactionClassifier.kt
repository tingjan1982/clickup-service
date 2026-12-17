package ui.clickupservice.banktransction.service

import org.springframework.stereotype.Component
import ui.clickupservice.bankexport.data.BankTransaction
import ui.clickupservice.banktransction.config.CreditTransactionClassificationProperties
import ui.clickupservice.banktransction.data.ClassifiedCreditTransaction
import ui.clickupservice.banktransction.data.CreditTransactionType

@Component
class CreditTransactionClassifier(properties: CreditTransactionClassificationProperties) {
    private data class Rule(
        val descriptionContains: String,
        val entity: String?,
        val type: CreditTransactionType
    )

    private val rules = properties.rules.map { rule ->
        require(rule.descriptionContains.isNotBlank()) { "Classification rules require descriptionContains" }
        require(rule.entity == null || !rule.entity!!.isBlank()) { "Classification rule entity must not be blank" }
        require(rule.type != CreditTransactionType.UNCLASSIFIED) { "Classification rules must assign a concrete type" }
        Rule(rule.descriptionContains.trim(), rule.entity?.trim(), rule.type)
    }

    fun classify(transaction: BankTransaction): ClassifiedCreditTransaction {
        require(transaction.isCredit) { "Only credit transactions can be classified" }
        return ClassifiedCreditTransaction(transaction, classify(transaction.entity, transaction.description))
    }

    fun classify(entity: String, description: String): CreditTransactionType {
        val matchingTypes = rules.filter { rule ->
            (rule.entity == null || rule.entity.equals(entity, ignoreCase = true)) &&
                description.contains(rule.descriptionContains, ignoreCase = true)
        }.map { it.type }.toSet()

        val specificTypes = matchingTypes - setOf(CreditTransactionType.RECURRING, CreditTransactionType.ONE_OFF)
        // Specific purposes override frequency labels; conflicting purposes remain unclassified.
        val candidates = specificTypes.ifEmpty { matchingTypes }
        return candidates.singleOrNull() ?: CreditTransactionType.UNCLASSIFIED
    }
}

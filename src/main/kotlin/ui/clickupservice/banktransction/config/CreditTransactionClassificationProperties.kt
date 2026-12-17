package ui.clickupservice.banktransction.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import ui.clickupservice.banktransction.data.CreditTransactionType

@Component
@ConfigurationProperties(prefix = "credit-transactions.classification")
class CreditTransactionClassificationProperties {
    // No business classification is inferred until an explicit rule is configured.
    var rules: List<Rule> = emptyList()

    class Rule {
        var descriptionContains: String = ""
        // Omit entity to apply the rule to all entities.
        var entity: String? = null
        var type: CreditTransactionType = CreditTransactionType.UNCLASSIFIED
    }
}

package io.github.abdullahkhan118.fieldvalidator.detektrules

import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.RuleSet
import io.gitlab.arturbosch.detekt.api.RuleSetProvider

/**
 * The entry point Detekt loads for this rule set (registered through
 * `META-INF/services/io.gitlab.arturbosch.detekt.api.RuleSetProvider`).
 *
 * Currently empty: the former type-mismatch rule is superseded by the compiler plugin's FIR checks,
 * which report the same mistake as a real compile error. The module is kept for the planned rule that
 * flags hardcoded literal arguments violating a class's constraints (see the README roadmap).
 */
class FieldValidatorRuleSetProvider : RuleSetProvider {

    override val ruleSetId: String = "field-validator"

    override fun instance(config: Config): RuleSet = RuleSet(ruleSetId, emptyList())
}

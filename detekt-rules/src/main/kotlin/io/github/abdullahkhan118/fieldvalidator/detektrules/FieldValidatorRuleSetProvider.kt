package io.github.abdullahkhan118.fieldvalidator.detektrules

import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.RuleSet
import io.gitlab.arturbosch.detekt.api.RuleSetProvider

/**
 * The entry point Detekt loads for this rule set, discovered via the
 * `META-INF/services/io.gitlab.arturbosch.detekt.api.RuleSetProvider` file — the Detekt
 * equivalent of KSP's `SymbolProcessorProvider`/the compiler plugin's `CompilerPluginRegistrar`
 * service registration (see `:processor`'s `ValidatorProcessorProvider` and `:compiler-plugin`'s
 * `ValidatedCompilerPluginRegistrar`; all three follow the exact same `ServiceLoader` pattern).
 */
class FieldValidatorRuleSetProvider : RuleSetProvider {

    override val ruleSetId: String = "field-validator"

    override fun instance(config: Config): RuleSet = RuleSet(
        ruleSetId,
        listOf(MismatchedConstraintType(config)),
    )
}

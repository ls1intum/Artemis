package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic;

import org.jspecify.annotations.Nullable;

/**
 * One executable witness for a rule of the approved specification: a legal input and the result the rule requires, expressed as optional leading imports and a single test method.
 * <p>
 * Unlike the oracle review's {@code killed} flag, which is the reviewing model's own assertion and is never run, a witness is executed: one that goes green against the
 * reference solution is evidence that the rule holds and is testable, and can then be handed to the authoring agent as a concrete test to adopt.
 *
 * @param ruleId        the rule this witness pins, spelled exactly as the approved specification writes it
 * @param testName      the test method name, which must match the method declared in {@link #code()} so a validation result can be attributed to this witness
 * @param code          optional leading imports followed by one complete, self-contained test method, including its annotations
 * @param wrongBehavior the plausible contract-breaking behavior the reviewer designed this witness to distinguish; the environment validates the witness, not this hypothesis
 * @param exampleQuote  literal student-facing claim for a temporary example replay, or {@code null} for an independent proposal
 */
public record ContractWitness(String ruleId, String testName, String code, String wrongBehavior, @Nullable String exampleQuote) {

    public ContractWitness(String ruleId, String testName, String code, String wrongBehavior) {
        this(ruleId, testName, code, wrongBehavior, null);
    }
}

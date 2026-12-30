package de.tum.cit.aet.artemis.sandbox.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

import de.tum.cit.aet.artemis.core.config.ArtemisConfigHelper;

/**
 * Condition to check if the policy suggestion of the sandbox module is enabled. Every Spring component of the policy suggestion carries it together with
 * {@link SandboxEnabled}, so that an instance that does not opt in creates none of them and never contacts a language model for the sandbox.
 */
public class SandboxPolicySuggestionEnabled implements Condition {

    private final ArtemisConfigHelper artemisConfigHelper;

    public SandboxPolicySuggestionEnabled() {
        this.artemisConfigHelper = new ArtemisConfigHelper();
    }

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return artemisConfigHelper.isSandboxPolicySuggestionEnabled(context.getEnvironment());
    }
}

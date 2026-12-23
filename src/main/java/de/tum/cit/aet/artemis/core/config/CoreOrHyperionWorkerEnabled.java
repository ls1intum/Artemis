package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_AIWORKER;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Enables clients shared by the core server and the Hyperion generation workload. */
public class CoreOrHyperionWorkerEnabled implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment environment = context.getEnvironment();
        if (environment.acceptsProfiles(Profiles.of(PROFILE_CORE))) {
            return true;
        }
        return environment.acceptsProfiles(Profiles.of(PROFILE_AIWORKER)) && "hyperion-generation".equals(environment.getProperty("artemis.aiworker.workload"));
    }
}

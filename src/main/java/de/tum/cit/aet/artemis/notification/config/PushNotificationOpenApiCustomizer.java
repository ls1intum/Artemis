package de.tum.cit.aet.artemis.notification.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import io.swagger.v3.oas.models.OpenAPI;

/** Completes nullable JSON enum metadata without changing native request validation or query binding. */
@Component
@Profile(PROFILE_CORE)
@Lazy
public class PushNotificationOpenApiCustomizer implements OpenApiCustomizer {

    @Override
    public void customise(OpenAPI openApi) {
        // Query enums are intentionally not nullable JSON values.
        NotificationOpenApiSchemas.properties(openApi, "PushNotificationRegisterBody", "apiType").forEach(NotificationOpenApiSchemas::allowNullInEnumReference);
        NotificationOpenApiSchemas.properties(openApi, "PushNotificationUnregisterRequest", "deviceType").forEach(NotificationOpenApiSchemas::allowNullInEnumReference);
    }
}

package de.tum.cit.aet.artemis.notification.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.responses.ApiResponse;

/** Completes system notification schema metadata that cannot be expressed by static annotations alone. */
@Component
@Profile(PROFILE_CORE)
@Lazy
public class SystemNotificationOpenApiCustomizer implements OpenApiCustomizer {

    private static final String ADMIN_PATH = "/api/notification/admin/system-notifications";

    private static final List<String> ALERT_HEADER_SUFFIXES = List.of("alert", "params");

    private final String applicationName;

    public SystemNotificationOpenApiCustomizer(@Value("${jhipster.clientApp.name}") String applicationName) {
        this.applicationName = applicationName;
    }

    @Override
    public void customise(OpenAPI openApi) {
        NotificationOpenApiSchemas.properties(openApi, "SystemNotificationUpdate", "type").forEach(NotificationOpenApiSchemas::allowNullInEnumReference);
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().entrySet().stream().filter(entry -> entry.getKey().equals(ADMIN_PATH) || entry.getKey().startsWith(ADMIN_PATH + "/"))
                .flatMap(entry -> entry.getValue().readOperations().stream()).filter(operation -> operation.getResponses() != null)
                .flatMap(operation -> operation.getResponses().values().stream()).filter(response -> response.getHeaders() != null).forEach(this::renameAlertHeaders);
    }

    /** Replaces the alert header names of the static annotations with the ones of the configured application name. */
    private void renameAlertHeaders(ApiResponse response) {
        for (String suffix : ALERT_HEADER_SUFFIXES) {
            Header header = response.getHeaders().remove("X-artemisApp-" + suffix);
            if (header != null) {
                response.addHeaderObject("X-" + applicationName + "-" + suffix, header);
            }
        }
    }
}

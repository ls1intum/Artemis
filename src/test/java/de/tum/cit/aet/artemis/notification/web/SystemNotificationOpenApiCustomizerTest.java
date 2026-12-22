package de.tum.cit.aet.artemis.notification.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.notification.config.SystemNotificationOpenApiCustomizer;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;

class SystemNotificationOpenApiCustomizerTest {

    @ParameterizedTest
    @ValueSource(strings = { "SystemNotificationUpdateDTO", "SystemNotificationUpdate" })
    void shouldCompleteOnlyTheNullableSystemRequestEnumRegardlessOfDtoSuffixOrder(String schemaName) {
        Schema<?> type = new Schema<>().$ref("#/components/schemas/SystemNotificationType");
        type.setTypes(Set.of("null"));
        Schema<?> otherType = new Schema<>().$ref("#/components/schemas/OtherType");
        otherType.setTypes(Set.of("null"));
        var api = new OpenAPI().components(
                new Components().addSchemas(schemaName, new Schema<>().addProperty("type", type)).addSchemas("UnrelatedDTO", new Schema<>().addProperty("type", otherType)));
        var customizer = new SystemNotificationOpenApiCustomizer("artemisApp");
        customizer.customise(api);
        customizer.customise(api);
        assertThat(type.get$ref()).isNull();
        assertThat(type.getOneOf()).hasSize(2);
        assertThat(type.getOneOf().getFirst().get$ref()).isEqualTo("#/components/schemas/SystemNotificationType");
        assertThat(type.getOneOf().getLast().getTypes()).containsExactly("null");
        assertThat(otherType.get$ref()).isEqualTo("#/components/schemas/OtherType");
        assertThat(otherType.getOneOf()).isNull();
    }

    @Test
    void shouldResolveConfiguredAlertNamesOnlyOnSystemAdminOperationsAndPreserveLocation() {
        var system = new ApiResponse().addHeaderObject("X-artemisApp-alert", new Header()).addHeaderObject("X-artemisApp-params", new Header()).addHeaderObject("Location",
                new Header());
        var unrelated = new ApiResponse().addHeaderObject("X-artemisApp-alert", new Header());
        var api = new OpenAPI().paths(new Paths()
                .addPathItem("/api/notification/admin/system-notifications", new PathItem().post(new Operation().responses(new ApiResponses().addApiResponse("201", system))))
                .addPathItem("/api/other", new PathItem().post(new Operation().responses(new ApiResponses().addApiResponse("201", unrelated)))));
        new SystemNotificationOpenApiCustomizer("customApp").customise(api);
        assertThat(system.getHeaders()).containsOnlyKeys("X-customApp-alert", "X-customApp-params", "Location");
        assertThat(unrelated.getHeaders()).containsOnlyKeys("X-artemisApp-alert");
    }
}

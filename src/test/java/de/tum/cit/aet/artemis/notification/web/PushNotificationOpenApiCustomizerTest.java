package de.tum.cit.aet.artemis.notification.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.notification.config.PushNotificationOpenApiCustomizer;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;

class PushNotificationOpenApiCustomizerTest {

    @ParameterizedTest
    @ValueSource(strings = { "DTO", "" })
    void shouldCompleteOnlyNullablePushBodyEnumsBeforeOrAfterSuffixProcessing(String suffix) {
        var apiType = enumReference(true, "PushNotificationApiType");
        var deviceType = enumReference(true, "PushNotificationDeviceType");
        var unrelated = enumReference(true, "OtherType");
        var nonnull = enumReference(false, "PushNotificationDeviceType");
        var api = new OpenAPI()
                .components(new Components().addSchemas("PushNotificationRegisterBody" + suffix, new Schema<>().addProperty("apiType", apiType).addProperty("deviceType", nonnull))
                        .addSchemas("PushNotificationUnregisterRequest" + suffix, new Schema<>().addProperty("deviceType", deviceType))
                        .addSchemas("UnrelatedDTO", new Schema<>().addProperty("apiType", unrelated)));
        var customizer = new PushNotificationOpenApiCustomizer();
        customizer.customise(api);
        customizer.customise(api);
        assertNullableReference(apiType, "PushNotificationApiType");
        assertNullableReference(deviceType, "PushNotificationDeviceType");
        assertThat(nonnull.get$ref()).isEqualTo("#/components/schemas/PushNotificationDeviceType");
        assertThat(nonnull.getOneOf()).isNull();
        assertThat(unrelated.get$ref()).isEqualTo("#/components/schemas/OtherType");
        assertThat(unrelated.getOneOf()).isNull();
    }

    @Test
    void shouldLeaveAbsentSchemasAndPropertiesAlone() {
        var customizer = new PushNotificationOpenApiCustomizer();
        assertThatCode(() -> {
            customizer.customise(new OpenAPI());
            customizer.customise(new OpenAPI().components(new Components().addSchemas("PushNotificationRegisterBody", new Schema<>())));
            customizer.customise(
                    new OpenAPI().components(new Components().addSchemas("PushNotificationUnregisterRequest", new Schema<>().addProperty("deviceType", new Schema<>()))));
        }).doesNotThrowAnyException();
    }

    private static Schema<?> enumReference(boolean nullable, String enumName) {
        Schema<?> schema = new Schema<>().$ref("#/components/schemas/" + enumName);
        if (nullable) {
            schema.setTypes(Set.of("null"));
        }
        return schema;
    }

    private static void assertNullableReference(Schema<?> property, String enumName) {
        assertThat(property.get$ref()).isNull();
        assertThat(property.getTypes()).isNull();
        assertThat(property.getOneOf()).hasSize(2);
        assertThat(property.getOneOf().getFirst().get$ref()).isEqualTo("#/components/schemas/" + enumName);
        assertThat(property.getOneOf().getLast().getTypes()).containsExactly("null");
    }
}

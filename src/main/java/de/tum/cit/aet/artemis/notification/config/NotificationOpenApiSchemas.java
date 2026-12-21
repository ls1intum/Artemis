package de.tum.cit.aet.artemis.notification.config;

import java.util.ArrayList;
import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;

/** Schema steps shared by the notification OpenAPI customizers. */
final class NotificationOpenApiSchemas {

    private NotificationOpenApiSchemas() {
    }

    /**
     * Finds a property of a component schema under both the "DTO"-suffixed and the bare schema name. The customizers run before or after the shared DTO-suffix
     * processing, which keeps the same schema objects under the shorter name.
     *
     * @param openApi    the specification
     * @param schemaName the schema name without the "DTO" suffix
     * @param property   the property name
     * @return the property schemas found, the suffixed name first
     */
    static List<Schema<?>> properties(OpenAPI openApi, String schemaName, String property) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return List.of();
        }
        List<Schema<?>> found = new ArrayList<>();
        for (String name : List.of(schemaName + "DTO", schemaName)) {
            Schema<?> schema = openApi.getComponents().getSchemas().get(name);
            Schema<?> value = schema == null || schema.getProperties() == null ? null : schema.getProperties().get(property);
            if (value != null) {
                found.add(value);
            }
        }
        return found;
    }

    /**
     * Adds null to the enum of a nullable enum schema. OpenAPI 3.1 requires null in the enum as well as in the type union to permit an explicit null.
     *
     * @param value the enum schema
     */
    static void allowNullInEnum(Schema<?> value) {
        if (value.getTypes() != null && value.getTypes().contains("null") && value.getEnum() != null && !value.getEnum().contains(null)) {
            value.addEnumItemObject(null);
        }
    }
}

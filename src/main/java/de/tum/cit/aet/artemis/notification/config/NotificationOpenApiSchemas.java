package de.tum.cit.aet.artemis.notification.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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
     * Lets a nullable enum property accept null. The specification describes each enum once and refers to it, so swagger-core writes a nullable enum property
     * as {@code {type: 'null', $ref: Enum}}. OpenAPI 3.1 applies both, so only a value that is null and one of the enum values would be valid, which none is.
     * The property becomes {@code oneOf: [{$ref: Enum}, {type: 'null'}]}, which permits an enum value or an explicit null.
     *
     * @param value the property schema
     */
    static void allowNullInEnumReference(Schema<?> value) {
        String reference = value.get$ref();
        if (reference == null || value.getTypes() == null || !value.getTypes().contains("null")) {
            return;
        }
        value.set$ref(null);
        value.setTypes(null);
        Schema<Object> nullValue = new Schema<>();
        nullValue.setTypes(Set.of("null"));
        value.setOneOf(new ArrayList<>(List.of(new Schema<>().$ref(reference), nullValue)));
    }
}

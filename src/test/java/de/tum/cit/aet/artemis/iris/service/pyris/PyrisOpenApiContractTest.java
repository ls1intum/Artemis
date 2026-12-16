package de.tum.cit.aet.artemis.iris.service.pyris;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;

import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.iris.service.pyris.client.PyrisHttpClient;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisHealthStatusDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisImageMessageContentDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisMessageContentBaseDTO;

/**
 * The generator owns the transport, but the body records also serve other Artemis callers. Check the names Jackson actually uses,
 * including the settings and nested DTOs, when either the records or the pinned contract change.
 */
class PyrisOpenApiContractTest {

    private static final JsonMapper MAPPER = JsonObjectMapper.get();

    @Test
    void generatedOperationsHaveCompatibleRequestAndResponseRecords() throws IOException {
        var document = MAPPER.readTree(Path.of("config", "openapi", "pyris.json").toFile());
        var methods = PyrisHttpClient.class.getDeclaredMethods();
        assertThat(methods).isNotEmpty();
        for (var method : methods) {
            var mapping = method.getAnnotation(HttpExchange.class);
            var operation = document.required("paths").required(mapping.value()).required(mapping.method().toLowerCase(Locale.ROOT));
            assertThat(operation.required("operationId").asString()).isEqualTo(method.getName());

            for (var parameter : method.getParameters()) {
                if (parameter.isAnnotationPresent(RequestBody.class)) {
                    checkFields(document, bodySchema(operation.required("requestBody")), MAPPER.constructType(parameter.getParameterizedType()), true);
                }
            }

            var response = operation.required("responses").path("200");
            if (response.has("content")) {
                // Health reads the raw body first to distinguish invalid JSON from an empty response.
                var type = method.getName().equals("health") ? MAPPER.constructType(PyrisHealthStatusDTO.class)
                        : MAPPER.constructType(method.getGenericReturnType()).containedType(0);
                checkFields(document, bodySchema(response), type, false);
            }
        }
    }

    @Test
    void imageContentUsesThePyrisWireNameAndReadsEarlierMessages() {
        var image = MAPPER.readValue("{\"type\":\"image\",\"imageData\":\"aW1hZ2U=\"}", PyrisMessageContentBaseDTO.class);
        assertThat(image).isEqualTo(new PyrisImageMessageContentDTO("aW1hZ2U="));
        assertThat(MAPPER.writeValueAsString(image)).contains("\"pdfFile\":\"aW1hZ2U=\"").doesNotContain("imageData");
    }

    private static JsonNode bodySchema(JsonNode body) {
        return body.required("content").required("application/json").required("schema");
    }

    private static void checkFields(JsonNode document, JsonNode schema, JavaType type, boolean request) {
        if (schema.has("$ref")) {
            checkFields(document, document.at(schema.required("$ref").asString().substring(1)), type, request);
            return;
        }
        if (schema.has("anyOf")) {
            // Unwrap nullable properties. Polymorphic chat contents use distinct records per discriminator.
            var choices = schema.required("anyOf").values().stream().filter(choice -> !"null".equals(choice.path("type").asString(""))).toList();
            if (choices.size() == 1) {
                checkFields(document, choices.getFirst(), type, request);
            }
            return;
        }
        if (type.isReferenceType()) {
            type = type.getReferencedType();
        }
        if (schema.has("items")) {
            assertThat(type.isCollectionLikeType() || type.isArrayType()).as("Array expected for %s", type).isTrue();
            checkFields(document, schema.required("items"), type.getContentType(), request);
            return;
        }
        if (type.isMapLikeType() && schema.path("additionalProperties").has("$ref")) {
            checkFields(document, schema.required("additionalProperties"), type.getContentType(), request);
            return;
        }
        if (!schema.has("properties")) {
            return;
        }

        var context = request ? MAPPER._serializationContext() : MAPPER._deserializationContext();
        Map<String, JavaType> fields = context.introspectBeanDescription(type).findProperties().stream()
                .filter(field -> request ? field.couldSerialize() : field.couldDeserialize())
                .collect(Collectors.toMap(BeanPropertyDefinition::getName, BeanPropertyDefinition::getPrimaryType));
        if (!request) {
            assertThat(schema.required("properties").propertyNames()).as("Response fields read by %s", type).containsAll(fields.keySet());
        }
        for (var required : schema.path("required")) {
            assertThat(fields).as("Required Pyris fields on %s", type).containsKey(required.asString());
        }
        for (var property : schema.required("properties").properties()) {
            var nested = fields.get(property.getKey());
            if (nested != null) {
                checkFields(document, property.getValue(), nested, request);
            }
        }
    }
}

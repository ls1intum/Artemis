package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * The specification in {@code config/openapi/openapi.yaml} is the input of the generated client. A reference to a schema that is not part of it makes the generator emit an
 * import of a model that does not exist, so every reference of the committed file has to resolve.
 */
class CommittedOpenApiSpecificationTest {

    private static final Path SPECIFICATION = Path.of("config", "openapi", "openapi.yaml");

    @Test
    void everySchemaReferenceOfTheCommittedSpecificationResolves() throws IOException {
        Map<String, Object> specification;
        try (Reader reader = Files.newBufferedReader(SPECIFICATION)) {
            specification = new Yaml().load(reader);
        }
        Map<?, ?> components = (Map<?, ?>) specification.get("components");
        Set<String> declaredSchemas = new TreeSet<>();
        for (Object name : ((Map<?, ?>) components.get("schemas")).keySet()) {
            declaredSchemas.add(String.valueOf(name));
        }

        Set<String> referencedSchemas = new TreeSet<>();
        collectSchemaReferences(specification, referencedSchemas);

        assertThat(declaredSchemas).isNotEmpty();
        assertThat(referencedSchemas).as("schemas that are referenced but not declared in components.schemas").isSubsetOf(declaredSchemas);
    }

    private static void collectSchemaReferences(Object node, Set<String> referencedSchemas) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if ("$ref".equals(entry.getKey()) && entry.getValue() instanceof String reference && reference.startsWith(OpenApiSchemaReferences.SCHEMA_REFERENCE_PREFIX)) {
                    referencedSchemas.add(reference.substring(OpenApiSchemaReferences.SCHEMA_REFERENCE_PREFIX.length()));
                }
                else {
                    collectSchemaReferences(entry.getValue(), referencedSchemas);
                }
            }
        }
        else if (node instanceof Iterable<?> items) {
            for (Object item : items) {
                collectSchemaReferences(item, referencedSchemas);
            }
        }
    }
}

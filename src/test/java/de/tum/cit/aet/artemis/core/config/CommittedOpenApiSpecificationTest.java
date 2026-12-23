package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import de.tum.cit.aet.artemis.shared.architecture.AbstractArchitectureTest;
import de.tum.cit.aet.artemis.shared.architecture.module.AbstractModuleResourceArchitectureTest;
import de.tum.cit.aet.artemis.shared.architecture.util.SpecifiedEndpoint;

/**
 * The specification in {@code config/openapi/openapi.yaml} is the input of the generated client. A reference to a schema that is not part of it makes the generator emit an
 * import of a model that does not exist, so every reference of the committed file has to resolve.
 */
class CommittedOpenApiSpecificationTest extends AbstractArchitectureTest {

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

    /**
     * A handler whose success codes were changed without regenerating the file leaves the generated client stale. Handlers that share a path and differ in their request parameters
     * are one operation in the file, which lists the codes of all of them.
     */
    @Test
    void everyOperationListsTheDocumentedSuccessCodesOfItsHandlers() {
        Map<String, SortedSet<Integer>> documentedCodes = new TreeMap<>();
        for (SpecifiedEndpoint endpoint : SpecifiedEndpoint.in(productionClasses)) {
            documentedCodes.computeIfAbsent(endpoint.operation(), _ -> new TreeSet<>()).addAll(endpoint.documentedSuccessCodes());
        }

        List<String> differences = new ArrayList<>();
        SpecifiedEndpoint.successCodesByOperation().forEach((operation, specifiedCodes) -> {
            if (!documentedCodes.containsKey(operation)) {
                differences.add("%s: no handler has this HTTP method and path".formatted(operation));
            }
            else if (!specifiedCodes.equals(documentedCodes.get(operation))) {
                differences.add("%s: the file lists %s, the handler documents %s".formatted(operation, specifiedCodes, documentedCodes.get(operation)));
            }
        });
        assertThat(SpecifiedEndpoint.successCodesByOperation()).isNotEmpty();
        assertThat(differences).as("operations of %s that differ from their handler. Regenerate the specification and the client: %s", SPECIFICATION, SpecifiedEndpoint.REGENERATE)
                .isEmpty();
    }

    /**
     * The rule on returned success codes runs in the subclasses of {@link AbstractModuleResourceArchitectureTest}. This covers the modules in the specification that have none.
     */
    @Test
    void endpointsOfModulesWithoutResourceArchitectureTestDocumentTheirSuccessCodes() {
        Set<String> checkedModules = testClasses.stream().filter(testClass -> testClass.isAssignableTo(AbstractModuleResourceArchitectureTest.class))
                .map(testClass -> moduleOf(testClass.getName())).collect(Collectors.toSet());
        SpecifiedEndpoint.in(productionClasses).stream().map(endpoint -> moduleOf(endpoint.controller().getName())).distinct().filter(module -> !checkedModules.contains(module))
                .forEach(module -> AbstractModuleResourceArchitectureTest.assertSuccessCodesAreDocumented(ARTEMIS_PACKAGE + "." + module));
    }

    private static String moduleOf(String className) {
        return className.substring(ARTEMIS_PACKAGE.length() + 1).split("\\.")[0];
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

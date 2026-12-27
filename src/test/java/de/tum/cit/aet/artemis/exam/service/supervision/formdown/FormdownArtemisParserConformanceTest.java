package de.tum.cit.aet.artemis.exam.service.supervision.formdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs every case of the shared Formdown conformance file against the server parser.
 * <p>
 * This is a plain unit test: no Spring context is created. Every failure names its case so a red build points at the
 * case and not only at this class.
 */
class FormdownArtemisParserConformanceTest {

    private static final String RESOURCE = "/test-data/exam-supervision/formdown-artemis-conformance.json";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void exposesTheClosedListsOfTheConformanceFile() {
        JsonNode file = conformanceFile();
        assertEquals(file.get("types"), MAPPER.valueToTree(FormdownArtemisParser.PROFILE_TYPES), "types");
        assertEquals(file.get("attributes"), MAPPER.valueToTree(FormdownArtemisParser.PROFILE_ATTRIBUTES), "attributes");
        assertEquals(file.get("typeMarkers"), MAPPER.valueToTree(FormdownArtemisParser.TYPE_MARKERS), "typeMarkers");
        assertEquals(file.get("unsupportedTypeMarkers"), MAPPER.valueToTree(FormdownArtemisParser.UNSUPPORTED_TYPE_MARKERS), "unsupportedTypeMarkers");
        assertEquals(file.get("unsupportedFeatureMarkers"), MAPPER.valueToTree(FormdownArtemisParser.UNSUPPORTED_FEATURE_MARKERS), "unsupportedFeatureMarkers");
        assertEquals(file.get("knownTypes"), MAPPER.valueToTree(FormdownArtemisParser.KNOWN_TYPES), "knownTypes");
        assertEquals(file.get("knownAttributes"), MAPPER.valueToTree(FormdownArtemisParser.KNOWN_ATTRIBUTES), "knownAttributes");
        assertEquals(propertyNames(file.get("typeMarkers")), List.copyOf(FormdownArtemisParser.TYPE_MARKERS.keySet()), "typeMarkers key order");
        assertEquals(propertyNames(file.get("unsupportedTypeMarkers")), List.copyOf(FormdownArtemisParser.UNSUPPORTED_TYPE_MARKERS.keySet()), "unsupportedTypeMarkers key order");
    }

    @Test
    void parsesEveryConformanceCase() {
        JsonNode file = conformanceFile();
        for (JsonNode conformanceCase : file.get("cases")) {
            String name = conformanceCase.get("name").asString();
            FormdownParseResult result = FormdownArtemisParser.parse(conformanceCase.get("input").asString());

            assertEquals(conformanceCase.get("fields"), MAPPER.valueToTree(result.fields()), () -> "case " + name + ": fields");

            JsonNode expectedDiagnostics = conformanceCase.get("diagnostics");
            assertEquals(expectedDiagnostics.size(), result.diagnostics().size(), () -> "case " + name + ": diagnostic count");
            for (int index = 0; index < expectedDiagnostics.size(); index++) {
                JsonNode expected = expectedDiagnostics.get(index);
                FormdownDiagnostic actual = result.diagnostics().get(index);
                String diagnosticCase = "case " + name + ": diagnostic " + index;
                assertEquals(expected.get("code").asString(), actual.code().wireName(), () -> diagnosticCase + " code");
                assertEquals(expected.get("line").asInt(), actual.line(), () -> diagnosticCase + " line");
                assertEquals(expected.get("column").asInt(), actual.column(), () -> diagnosticCase + " column");
                if (expected.has("field")) {
                    assertEquals(expected.get("field").asString(), actual.field(), () -> diagnosticCase + " field");
                }
                else {
                    assertNull(actual.field(), () -> diagnosticCase + " field");
                }
            }
        }
    }

    @Test
    void treatsNullAndEmptySourcesAsEmptyResults() {
        assertEmpty(FormdownArtemisParser.parse(null));
        assertEmpty(FormdownArtemisParser.parse(""));
    }

    private static void assertEmpty(FormdownParseResult result) {
        assertEquals(0, result.fields().size(), "empty source has no fields");
        assertEquals(0, result.diagnostics().size(), "empty source has no diagnostics");
    }

    private static List<String> propertyNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.properties().forEach(property -> names.add(property.getKey()));
        return names;
    }

    private static JsonNode conformanceFile() {
        try (InputStream input = FormdownArtemisParserConformanceTest.class.getResourceAsStream(RESOURCE)) {
            assertNotNull(input, "conformance file on the test classpath");
            return MAPPER.readTree(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        catch (IOException exception) {
            throw new IllegalStateException("Could not read " + RESOURCE, exception);
        }
    }
}

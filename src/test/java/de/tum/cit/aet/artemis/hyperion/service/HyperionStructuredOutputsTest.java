package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.OutputShape;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;

class HyperionStructuredOutputsTest {

    record Claim(String text, Boolean correct) {
    }

    record Claims(List<Claim> claims, String note) {
    }

    private static final OutputShape<Claims> SHAPE = HyperionStructuredOutputs.listShapeOf(Claims.class, Claim.class, claims -> new Claims(claims, null));

    private static final String VALID = "{\"claims\": [{\"text\": \"PUT is idempotent\", \"correct\": true}], \"note\": \"checked\"}";

    /** JSON Schema keywords that xgrammar, the grammar engine of vLLM behind Logos, rejects or misreads (plan § 9.2). */
    private static final Set<String> UNSUPPORTED_KEYWORDS = Set.of("pattern", "maxLength", "minLength", "format", "$ref");

    private final List<String> repairRequests = new ArrayList<>();

    @Test
    void read_takesValidJsonAsItIs() {
        Answer<Claims> answer = read(VALID, null);

        assertThat(answer.reading()).isEqualTo(Reading.STRICT);
        assertThat(answer.output()).isEqualTo(new Claims(List.of(new Claim("PUT is idempotent", true)), "checked"));
        assertThat(repairRequests).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "```json\n" + VALID + "\n```", "{'claims': [{'text': 'PUT is idempotent', 'correct': true,}], 'note': 'checked'}", "[" + VALID + "]" })
    void read_fixesSyntaxAndShapeWithoutARepair(String answerText) {
        Answer<Claims> answer = read(answerText, null);

        assertThat(answer.reading()).isEqualTo(Reading.LENIENT);
        assertThat(answer.output()).isEqualTo(new Claims(List.of(new Claim("PUT is idempotent", true)), "checked"));
        assertThat(repairRequests).isEmpty();
    }

    @Test
    void read_wrapsABareArrayOfItems() {
        Answer<Claims> answer = read("[{\"text\": \"PUT is idempotent\", \"correct\": true}, {\"text\": \"POST is safe\", \"correct\": false}]", null);

        assertThat(answer.reading()).isEqualTo(Reading.LENIENT);
        assertThat(answer.output().claims()).extracting(Claim::text).containsExactly("PUT is idempotent", "POST is safe");
        assertThat(answer.output().note()).isNull();
    }

    @Test
    void read_keepsARepairThatOnlyFixesTheSyntax() {
        String broken = "{\"claims\": [{\"text\": \"PUT is \\(idempotent\\)\", \"correct\": true} \"note\": \"checked\"}";

        Answer<Claims> answer = read(broken, "{\"claims\": [{\"text\": \"PUT is \\\\(idempotent\\\\)\", \"correct\": true}], \"note\": \"checked\"}");

        assertThat(answer.reading()).isEqualTo(Reading.REPAIRED);
        assertThat(answer.output().claims().getFirst().text()).isEqualTo("PUT is \\(idempotent\\)");
        assertThat(repairRequests).containsExactly(broken);
    }

    @Test
    void read_discardsARepairThatChangesTheContent() {
        String broken = "{\"claims\": [{\"text\": \"PUT is idempotent\", \"correct\": true} \"note\": \"checked\"}";

        Answer<Claims> answer = read(broken, "{\"claims\": [{\"text\": \"PUT and DELETE are idempotent\", \"correct\": true}], \"note\": \"checked\"}");

        assertThat(answer.reading()).isEqualTo(Reading.REPAIR_REJECTED);
        assertThat(answer.output()).isNull();
    }

    @Test
    void read_reportsAFailedRepair() {
        assertThat(read("{\"claims\": [", null).reading()).isEqualTo(Reading.REPAIR_FAILED);
        assertThat(read("{\"claims\": [", "Sorry, I cannot help with that.").reading()).isEqualTo(Reading.REPAIR_FAILED);
        assertThat(repairRequests).hasSize(2);
    }

    @Test
    void read_retriesACutOffAnswerWithoutARepair() {
        ChatResponse response = new ChatResponse(
                List.of(new Generation(new AssistantMessage("{\"claims\": [{\"text\": \"PUT is"), ChatGenerationMetadata.builder().finishReason("length").build())));

        Answer<Claims> answer = HyperionStructuredOutputs.read(response, SHAPE, this::repairWith);

        assertThat(answer.reading()).isEqualTo(Reading.CUT_OFF);
        assertThat(repairRequests).isEmpty();
    }

    @Test
    void read_reportsAnEmptyAnswer() {
        assertThat(read("  ", null).reading()).isEqualTo(Reading.EMPTY);
    }

    @Test
    void keepsContent_ignoresEscapingAndWhitespaceButNotWords() {
        String broken = "{\"text\": \"x \\(y\\) and\\n  z\" \"other\": 'w'}";

        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"text\": \"x \\\\(y\\\\) and z\", \"other\": \"w\"}")).isTrue();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"text\": \"x (y) and z\", \"other\": \"\"}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"text\": \"x (y) or z\", \"other\": \"w\"}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "not json")).isFalse();
    }

    @Test
    void keepsContent_rejectsARepairThatDropsCutsOrAddsAValue() {
        String broken = "{\"sentences\": [\"The operation is not safe\" \"It blocks the caller\"]}";

        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"sentences\": [\"The operation is not safe\", \"It blocks the caller\"]}")).isTrue();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"sentences\": [\"The operation is\", \"It blocks the caller\"]}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"sentences\": [\"The operation is not safe\"]}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"sentences\": []}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"sentences\": [\"The operation is not safe\", \"It blocks the caller\", \"It is slow\"]}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent("{\"ranges\": [{\"from\": \"p1.1\", \"to\": \"p1.2\"} {\"from\": \"p3.1\", \"to\": \"p3.1\"}]}", "{\"ranges\": []}"))
                .isFalse();
    }

    @Test
    void keepsContent_countsOnlyQuotedValuesNotPropertyNamesOrAnApostropheBeforeTheJson() {
        assertThat(HyperionStructuredOutputs.keepsContent("Here's the answer: {\"verdict\" : \"it's fine\"", "{\"verdict\": \"it's fine\"}")).isTrue();
        assertThat(HyperionStructuredOutputs.keepsContent("{'verdict': 'fine', 'note': 'checked'", "{\"verdict\": \"fine\", \"note\": \"checked\"}")).isTrue();
    }

    @Test
    void keepsContent_rejectsARepairThatChangesOrMovesABooleanOrANumber() {
        String broken = "Here are 2 questions: {\"options\": [{\"text\": \"PUT\", \"correct\": True} {\"text\": \"POST\", \"correct\": false}], \"difficulty\": 2";

        // a comma-only repair, with Python's True written as true, keeps everything
        assertThat(HyperionStructuredOutputs.keepsContent(broken,
                "{\"options\": [{\"text\": \"PUT\", \"correct\": true}, {\"text\": \"POST\", \"correct\": false}], \"difficulty\": 2}")).isTrue();
        // swapping the key keeps every string but not the booleans in order
        assertThat(HyperionStructuredOutputs.keepsContent(broken,
                "{\"options\": [{\"text\": \"PUT\", \"correct\": false}, {\"text\": \"POST\", \"correct\": true}], \"difficulty\": 2}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent(broken,
                "{\"options\": [{\"text\": \"PUT\", \"correct\": true}, {\"text\": \"POST\", \"correct\": false}], \"difficulty\": 3}")).isFalse();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"options\": [{\"text\": \"PUT\", \"correct\": true}, {\"text\": \"POST\", \"correct\": false}]}")).isFalse();
    }

    @Test
    void keepsContent_rejectsARepairThatMovesAStringToAnotherPlace() {
        String ranges = "{\"ranges\": [{\"from\": \"l1\", \"to\": \"l2\", \"category\": \"OUTLINE\"} {\"from\": \"l9\", \"to\": \"l10\", \"category\": \"OUTLINE\"}]}";

        assertThat(HyperionStructuredOutputs.keepsContent(ranges,
                "{\"ranges\": [{\"from\": \"l1\", \"to\": \"l2\", \"category\": \"OUTLINE\"}, {\"from\": \"l9\", \"to\": \"l10\", \"category\": \"OUTLINE\"}]}")).isTrue();
        // pairing the ends anew keeps every string but would mark l3 to l8 as holding nothing to test
        assertThat(HyperionStructuredOutputs.keepsContent(ranges,
                "{\"ranges\": [{\"from\": \"l1\", \"to\": \"l10\", \"category\": \"OUTLINE\"}, {\"from\": \"l9\", \"to\": \"l2\", \"category\": \"OUTLINE\"}]}")).isFalse();

        String options = "{\"options\": [{\"text\": \"PUT\", \"correct\": true} {\"text\": \"POST\", \"correct\": false}]}";
        // swapping the texts keeps every string and the booleans in order but moves the key to the other option
        assertThat(HyperionStructuredOutputs.keepsContent(options, "{\"options\": [{\"text\": \"POST\", \"correct\": true}, {\"text\": \"PUT\", \"correct\": false}]}")).isFalse();
    }

    @Test
    void keepsContent_countsSingleQuotedValuesThatFollowEachOtherWithoutAComma() {
        String broken = "{'sentences': ['The operation is not safe' 'It blocks the caller' 'It is slow']}";

        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"sentences\": [\"The operation is not safe\", \"It blocks the caller\", \"It is slow\"]}")).isTrue();
        assertThat(HyperionStructuredOutputs.keepsContent(broken, "{\"sentences\": [\"The operation is not safe\", \"It blocks the caller\"]}")).isFalse();
    }

    @Test
    void poolSchemasUseOnlyKeywordsTheGrammarEngineSupports() {
        Map<String, OutputShape<?>> shapes = Map.of("generation", HyperionQuizQuestionPoolQuestionMapper.OUTPUT, "judge", HyperionQuizQuestionFilterService.OUTPUT, "figure",
                HyperionQuizQuestionPoolFigureService.FIGURE_OUTPUT);

        shapes.forEach((name, shape) -> {
            List<String> keywords = new ArrayList<>();
            collectKeys(new JsonMapper().readTree(shape.jsonSchema()), keywords);
            assertThat(keywords).as("keywords of the %s schema", name).doesNotContainAnyElementsOf(UNSUPPORTED_KEYWORDS);
            assertThat(keywords).as("keywords of the %s schema", name).contains("type", "properties", "required", "additionalProperties");
        });
    }

    /** Collects the keywords of a schema; the names under {@code properties} are field names, not keywords. */
    private static void collectKeys(JsonNode node, List<String> keys) {
        if (node.isObject()) {
            node.properties().forEach(property -> {
                keys.add(property.getKey());
                if ("properties".equals(property.getKey())) {
                    property.getValue().forEach(fieldSchema -> collectKeys(fieldSchema, keys));
                }
                else {
                    collectKeys(property.getValue(), keys);
                }
            });
        }
        else if (node.isArray()) {
            node.forEach(element -> collectKeys(element, keys));
        }
    }

    private Answer<Claims> read(String text, @Nullable String repaired) {
        UnaryOperator<@Nullable String> repair = broken -> {
            repairRequests.add(broken);
            return repaired;
        };
        return HyperionStructuredOutputs.read(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))), SHAPE, repair);
    }

    private @Nullable String repairWith(String broken) {
        repairRequests.add(broken);
        return null;
    }
}

package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;

class GradedDraftTest {

    private static final GradedDraft.Task TASK = new GradedDraft.Task("Greet", "Print a greeting.", List.of("test_greeting"));

    @Test
    void citesTheActualInputsForGeneratedTests() {
        var c = CAuthoringTools.create(List.of(), "Greeting", List.of(TASK), "solution", "starter", List.of(new CAuthoringTools.Example("test_greeting", "3\n", "3\n")),
                new JsonMapper());
        var ocaml = OcamlAuthoringTools.create(List.of(), "Greeting", List.of(TASK), "val greet : int -> int", "let greet n = n", "let greet _ = 0",
                List.of(new OcamlAuthoringTools.Example("test_greeting", "Assignment.greet 3", "3")));
        assertThat(c.gradingWitnesses()).containsExactly("3\n");
        assertThat(ocaml.gradingWitnesses()).containsExactly("Assignment.greet 3");
    }

    @Test
    void keepsPythonInputsAndMultilineAssertionsTogetherWhenTestsUseTheSameVariableNames() {
        String tests = """
                from assignment.tickets import fare

                def test_greeting():
                    actual = fare(2)
                    assert actual == (
                        4
                    )

                def test_other():
                    actual = fare(3)
                    assert actual == (
                        6
                    )
                """;
        var task = new GradedDraft.Task("Fare", "Calculate the fare.", List.of("test_greeting", "test_other"));
        var draft = PythonDraft.create(List.of(), "Fares", List.of(task), List.of(new PythonDraft.Module("tickets", PythonFixture.SOLUTION, PythonFixture.STARTER)), tests);
        assertThat(draft.gradingWitnesses()).hasSize(2).anySatisfy(body -> assertThat(body).contains("fare(2)", "4").doesNotContain("fare(3)"))
                .anySatisfy(body -> assertThat(body).contains("fare(3)", "6").doesNotContain("fare(2)"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "~~~text\nhello", "````text\nhello\n```", "    ~~~text\nhello" })
    void rejectsUnclosedExamplesThatWouldHideTaskBindings(String example) {
        assertThatThrownBy(() -> GradedDraft.statement(example, List.of(TASK), Set.of("test_greeting"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("balanced code fences");
    }

    @Test
    void acceptsShorterFencesInsideAnExampleAndLongerClosingFences() {
        String examples = "````text\n```\n````\n\n~~~text\nhello\n~~~~";
        assertThat(GradedDraft.statement(examples, List.of(TASK), Set.of("test_greeting"))).isEqualTo(examples + "\n\n1. [task][Greet](test_greeting)\nPrint a greeting.\n");
    }
}

package de.tum.cit.aet.artemis.hyperion.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ConfirmedExampleTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            GRADLE | Fare.calculate(5, -2) | 1.50
            MAVEN  | Task.valid(0)         | false
            PYTEST | fare.cost(5, -2)      | 3
            GCC    | 5 3                   | total is 8
            DUNE   | valid 5 (-2)          | true
            """)
    void parsesOnlyWholeInstructorDirectives(GenerationBuildTool tool, String input, String expected) {
        assertThat(ConfirmedExample.parse("Describe an @example in prose.\r\n @example " + input + " => " + expected + "  \n", tool))
                .containsExactly(new ConfirmedExample(input, expected));
        assertThat(ConfirmedExample.parse(null, tool)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            GRADLE | Task.valid(1); other() => true
            GRADLE | Task.valid(010) => 8
            GRADLE | Task.valid(1) => 1 + 1
            MAVEN  | Task.valid() => true
            PYTEST | task.valid(foo()) => 1
            PYTEST | __import__(1) => 0
            PYTEST | task.valid(1) => print(1)
            GCC    | 0 => 1 => 2
            DUNE   | valid 1 + 1 => true
            DUNE   | valid 1 => 1.2
            """)
    void rejectsUnsupportedCallsAndExpressions(GenerationBuildTool tool, String input) {
        assertThatThrownBy(() -> ConfirmedExample.parse("@example " + input, tool)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void distinguishesConsoleWhitespaceButRejectsContradictoryExamplesOfTheSameCall() {
        String conflicting = "@example task.weather(1,2,3) => 0\n@example task.weather(1, 2, 3) => 1";
        assertThatThrownBy(() -> ConfirmedExample.parse(conflicting, GenerationBuildTool.PYTEST)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ConfirmedExample.parse(conflicting, GenerationBuildTool.GRADLE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ConfirmedExample.parse("@example f 1 2 => 0\n@example f  (1) 2 => 1", GenerationBuildTool.DUNE)).isInstanceOf(IllegalArgumentException.class);
        assertThat(ConfirmedExample.parse("@example 1 2 => 0\n@example 1  2 => 1", GenerationBuildTool.GCC)).hasSize(2);
    }

    @Test
    void rejectsIncompleteDuplicateAndExcessiveCases() {
        for (String invalid : List.of("", "a =>", "a", "a => b\n@example a => c", "a".repeat(161) + " => b",
                "a => b\n@example b => c\n@example c => d\n@example d => e\n@example e => f\n@example f => g")) {
            assertThatThrownBy(() -> ConfirmedExample.parse("@example " + invalid, GenerationBuildTool.GCC)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 3 })
    void preservesProofOverTheWireAndAcceptsOlderWorkersWithoutIt(int count) {
        var codec = new WorkerMessageCodec();
        var result = new VerificationResult(true, true, true, 2, List.of(), List.of(), count);
        String payload = codec.encodePayload(result);
        assertThat(payload.contains("verifiedExamples")).isEqualTo(count > 0);
        assertThat(codec.decodePayload(payload, VerificationResult.class)).isEqualTo(result);
    }
}

package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GradedDraftTest {

    private static final GradedDraft.Task TASK = new GradedDraft.Task("Greet", "Print a greeting.", List.of("test_greeting"));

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

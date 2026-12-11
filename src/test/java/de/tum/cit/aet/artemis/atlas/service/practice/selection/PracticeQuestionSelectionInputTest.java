package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.NOW;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.candidates;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.state;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.List;

import org.junit.jupiter.api.Test;

class PracticeQuestionSelectionInputTest {

    @Test
    void testRequiresTheTimeOfTheSelection() {
        assertThatNullPointerException().isThrownBy(() -> new PracticeQuestionSelectionInput(candidates(1, 3), 3, List.of(state(1)), 0, null));
    }

    @Test
    void testKeepsTheTimeOfTheSelection() {
        assertThat(new PracticeQuestionSelectionInput(candidates(1, 3), 3, List.of(state(1)), 0, NOW).now()).isEqualTo(NOW);
    }

    @Test
    void testAllowsCompetencyWithoutLastActivity() {
        PracticeCompetencyState state = new PracticeCompetencyState(1, 0.5, null, null);

        assertThat(state.lastActivity()).isNull();
    }

    @Test
    void testKeepsLastActivity() {
        assertThat(new PracticeCompetencyState(1, 0.5, null, NOW).lastActivity()).isEqualTo(NOW);
    }

    @Test
    void testRejectsNegativeQuizSizeAndCompetencyListedTwice() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeQuestionSelectionInput(List.of(), -1, List.of(), 0, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeQuestionSelectionInput(List.of(), 1, List.of(state(1), state(1)), 0, NOW));
    }

    @Test
    void testRejectsSignalOutsideZeroToOne() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeCompetencyState(1, 1.01, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeCompetencyState(1, Double.NaN, null, null));
    }
}

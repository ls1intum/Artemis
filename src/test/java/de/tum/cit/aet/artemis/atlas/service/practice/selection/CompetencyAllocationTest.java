package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.candidates;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.input;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.state;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.entry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class CompetencyAllocationTest {

    @Test
    void testRoundRobinGivesExtrasToFirstRanked() {
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(List.of(3L, 1L, 2L), Map.of(1L, 20, 2L, 20, 3L, 20), 10, 3);

        assertThat(allocation).containsExactly(entry(3L, 4), entry(1L, 3), entry(2L, 3));
    }

    @Test
    void testRoundRobinLimitsActiveCompetencies() {
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(List.of(1L, 2L, 3L), Map.of(1L, 20, 2L, 20, 3L, 20), 5, 2);

        assertThat(allocation).containsExactly(entry(1L, 3), entry(2L, 2));
    }

    @Test
    void testRoundRobinMovesUpNextCompetencyWhenOneRunsOut() {
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(List.of(7L, 2L, 4L), Map.of(7L, 3, 2L, 20, 4L, 12), 10, 2);

        assertThat(allocation).containsExactly(entry(7L, 3), entry(2L, 5), entry(4L, 2));
    }

    @Test
    void testRoundRobinSkipsCompetenciesWithoutCapacity() {
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(List.of(1L, 2L, 3L), Map.of(1L, 0, 3L, 20), 4, 2);

        assertThat(allocation).containsExactly(entry(3L, 4));
    }

    @Test
    void testRoundRobinAllocatesEverythingWhenTooFewCandidates() {
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(List.of(1L, 2L), Map.of(1L, 2, 2L, 3), 10, 1);

        assertThat(allocation).containsExactly(entry(1L, 2), entry(2L, 3));
    }

    @Test
    void testRoundRobinAllocatesNothingForEmptyRankingOrQuizSizeZero() {
        assertThat(CompetencyAllocation.roundRobin(List.of(), Map.of(), 10, 2)).isEmpty();
        assertThat(CompetencyAllocation.roundRobin(List.of(1L), Map.of(1L, 5), 0, 2)).isEmpty();
    }

    @Test
    void testRoundRobinRejectsNoActiveCompetency() {
        assertThatIllegalArgumentException().isThrownBy(() -> CompetencyAllocation.roundRobin(List.of(1L), Map.of(1L, 5), 5, 0));
    }

    @Test
    void testGroupingIgnoresCompetenciesWithoutStateAndCandidatesWithoutCompetency() {
        List<QuizQuestionPoolCandidateDTO> candidates = new ArrayList<>(candidates(1, 2));
        candidates.addAll(candidates(2, 2));
        candidates.add(new QuizQuestionPoolCandidateDTO(99L, null, QuizQuestionDifficulty.MEDIUM));

        var groups = CompetencyAllocation.groupByCompetency(input(candidates, 10, List.of(state(1)), 0));

        assertThat(groups).containsOnlyKeys(1L);
        assertThat(groups.get(1L)).containsExactlyElementsOf(candidates(1, 2));
    }

    @Test
    void testGroupingDoesNotDependOnInputOrder() {
        List<QuizQuestionPoolCandidateDTO> candidates = new ArrayList<>(candidates(1, 5));
        candidates.addAll(candidates(2, 5));
        List<QuizQuestionPoolCandidateDTO> reordered = new ArrayList<>(candidates);
        Collections.shuffle(reordered, new Random(42));

        var groups = CompetencyAllocation.groupByCompetency(input(candidates, 10, List.of(state(1), state(2)), 0));
        var reorderedGroups = CompetencyAllocation.groupByCompetency(input(reordered, 10, List.of(state(2), state(1)), 0));

        assertThat(reorderedGroups).isEqualTo(groups);
        assertThat(groups.get(1L)).containsExactlyElementsOf(candidates(1, 5));
    }
}

package de.tum.cit.aet.artemis.atlas.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyInfoDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeCompetencyState;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionInputType;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SignalSource;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;

@ExtendWith(MockitoExtension.class)
class PracticeCompetencyStateServiceTest {

    private static final long COURSE_ID = 1L;

    private static final Instant OLDER = Instant.parse("2026-11-01T10:00:00Z");

    private static final Instant NEWER = Instant.parse("2026-11-20T10:00:00Z");

    @Mock
    private CourseCompetencyRepository courseCompetencyRepository;

    @Mock
    private CompetencyProgressTestRepository competencyProgressRepository;

    private PracticeCompetencyStateService service;

    private User student;

    @BeforeEach
    void setUp() {
        service = new PracticeCompetencyStateService(courseCompetencyRepository, competencyProgressRepository);
        student = new User();
        student.setId(7L);
        when(courseCompetencyRepository.findAllPracticeCompetencyInfoByCourseId(COURSE_ID))
                .thenReturn(List.of(new PracticeCompetencyInfoDTO(10L, 100, null, null, 0L), new PracticeCompetencyInfoDTO(20L, 100, null, null, 0L)));
    }

    private void mockScores() {
        when(courseCompetencyRepository.findMasteryExercises(Set.of(10L, 20L)))
                .thenReturn(List.of(new MasteryExerciseDTO(10L, 100L, 10, null, false, 1, 1), new MasteryExerciseDTO(10L, 101L, 10, null, false, 1, 1)));
        when(courseCompetencyRepository.findMasteryResults(Set.of(100L, 101L), Set.of(student.getId())))
                .thenReturn(List.of(new MasteryResultDTO(student.getId(), 100L, 40, NEWER, NEWER.atZone(ZoneOffset.UTC)),
                        new MasteryResultDTO(student.getId(), 101L, 90, OLDER, OLDER.atZone(ZoneOffset.UTC))));
    }

    private PracticeCompetencyState stateOf(List<PracticeCompetencyState> states, long competencyId) {
        return states.stream().filter(state -> state.competencyId() == competencyId).findFirst().orElseThrow();
    }

    @Test
    void testLastActivityIsTheLatestResult() {
        mockScores();

        List<PracticeCompetencyState> states = service.loadCompetencyStates(COURSE_ID, student, SignalSource.MASTERY, Set.of(SelectionInputType.LAST_ACTIVITY));

        assertThat(stateOf(states, 10L).lastActivity()).isEqualTo(NEWER);
        // Without a linked exercise with a score, there is no last activity
        assertThat(stateOf(states, 20L).lastActivity()).isNull();
        // The signals were not requested, so no progress is loaded
        assertThat(states).extracting(PracticeCompetencyState::signal).containsOnly(0.0);
        verify(competencyProgressRepository, never()).findAllPracticeProgressByCourseIdAndUserId(anyLong(), anyLong());
    }

    @Test
    void testRecentScoreAndLastActivityShareOneScoreQuery() {
        mockScores();

        List<PracticeCompetencyState> states = service.loadCompetencyStates(COURSE_ID, student, SignalSource.RECENT_SCORE,
                Set.of(SelectionInputType.COMPETENCY_SIGNALS, SelectionInputType.LAST_ACTIVITY));

        // Ordered by completion date: 0.9, then 0.9 + 0.5 · (0.4 − 0.9) = 0.65
        assertThat(stateOf(states, 10L).signal()).isCloseTo(0.65, within(1e-9));
        assertThat(stateOf(states, 10L).lastActivity()).isEqualTo(NEWER);
        verify(courseCompetencyRepository, times(1)).findMasteryResults(anySet(), anySet());
    }

    @Test
    void testLoadsNoStudentDataWithoutRequestedInputs() {
        List<PracticeCompetencyState> states = service.loadCompetencyStates(COURSE_ID, student, SignalSource.RECENT_SCORE, Set.of());

        assertThat(states).extracting(PracticeCompetencyState::signal).containsOnly(0.0);
        assertThat(states).extracting(PracticeCompetencyState::lastActivity).containsOnlyNulls();
        verify(courseCompetencyRepository, never()).findMasteryResults(anySet(), anySet());
        verify(competencyProgressRepository, never()).findAllPracticeProgressByCourseIdAndUserId(anyLong(), anyLong());
    }

    @Test
    void testMasterySignalDoesNotLoadScoresWithoutLastActivity() {
        service.loadCompetencyStates(COURSE_ID, student, SignalSource.MASTERY, Set.of(SelectionInputType.COMPETENCY_SIGNALS));

        verify(competencyProgressRepository).findAllPracticeProgressByCourseIdAndUserId(COURSE_ID, student.getId());
        verify(courseCompetencyRepository, never()).findMasteryResults(anySet(), anySet());
    }
}

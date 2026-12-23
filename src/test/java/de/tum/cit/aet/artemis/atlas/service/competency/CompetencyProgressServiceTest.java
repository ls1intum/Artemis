package de.tum.cit.aet.artemis.atlas.service.competency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.ParticipantScoreService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryLectureUnitDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasterySubmissionCountDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathService;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;

@ExtendWith(MockitoExtension.class)
class CompetencyProgressServiceTest {

    private static final long COMPETENCY_ID = 42L;

    private static final long USER_ID = 101L;

    private static final long COURSE_ID = 7L;

    @Mock
    private CompetencyProgressTestRepository competencyProgressRepository;

    @Mock
    private LearningPathService learningPathService;

    @Mock
    private ParticipantScoreService participantScoreService;

    @Mock
    private CourseCompetencyRepository courseCompetencyRepository;

    private CompetencyProgressService competencyProgressService;

    private Competency competency;

    private User user;

    @BeforeEach
    void setUp() {
        competencyProgressService = new CompetencyProgressService(competencyProgressRepository, learningPathService, participantScoreService,
                Optional.<LectureUnitRepositoryApi>empty(), courseCompetencyRepository, mock(ResultRepository.class));

        Course course = new Course();
        course.setId(COURSE_ID);
        competency = new Competency();
        competency.setId(COMPETENCY_ID);
        competency.setCourse(course);

        user = new User();
        user.setId(USER_ID);
        user.setLogin("student1");

    }

    @Test
    void chunksLearnersAndOnlyRefreshesThePathOncePerCourse() {
        var users = LongStream.rangeClosed(1, 513).mapToObj(User::new).toList();
        var other = new Competency();
        other.setId(COMPETENCY_ID + 1);
        other.setCourse(competency.getCourse());
        var ids = Set.of(COMPETENCY_ID, other.getId());
        when(courseCompetencyRepository.findCourseIdById(anyLong())).thenReturn(Optional.of(COURSE_ID));
        when(courseCompetencyRepository.findMasteryExercises(anyLong())).thenReturn(List.of(new MasteryExerciseDTO(1, 10.0, null, false, 1.0, 1)));

        competencyProgressService.refreshForUsers(ids, users);

        verify(courseCompetencyRepository, times(6)).findMasteryResults(eq(Set.of(1L)), any());
        verify(competencyProgressRepository, times(6)).saveProgressBatch(anyLong(), any(), any());
        verify(learningPathService).updateLearningPathProgress(COURSE_ID, users.stream().map(User::getId).collect(Collectors.toSet()));
    }

    @Test
    void preservesRecencyAndCountsAttemptsIndependentlyOfCorrections() {
        var audit = Instant.parse("2026-01-10T00:00:00Z");
        var modified = audit.minusSeconds(30);
        var completion = ZonedDateTime.parse("2026-01-01T12:00Z");
        var users = Set.of(USER_ID);
        when(courseCompetencyRepository.findMasteryExercises(COMPETENCY_ID)).thenReturn(List.of(new MasteryExerciseDTO(1, 3.0, null, true, 0.75, 1),
                new MasteryExerciseDTO(2, 10.0, null, false, 0.5, 1), new MasteryExerciseDTO(3, 10.0, null, false, 0.5, 1)));
        when(courseCompetencyRepository.findMasteryResults(Set.of(1L, 2L, 3L), users)).thenReturn(List.of(new MasteryResultDTO(USER_ID, 1, 87.0, audit, modified, completion),
                new MasteryResultDTO(USER_ID, 2, 80.0, null, modified, completion), new MasteryResultDTO(USER_ID, 3, 50.0, null, null, completion)));
        when(courseCompetencyRepository.findMasterySubmissionCounts(Set.of(1L, 2L, 3L), users)).thenReturn(List.of(new MasterySubmissionCountDTO(USER_ID, 1, 4)));
        when(courseCompetencyRepository.findMasteryLectureUnits(COMPETENCY_ID, users)).thenReturn(List.of(new MasteryLectureUnitDTO(USER_ID, 9L, 0.5, true, true)));

        var input = CompetencyMasteryInputs.load(courseCompetencyRepository, COMPETENCY_ID, users).get(USER_ID);

        assertThat(input.exercises()).extracting(info -> info.lastModifiedDate()).containsExactlyInAnyOrder(audit, modified, completion.toInstant());
        assertThat(input.exercises()).filteredOn(info -> info.exerciseId() == 1).singleElement().satisfies(info -> {
            assertThat(info.lastPoints()).isEqualTo(2.6);
            assertThat(info.submissionCount()).isEqualTo(4);
        });
        assertThat(input.lectureUnits()).extracting(info -> info.completed()).containsExactlyInAnyOrder(true, false);
    }

    @Test
    void preservesThePreviousSummationOrderOnlyWhenTheInputsStillAgree() {
        var time = Instant.parse("2026-01-03T00:00:00Z");
        var scores = List.of(31.0, 60.0, 99.0, 32.0);
        var links = IntStream.range(0, 4).mapToObj(i -> new MasteryExerciseDTO(i + 1, 10.0, null, false, 1.0, 1)).toList();
        var rows = IntStream.range(0, 4).mapToObj(i -> new MasteryResultDTO(USER_ID, i + 1, scores.get(i), time, time, null)).toList();
        var order = IntStream.range(0, 4).mapToObj(i -> new CompetencyExerciseMasteryCalculationDTO(i + 1, 10.0, null, false, 1.0, scores.get(i), scores.get(i) / 10, time, 1))
                .toList();
        var counts = IntStream.range(0, 4).mapToObj(i -> new MasterySubmissionCountDTO(USER_ID, i + 1, 1)).toList();
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(courseCompetencyRepository.findMasteryExercises(COMPETENCY_ID)).thenReturn(links);
        when(courseCompetencyRepository.findMasteryResults(any(), any())).thenReturn(rows);
        when(courseCompetencyRepository.findMasterySubmissionCounts(any(), any())).thenReturn(counts);
        when(courseCompetencyRepository.findExerciseOrderAtRoundingBoundary(eq(COMPETENCY_ID), any())).thenReturn(new LinkedHashSet<>(order))
                .thenReturn(new LinkedHashSet<>(List.of(order.getLast(), order.get(1), order.get(2), order.getFirst()))).thenReturn(Set.of());

        // The same four scores straddle 55.5 in floating-point arithmetic. A missing reference cannot replace live data.
        assertThat(competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user).getProgress()).isEqualTo(55);
        assertThat(competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user).getProgress()).isEqualTo(56);
        assertThat(competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user).getProgress()).isBetween(55.0, 56.0);
    }

    private MasteryProgressDTO prior(Instant timestamp) {
        return new MasteryProgressDTO(USER_ID, 25.0, 1.0, null, timestamp);
    }

    @Test
    void skipsCalculationsForRecentlyRefreshedRead() {
        when(competencyProgressRepository.findProgressForRefresh(COMPETENCY_ID, Set.of(USER_ID))).thenReturn(List.of(prior(Instant.now())));
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);
        assertThat(result.getProgress()).isEqualTo(25.0);
        verify(courseCompetencyRepository, never()).findMasteryExercises(anyLong());
        verify(courseCompetencyRepository, never()).findMasteryLectureUnits(anyLong(), any());
        verify(competencyProgressRepository, never()).saveProgressBatch(anyLong(), any(), any());
        verify(learningPathService, never()).updateLearningPathProgress(anyLong(), eq(Set.of(USER_ID)));
    }

    @Test
    void shouldReconcileConcurrentProgressCreationWithoutDroppingTheUpdate() {
        var winner = prior(Instant.now());
        when(competencyProgressRepository.findProgressForRefresh(COMPETENCY_ID, Set.of(USER_ID))).thenReturn(List.of()).thenReturn(List.of(winner));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), any())).thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(courseCompetencyRepository.findMasteryExercises(COMPETENCY_ID)).thenReturn(List.of(new MasteryExerciseDTO(1, 10.0, null, false, 1.0, 1)));
        var newer = new MasteryResultDTO(USER_ID, 1, 80, null, Instant.now(), null);
        when(courseCompetencyRepository.findMasteryResults(Set.of(1L), Set.of(USER_ID))).thenReturn(List.of()).thenReturn(List.of(newer));

        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        assertThat(result.getProgress()).isEqualTo(80.0);
        verify(competencyProgressRepository).saveProgressBatch(COMPETENCY_ID, Map.of(USER_ID, winner), Map.of(USER_ID, result));
        verify(courseCompetencyRepository, times(2)).findMasteryResults(Set.of(1L), Set.of(USER_ID));
        verify(learningPathService).updateLearningPathProgress(COURSE_ID, Set.of(USER_ID));
    }

    @Test
    void shouldSkipPersistenceWhenTheRowVanishedDuringReconciliation() {
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), any(), any())).thenReturn(Set.of(USER_ID));

        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        assertThat(result.getProgress()).isEqualTo(100.0);
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), any(), any());
        verify(learningPathService, never()).updateLearningPathProgress(anyLong(), eq(Set.of(USER_ID)));
    }
}

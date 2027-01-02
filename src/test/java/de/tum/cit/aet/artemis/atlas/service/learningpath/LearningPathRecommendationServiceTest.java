package de.tum.cit.aet.artemis.atlas.service.learningpath;

import static de.tum.cit.aet.artemis.atlas.learningpath.util.LearningObjectFactory.recommendableCompetency;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;
import de.tum.cit.aet.artemis.atlas.dto.LearningPreferencesDTO;
import de.tum.cit.aet.artemis.atlas.dto.RecommendableCompetencyDTO;
import de.tum.cit.aet.artemis.atlas.learningpath.util.LearningObjectFactory;
import de.tum.cit.aet.artemis.atlas.service.LearningObjectService;
import de.tum.cit.aet.artemis.atlas.service.LearningObjectService.ExerciseProgress;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathRecommendationService.RecommendationState;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

class LearningPathRecommendationServiceTest {

    private LearningObjectService objects;

    private CompetencyProgressTestRepository progress;

    private LearningPathRecommendationService service;

    private de.tum.cit.aet.artemis.atlas.repository.CompetencyRelationRepository relations;

    private static final long USER_ID = 1L;

    @BeforeEach
    void setUp() {
        objects = mock(LearningObjectService.class);
        progress = mock(CompetencyProgressTestRepository.class);
        relations = mock(de.tum.cit.aet.artemis.atlas.repository.CompetencyRelationRepository.class);
        service = new LearningPathRecommendationService(relations, objects, progress, null, null, null, null, java.util.Optional.empty());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 3, 4, 5 })
    void gradePreferencesNeverRecommendCompletedExercisesAndKeepDifficultyOrdering(int aim) {
        var competency = competency(2L);
        competency.setMasteryThreshold(1);
        var easy = exercise(10L, DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY);
        var medium = exercise(11L, null, IncludedInOverallScore.INCLUDED_AS_BONUS);
        var hard = exercise(12L, DifficultyLevel.HARD, IncludedInOverallScore.NOT_INCLUDED);
        var completed = exercise(13L, DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY);
        competency.setExerciseLinks(Set.of(new CompetencyExerciseLink(competency, easy, 1.0), new CompetencyExerciseLink(competency, medium, 0.5),
                new CompetencyExerciseLink(competency, hard, 0.3), new CompetencyExerciseLink(competency, completed, 1.0)));
        var profile = new LearningPreferencesDTO(aim, 0, 0);
        var result = service.getRecommendedOrderOfLearningObjects(profile, recommendableCompetency(competency).learningObjects(), 1.0, true,
                () -> new ExerciseProgress(Set.of(completed.getId()), 0));
        assertThat(result).extracting(LearningObjectDTO::id)
                .containsExactlyElementsOf(aim == 5 ? List.of(easy.getId(), medium.getId(), hard.getId()) : List.of(easy.getId(), hard.getId()));
    }

    @Test
    void repetitionSelectsOnlyOldProgressAndOrdersOldestFirst() {
        var missing = competency(1L);
        var recent = competency(2L);
        var old = competency(3L);
        var oldest = competency(4L);
        recent.setUserProgress(Set.of(progressAt(Instant.now().minusSeconds(60))));
        old.setUserProgress(Set.of(progressAt(Instant.now().minusSeconds(20 * 86400))));
        oldest.setUserProgress(Set.of(progressAt(Instant.now().minusSeconds(30 * 86400))));
        old.setSoftDueDate(ZonedDateTime.now().minusDays(14));
        var state = state(Map.of(1L, missing, 2L, recent, 3L, old, 4L, oldest), List.of(1L), Map.of(1L, 0d));
        var profile = new LearningPreferencesDTO(0, 2, 0);
        assertThat(service.determineCompetenciesForRepeatedTests(state, profile)).extracting(RecommendableCompetencyDTO::id).containsExactly(oldest.getId(), old.getId());
    }

    @Test
    void navigationSkipsObjectsBeforeCurrentAndReturnsNullAtEnd() {
        var competency = competency(2L);
        competency.setMasteryThreshold(100);
        var first = exercise(10L, DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY);
        var second = exercise(11L, DifficultyLevel.MEDIUM, IncludedInOverallScore.INCLUDED_COMPLETELY);
        competency.setExerciseLinks(Set.of(new CompetencyExerciseLink(competency, first, 1.0), new CompetencyExerciseLink(competency, second, 0.5)));
        when(objects.getExerciseProgress(recommendableCompetency(competency).learningObjects(), USER_ID)).thenReturn(new ExerciseProgress(Set.of(), 0));
        var state = state(Map.of(2L, competency), List.of(2L), Map.of(2L, 10d));
        var profile = new LearningPreferencesDTO(0, 0, 0);
        var competencies = Set.of(recommendableCompetency(competency));
        var result = service.findLearningObject(USER_ID, competencies, profile, state, List.of(),
                new LearningPathNavigationObjectDTO(10L, false, "first", 2L, LearningObjectType.EXERCISE, false, false));
        assertThat(result.id()).isEqualTo(11L);
        assertThat(result.competencyId()).isEqualTo(2L);
        assertThat(result.completed()).isFalse();
        assertThat(service.findLearningObject(USER_ID, competencies, profile, state, List.of(), result)).isNull();
        assertThat(service.findLearningObject(USER_ID, competencies, profile, state, List.of(),
                new LearningPathNavigationObjectDTO(999L, false, "missing", 2L, LearningObjectType.EXERCISE, false, false))).isNull();
        verify(objects).getExerciseProgress(recommendableCompetency(competency).learningObjects(), USER_ID);
    }

    @Test
    void emptyFinishedPathOnlyOffersRepetitionAndFallsBackToPendingCourseWork() {
        var competency = competency(2L);
        var empty = state(Map.of(2L, competency), List.of(), Map.of(2L, 0d));
        assertThat(service.findLearningObject(USER_ID, Set.of(recommendableCompetency(competency)), new LearningPreferencesDTO(0, 0, 0), empty,
                List.of(recommendableCompetency(competency)), null)).isNull();
        var pending = state(Map.of(2L, competency), List.of(2L), Map.of(2L, 0d));
        assertThat(service.findLearningObject(USER_ID, Set.of(recommendableCompetency(competency)), new LearningPreferencesDTO(0, 0, 0), pending,
                List.of(recommendableCompetency(competency)), null)).isNull();
    }

    @Test
    void objectOfAMasteredCompetencyLeadsForwardToTheOpenOne() {
        var mastered = competency(1L);
        mastered.setMasteryThreshold(100);
        var progressOfMastered = new CompetencyProgress();
        progressOfMastered.setCompetency(mastered);
        progressOfMastered.setProgress(100.0);
        progressOfMastered.setConfidence(1.0);
        mastered.setUserProgress(Set.of(progressOfMastered));
        var open = competency(2L);
        open.setMasteryThreshold(100);
        var done = exercise(10L, DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY);
        var pending = exercise(11L, DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY);
        mastered.setExerciseLinks(Set.of(new CompetencyExerciseLink(mastered, done, 1.0)));
        open.setExerciseLinks(Set.of(new CompetencyExerciseLink(open, pending, 1.0)));
        when(objects.getExerciseProgress(recommendableCompetency(mastered).learningObjects(), USER_ID)).thenReturn(new ExerciseProgress(Set.of(10L), 10));
        when(objects.getExerciseProgress(recommendableCompetency(open).learningObjects(), USER_ID)).thenReturn(new ExerciseProgress(Set.of(), 0));
        var state = state(Map.of(1L, mastered, 2L, open), List.of(2L), Map.of(1L, 1d, 2L, 0d));

        var next = service.findLearningObject(USER_ID, Set.of(recommendableCompetency(mastered), recommendableCompetency(open)), new LearningPreferencesDTO(0, 0, 0), state,
                List.of(), new LearningPathNavigationObjectDTO(10L, true, "done", 1L, LearningObjectType.EXERCISE, false, false));

        assertThat(next.id()).isEqualTo(11L);
        assertThat(next.competencyId()).isEqualTo(2L);
        assertThat(next.repeatedTest()).isFalse();
    }

    @Test
    void finishedPathLeadsBackToItsLastObjectAndPathWithoutCompetenciesToNone() {
        var competency = competency(2L);
        competency.setMasteryThreshold(100);
        var exercise = exercise(10L, DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY);
        competency.setExerciseLinks(Set.of(new CompetencyExerciseLink(competency, exercise, 1.0)));
        when(objects.getExerciseProgress(recommendableCompetency(competency).learningObjects(), USER_ID)).thenReturn(new ExerciseProgress(Set.of(10L), 10));
        var profile = new LearningPreferencesDTO(0, 0, 0);

        assertThat(service.findPreviousLearningObject(USER_ID, Set.of(recommendableCompetency(competency)), profile, state(Map.of(2L, competency), List.of(), Map.of(2L, 1d)), null)
                .id()).isEqualTo(10L);

        assertThat(service.findPreviousLearningObject(USER_ID, Set.of(), profile, state(Map.of(), List.of(), Map.of()), null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "second", "first", "none", "repeat" })
    void previousNavigationRespectsObjectPositionAndRepetitionBoundary(String position) {
        var competency = competency(2L);
        competency.setMasteryThreshold(100);
        var first = exercise(10L, DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY);
        var second = exercise(11L, DifficultyLevel.MEDIUM, IncludedInOverallScore.INCLUDED_COMPLETELY);
        competency.setExerciseLinks(Set.of(new CompetencyExerciseLink(competency, first, 1.0), new CompetencyExerciseLink(competency, second, 0.5)));
        when(objects.getExerciseProgress(recommendableCompetency(competency).learningObjects(), USER_ID)).thenReturn(new ExerciseProgress(Set.of(), 0));
        var state = state(Map.of(2L, competency), List.of(2L), Map.of(2L, 100d));
        LearningPathNavigationObjectDTO current = position.equals("none") ? null
                : new LearningPathNavigationObjectDTO(position.equals("second") ? 11L : 10L, true, "Current", 2L, LearningObjectType.EXERCISE, position.equals("repeat"), false);
        var previous = service.findPreviousLearningObject(USER_ID, Set.of(recommendableCompetency(competency)), new LearningPreferencesDTO(0, 0, 0), state, current);
        if (position.equals("first")) {
            assertThat(previous).isNull();
        }
        else {
            assertThat(previous.id()).isEqualTo(position.equals("second") ? 10L : 11L);
            assertThat(previous.repeatedTest()).isFalse();
            assertThat(previous.competencyId()).isEqualTo(2L);
        }
    }

    @Test
    void recommendationPrefersOverdueCompetenciesAndCollapsesMatchingCluster() {
        var overdue = competency(1L);
        overdue.setMasteryThreshold(100);
        overdue.setSoftDueDate(ZonedDateTime.now().minusDays(20));
        var future = competency(2L);
        future.setMasteryThreshold(100);
        future.setSoftDueDate(ZonedDateTime.now().plusDays(20));
        var match = competency(3L);
        match.setMasteryThreshold(100);
        when(relations.findForRecommendations(Set.of(1L, 2L, 3L))).thenReturn(Set.of(new CompetencyRelationDTO(1L, 2L, 3L, RelationType.MATCHES)));
        var result = service.getRecommendedOrderOfNotMasteredCompetencies(
                new LinkedHashSet<>(List.of(recommendableCompetency(overdue), recommendableCompetency(future), recommendableCompetency(match))));
        assertThat(result.recommendedOrderOfCompetencies().getFirst()).isEqualTo(1L);
        assertThat(result.recommendedOrderOfCompetencies()).hasSize(2);
        assertThat(result.recommendedOrderOfCompetencies()).containsAnyOf(2L, 3L);
        verify(relations).findForRecommendations(Set.of(1L, 2L, 3L));
        verifyNoMoreInteractions(relations);
    }

    @Test
    void equallyUsefulCompetenciesKeepTheirOrder() {
        var competencies = new HashSet<RecommendableCompetencyDTO>();
        for (long id : new long[] { 33L, 2L, 17L, 1L, 18L, 40L }) {
            var competency = competency(id);
            competency.setMasteryThreshold(100);
            competencies.add(recommendableCompetency(competency));
        }
        when(relations.findForRecommendations(Set.of(1L, 2L, 17L, 18L, 33L, 40L))).thenReturn(Set.of());

        assertThat(service.getRecommendedOrderOfNotMasteredCompetencies(competencies).recommendedOrderOfCompetencies()).containsExactly(33L, 17L, 1L, 2L, 18L, 40L);
    }

    @Test
    void matchesAreTransitiveAndCountEachRelationshipToTheSamePrior() {
        var clusters = CompetencyCluster.groupByCompetency(Set.of(1L, 2L, 3L, 4L),
                Set.of(new CompetencyRelationDTO(1L, 2L, 1L, RelationType.MATCHES), new CompetencyRelationDTO(2L, 2L, 3L, RelationType.MATCHES),
                        new CompetencyRelationDTO(3L, 3L, 1L, RelationType.MATCHES), new CompetencyRelationDTO(4L, 1L, 4L, RelationType.EXTENDS),
                        new CompetencyRelationDTO(5L, 2L, 4L, RelationType.EXTENDS), new CompetencyRelationDTO(6L, 3L, 4L, RelationType.ASSUMES)));
        assertThat(clusters.get(1L)).isEqualTo(new CompetencyCluster(Set.of(1L, 2L, 3L), Set.of(4L), 2, 1, Map.of(1L, Set.of(4L), 2L, Set.of(4L), 3L, Set.of(4L))));
        assertThat(clusters.get(2L)).isSameAs(clusters.get(1L));
        assertThat(clusters.get(3L)).isSameAs(clusters.get(1L));
        assertThat(clusters.get(4L)).isEqualTo(new CompetencyCluster(Set.of(4L), Set.of(), 0, 0, Map.of()));
    }

    @Test
    void recommendationFetchesPrerequisitesOfMatchingCompetenciesOutsideThePathInOneBatch() {
        var first = competency(1L);
        first.setMasteryThreshold(100);
        var incoming = new CompetencyRelationDTO(1L, 2L, 1L, RelationType.MATCHES);
        var outgoing = new CompetencyRelationDTO(2L, 1L, 3L, RelationType.MATCHES);
        when(relations.findForRecommendations(Set.of(1L))).thenReturn(Set.of(incoming, outgoing));
        when(relations.findForRecommendations(Set.of(2L, 3L))).thenReturn(Set.of(incoming, outgoing, new CompetencyRelationDTO(3L, 3L, 4L, RelationType.ASSUMES)));
        var result = service.getRecommendedOrderOfNotMasteredCompetencies(Set.of(recommendableCompetency(first)));
        assertThat(result.clusters().get(1L)).isEqualTo(new CompetencyCluster(Set.of(1L, 2L, 3L), Set.of(4L), 0, 1, Map.of(3L, Set.of(4L))));
        assertThat(result.clusters().get(1L).directPriorsOf(1L)).isEmpty();
        assertThat(result.recommendedOrderOfCompetencies()).containsExactly(1L);
        verify(relations).findForRecommendations(Set.of(1L));
        verify(relations).findForRecommendations(Set.of(2L, 3L));
        verifyNoMoreInteractions(relations);
    }

    @Test
    void renderingLoadsPriorProgressOnlyWhenTheDirectPrerequisiteIsOutsideThePath() {
        var first = competency(1L);
        first.setMasteryThreshold(100);
        when(relations.findForRecommendations(Set.of(1L))).thenReturn(Set.of(new CompetencyRelationDTO(1L, 1L, 2L, RelationType.EXTENDS)));
        when(objects.getExerciseProgress(recommendableCompetency(first).learningObjects(), USER_ID)).thenReturn(new ExerciseProgress(Set.of(), 0));
        var state = service.getRecommendedOrderOfNotMasteredCompetencies(Set.of(recommendableCompetency(first)));
        assertThat(service.getOrderOfLearningObjectsForCompetency(recommendableCompetency(first), USER_ID, new LearningPreferencesDTO(0, 0, 0), false, state)).isEmpty();
        verify(progress).findPriorConfidences(1L, 1L);
        verifyNoMoreInteractions(progress);
    }

    @Test
    void emptyPathDoesNotReadRelations() {
        assertThat(service.getRecommendedOrderOfNotMasteredCompetencies(Set.of()).recommendedOrderOfCompetencies()).isEmpty();
        verifyNoInteractions(relations);
    }

    private Competency competency(long id) {
        var competency = new Competency();
        competency.setId(id);
        var course = new Course();
        course.setId(1L);
        competency.setCourse(course);
        return competency;
    }

    private ProgrammingExercise exercise(long id, DifficultyLevel difficulty, IncludedInOverallScore included) {
        var exercise = new ProgrammingExercise();
        exercise.setId(id);
        exercise.setTitle("Exercise " + id);
        exercise.setMaxPoints(10.0);
        exercise.setDifficulty(difficulty);
        exercise.setIncludedInOverallScore(included);
        return exercise;
    }

    private CompetencyProgress progressAt(Instant modified) {
        var progress = mock(CompetencyProgress.class);
        when(progress.getLastModifiedDate()).thenReturn(modified);
        return progress;
    }

    private RecommendationState state(Map<Long, CourseCompetency> competencies, List<Long> order, Map<Long, Double> mastery) {
        var competencyIdMap = competencies.values().stream().map(LearningObjectFactory::recommendableCompetency)
                .collect(Collectors.toMap(RecommendableCompetencyDTO::id, Function.identity()));
        return new RecommendationState(competencyIdMap, order, Set.of(), mastery, CompetencyCluster.groupByCompetency(competencies.keySet(), Set.of()), new HashMap<>());
    }
}

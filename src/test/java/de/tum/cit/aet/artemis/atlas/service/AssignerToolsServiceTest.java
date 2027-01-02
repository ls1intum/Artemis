package de.tum.cit.aet.artemis.atlas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.model.ToolContext;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.AppliedActionDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.OrchestratorToolContextKeys.AppliedActionsBuffer;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyExerciseLinkTestRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyLectureUnitLinkTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/** Unit tests for {@link AssignerToolsService}; relocated from the former monolithic OrchestratorToolsServiceTest. */
@ExtendWith(MockitoExtension.class)
class AssignerToolsServiceTest {

    private static final long COURSE_ID = 42L;

    private static final long OTHER_COURSE_ID = 99L;

    private static final String JUSTIFICATION = "Evidence test passed: solution demonstrates the competency stand-alone (band 1.0).";

    @Mock
    private CourseCompetencyRepository courseCompetencyRepository;

    @Mock
    private ExerciseTestRepository exerciseRepository;

    @Mock
    private CompetencyExerciseLinkTestRepository competencyExerciseLinkRepository;

    @Mock
    private CompetencyLectureUnitLinkTestRepository competencyLectureUnitLinkRepository;

    @Mock
    private LectureUnitRepositoryApi lectureUnitRepositoryApi;

    @Mock
    private CompetencyProgressApi competencyProgressApi;

    private AssignerToolsService service;

    private ToolContext toolContext;

    private List<AppliedActionDTO> appliedActions;

    private AppliedActionsBuffer appliedActionsBuffer;

    @BeforeEach
    void setUp() {
        service = new AssignerToolsService(new JsonMapper(), courseCompetencyRepository, exerciseRepository, competencyExerciseLinkRepository, competencyLectureUnitLinkRepository,
                Optional.of(lectureUnitRepositoryApi), Optional.of(competencyProgressApi));
        appliedActions = Collections.synchronizedList(new ArrayList<>());
        appliedActionsBuffer = new AppliedActionsBuffer(appliedActions);
        Map<String, Object> ctx = new HashMap<>();
        ctx.put(OrchestratorToolContextKeys.COURSE_ID_KEY, COURSE_ID);
        ctx.put(OrchestratorToolContextKeys.WORKER_MUTATION_ERROR_KEY, OrchestratorToolContextKeys.newWorkerMutationErrorMarker());
        ctx.put(OrchestratorToolContextKeys.WORKER_MUTATION_OUTCOME_COUNT_KEY, new AtomicInteger());
        ctx.put(OrchestratorToolContextKeys.WORKER_COMPLETION_KEY, OrchestratorToolContextKeys.newWorkerCompletionHolder());
        ctx.put(OrchestratorToolContextKeys.APPLIED_ACTIONS_KEY, appliedActionsBuffer);
        toolContext = new ToolContext(ctx);
    }

    @Test
    void assignExerciseToCompetency_newLink_createsAndTriggersProgressRecalcAndLogsWeight() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        ProgrammingExercise exercise = exerciseInCourse(20L, "Implement Quicksort", course);
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(exerciseRepository.findByIdElseThrow(20L)).thenReturn(exercise);
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.empty());

        String result = service.assignExerciseToCompetency(5L, 20L, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("\"status\":\"ok\"").contains("\"weight\":1.0");
        ArgumentCaptor<CompetencyExerciseLink> linkCaptor = ArgumentCaptor.forClass(CompetencyExerciseLink.class);
        verify(competencyExerciseLinkRepository).save(linkCaptor.capture());
        assertThat(linkCaptor.getValue().isGeneratedByAi()).isTrue();
        verify(competencyProgressApi).updateProgressByLearningObjectAsync(exercise);
        assertThat(appliedActions).singleElement().satisfies(a -> {
            assertThat(a.type()).isEqualTo(AppliedActionDTO.ActionType.ASSIGN);
            assertThat(a.exerciseId()).isEqualTo(20L);
            assertThat(a.weight()).isEqualTo(1.0);
            assertThat(a.justification()).isEqualTo(JUSTIFICATION);
        });
    }

    @Test
    void assignExerciseToCompetency_missingWeight_returnsError() {
        String result = service.assignExerciseToCompetency(5L, 20L, null, JUSTIFICATION, toolContext);

        assertThat(result).contains("weight is required");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignExerciseToCompetency_zeroWeight_returnsBandError() {
        String result = service.assignExerciseToCompetency(5L, 20L, 0.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("weight must be one of 1.0").contains("0.5").contains("0.3");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignExerciseToCompetency_weightAboveRange_returnsBandError() {
        String result = service.assignExerciseToCompetency(5L, 20L, 1.5, JUSTIFICATION, toolContext);

        assertThat(result).contains("weight must be one of 1.0").contains("0.5").contains("0.3");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignExerciseToCompetency_weightBetweenBands_returnsBandError() {
        // 0.7 is in (0, 1.0] but matches no band — the prompt forbids it and the code enforces it.
        String result = service.assignExerciseToCompetency(5L, 20L, 0.7, JUSTIFICATION, toolContext);

        assertThat(result).contains("weight must be one of 1.0");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignExerciseToCompetency_weightAtBandWithFloatTolerance_succeedsWithCanonicalBand() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Comp", "Desc", CompetencyTaxonomy.APPLY, course);
        ProgrammingExercise exercise = exerciseInCourse(20L, "Exercise", course);
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(exerciseRepository.findByIdElseThrow(20L)).thenReturn(exercise);
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.empty());

        // LLMs sometimes return 0.30000001 due to JSON float formatting; the canonical band is 0.3.
        String result = service.assignExerciseToCompetency(5L, 20L, 0.30000001, JUSTIFICATION, toolContext);

        assertThat(result).contains("\"status\":\"ok\"").contains("\"weight\":0.3");
        assertThat(appliedActions).singleElement().satisfies(a -> assertThat(a.weight()).isEqualTo(0.3));
    }

    @Test
    void assignExerciseToCompetency_missingJustification_returnsError() {
        String result = service.assignExerciseToCompetency(5L, 20L, 0.5, " ", toolContext);

        assertThat(result).contains("justification is required");
        assertThat(new AtlasWorkerTerminalToolService(new JsonMapper()).completeWorkerTask(false, "justification is required", toolContext)).contains("\"completed\":true");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignExerciseToCompetency_sameWeightAsExisting_isNoop() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        ProgrammingExercise exercise = exerciseInCourse(20L, "Implement Quicksort", course);
        CompetencyExerciseLink existing = new CompetencyExerciseLink(competency, exercise, 1.0);
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(exerciseRepository.findByIdElseThrow(20L)).thenReturn(exercise);
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.of(existing));

        String result = service.assignExerciseToCompetency(5L, 20L, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("noop");
        assertThat(new AtlasWorkerTerminalToolService(new JsonMapper()).completeWorkerTask(true, "Already in the requested state", toolContext)).contains("\"completed\":true");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
        verify(competencyProgressApi, never()).updateProgressByLearningObjectAsync(any());
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignExerciseToCompetency_reweightPreservesExistingAuthorship() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        ProgrammingExercise exercise = exerciseInCourse(20L, "Implement Quicksort", course);
        CompetencyExerciseLink existing = new CompetencyExerciseLink(competency, exercise, 0.5);
        existing.setGeneratedByAi(true);
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(exerciseRepository.findByIdElseThrow(20L)).thenReturn(exercise);
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.of(existing));

        service.assignExerciseToCompetency(5L, 20L, 1.0, JUSTIFICATION, toolContext);

        assertThat(existing.getWeight()).isEqualTo(1.0);
        assertThat(existing.isGeneratedByAi()).isTrue();
    }

    @Test
    void assignExerciseToCompetency_differentCourse_returnsError() {
        Course course = courseWithId(OTHER_COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));

        String result = service.assignExerciseToCompetency(5L, 20L, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("does not belong to the current course");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
    }

    @Test
    void unassignExerciseFromCompetency_existingLink_deletesAndLogs() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        ProgrammingExercise exercise = exerciseInCourse(20L, "Implement Quicksort", course);
        CompetencyExerciseLink existing = new CompetencyExerciseLink(competency, exercise, 1.0);
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.of(existing));

        String result = service.unassignExerciseFromCompetency(5L, 20L, JUSTIFICATION, toolContext);

        assertThat(result).contains("\"status\":\"ok\"");
        verify(competencyExerciseLinkRepository).deleteByExerciseIdAndCompetencyIds(20L, Set.of(5L));
        verify(competencyProgressApi).updateProgressByLearningObjectAsync(exercise);
        assertThat(appliedActions).singleElement().satisfies(a -> {
            assertThat(a.type()).isEqualTo(AppliedActionDTO.ActionType.UNASSIGN);
            assertThat(a.justification()).isEqualTo(JUSTIFICATION);
        });
    }

    @Test
    void unassignExerciseFromCompetency_missingLink_returnsNoop() {
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, courseWithId(COURSE_ID));
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.empty());

        String result = service.unassignExerciseFromCompetency(5L, 20L, JUSTIFICATION, toolContext);

        assertThat(result).contains("noop");
        assertThat(new AtlasWorkerTerminalToolService(new JsonMapper()).completeWorkerTask(true, "Already in the requested state", toolContext)).contains("\"completed\":true");
        verify(competencyExerciseLinkRepository, never()).deleteByExerciseIdAndCompetencyIds(anyLong(), any());
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void unassignExerciseFromCompetency_missingJustification_returnsError() {
        String result = service.unassignExerciseFromCompetency(5L, 20L, "", toolContext);

        assertThat(result).contains("justification is required");
        assertThat(new AtlasWorkerTerminalToolService(new JsonMapper()).completeWorkerTask(false, "justification is required", toolContext)).contains("\"completed\":true");
        verify(competencyExerciseLinkRepository, never()).deleteByExerciseIdAndCompetencyIds(anyLong(), any());
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void unassignExerciseFromCompetency_exerciseInDifferentCourse_returnsErrorWithoutDelete() {
        // Defense-in-depth: even if a stale cross-course link existed, the tool must refuse to
        // delete it because the linked exercise does not belong to the run's course context.
        Course currentCourse = courseWithId(COURSE_ID);
        Course otherCourse = courseWithId(OTHER_COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, currentCourse);
        ProgrammingExercise exercise = exerciseInCourse(20L, "Foreign Exercise", otherCourse);
        CompetencyExerciseLink staleLink = new CompetencyExerciseLink(competency, exercise, 1.0);
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.of(staleLink));

        String result = service.unassignExerciseFromCompetency(5L, 20L, JUSTIFICATION, toolContext);

        assertThat(result).contains("does not belong to the current course");
        verify(competencyExerciseLinkRepository, never()).deleteByExerciseIdAndCompetencyIds(anyLong(), any());
        verify(competencyProgressApi, never()).updateProgressByLearningObjectAsync(any());
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignExerciseToCompetency_examExercise_isRejectedDefenseInDepth() {
        // Defense in depth: even if an exam exercise reaches the tool layer, the assign tool must
        // not silently mutate course-wide competencies via the lazy exerciseGroup.exam.course chain.
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        ProgrammingExercise examExercise = examExercise(20L, "Exam Exercise");
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(exerciseRepository.findByIdElseThrow(20L)).thenReturn(examExercise);

        String result = service.assignExerciseToCompetency(5L, 20L, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("does not belong to the current course");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
    }

    @Test
    void writeQuotaReached_furtherWriteToolCallsReturnError() {
        for (int i = 0; i < OrchestratorToolContextKeys.MAX_WRITE_CALLS; i++) {
            assertThat(appliedActionsBuffer.tryReserveSlot(OrchestratorToolContextKeys.MAX_WRITE_CALLS)).isTrue();
        }
        assertThat(appliedActionsBuffer.tryReserveSlot(OrchestratorToolContextKeys.MAX_WRITE_CALLS)).isFalse();

        String assignResult = service.assignExerciseToCompetency(10L, 20L, 1.0, JUSTIFICATION, toolContext);
        String unassignResult = service.unassignExerciseFromCompetency(10L, 20L, JUSTIFICATION, toolContext);
        String assignLectureUnitResult = service.assignLectureUnitToCompetency(10L, 30L, 1.0, JUSTIFICATION, toolContext);
        String unassignLectureUnitResult = service.unassignLectureUnitFromCompetency(10L, 30L, JUSTIFICATION, toolContext);

        assertThat(assignResult).contains("Write tool call cap (" + OrchestratorToolContextKeys.MAX_WRITE_CALLS + ")");
        assertThat(unassignResult).contains("Write tool call cap (" + OrchestratorToolContextKeys.MAX_WRITE_CALLS + ")");
        assertThat(assignLectureUnitResult).contains("Write tool call cap (" + OrchestratorToolContextKeys.MAX_WRITE_CALLS + ")");
        assertThat(unassignLectureUnitResult).contains("Write tool call cap (" + OrchestratorToolContextKeys.MAX_WRITE_CALLS + ")");
        verify(competencyExerciseLinkRepository, never()).save(any(CompetencyExerciseLink.class));
        verify(competencyExerciseLinkRepository, never()).deleteByExerciseIdAndCompetencyIds(anyLong(), any());
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
        verify(competencyLectureUnitLinkRepository, never()).deleteByLectureUnitIdAndCompetencyId(anyLong(), anyLong());
    }

    // ---- Lecture-unit assign / unassign ----------------------------------------------------------

    private static final long LECTURE_UNIT_ID = 30L;

    private static final long COMPETENCY_ID = 5L;

    @Test
    void assignLectureUnitToCompetency_newLink_createsAndTriggersProgress() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        TextUnit unit = lectureUnitInCourse(LECTURE_UNIT_ID, "Recursion basics", course);
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(lectureUnitRepositoryApi.findWithLectureById(LECTURE_UNIT_ID)).thenReturn(Optional.of(unit));
        when(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(LECTURE_UNIT_ID, COMPETENCY_ID)).thenReturn(Optional.empty());

        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 0.5, JUSTIFICATION, toolContext);

        assertThat(result).contains("\"status\":\"ok\"").contains("\"weight\":0.5").contains("\"lectureUnitId\":30");
        ArgumentCaptor<CompetencyLectureUnitLink> linkCaptor = ArgumentCaptor.forClass(CompetencyLectureUnitLink.class);
        verify(competencyLectureUnitLinkRepository).save(linkCaptor.capture());
        assertThat(linkCaptor.getValue().isGeneratedByAi()).isTrue();
        verify(competencyProgressApi).updateProgressByLearningObjectAsync(unit);
        assertThat(appliedActions).singleElement().satisfies(a -> {
            assertThat(a.type()).isEqualTo(AppliedActionDTO.ActionType.ASSIGN);
            assertThat(a.lectureUnitId()).isEqualTo(LECTURE_UNIT_ID);
            assertThat(a.exerciseId()).isNull();
            assertThat(a.weight()).isEqualTo(0.5);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void assignLectureUnitToCompetency_reweightExistingLink_preservesProvenance(boolean generatedByAi) {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        TextUnit unit = lectureUnitInCourse(LECTURE_UNIT_ID, "Recursion basics", course);
        CompetencyLectureUnitLink existing = new CompetencyLectureUnitLink(competency, unit, 0.3);
        existing.setGeneratedByAi(generatedByAi);
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(lectureUnitRepositoryApi.findWithLectureById(LECTURE_UNIT_ID)).thenReturn(Optional.of(unit));
        when(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(LECTURE_UNIT_ID, COMPETENCY_ID)).thenReturn(Optional.of(existing));

        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("\"status\":\"ok\"").contains("\"weight\":1.0");
        verify(competencyLectureUnitLinkRepository).save(existing);
        assertThat(existing.getWeight()).isEqualTo(1.0);
        assertThat(existing.isGeneratedByAi()).isEqualTo(generatedByAi);
    }

    @Test
    void assignLectureUnitToCompetency_sameWeightAsExisting_isNoop() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        TextUnit unit = lectureUnitInCourse(LECTURE_UNIT_ID, "Recursion basics", course);
        CompetencyLectureUnitLink existing = new CompetencyLectureUnitLink(competency, unit, 0.5);
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(lectureUnitRepositoryApi.findWithLectureById(LECTURE_UNIT_ID)).thenReturn(Optional.of(unit));
        when(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(LECTURE_UNIT_ID, COMPETENCY_ID)).thenReturn(Optional.of(existing));

        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 0.5, JUSTIFICATION, toolContext);

        assertThat(result).contains("noop");
        assertThat(new AtlasWorkerTerminalToolService(new JsonMapper()).completeWorkerTask(true, "Already in the requested state", toolContext)).contains("\"completed\":true");
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
        verify(competencyProgressApi, never()).updateProgressByLearningObjectAsync(any());
        assertThat(appliedActions).isEmpty();
        assertThat(OrchestratorToolHelpers.hasWorkerMutationError(toolContext)).isFalse();
    }

    @Test
    void assignLectureUnitToCompetency_weightBetweenBands_returnsBandError() {
        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 0.7, JUSTIFICATION, toolContext);

        assertThat(result).contains("weight must be one of 1.0").contains("0.5").contains("0.3");
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
        assertThat(appliedActions).isEmpty();
    }

    @Test
    void assignLectureUnitToCompetency_exerciseUnit_isRejected() {
        // CourseCompetency.prePersistOrUpdate would silently strip an ExerciseUnit link, so the tool must reject it up front.
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        ExerciseUnit exerciseUnit = new ExerciseUnit();
        exerciseUnit.setLecture(lectureInCourse(course));
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(lectureUnitRepositoryApi.findWithLectureById(LECTURE_UNIT_ID)).thenReturn(Optional.of(exerciseUnit));

        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("not a linkable lecture unit");
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
        assertThat(appliedActions).isEmpty();
        assertThat(OrchestratorToolHelpers.hasWorkerMutationError(toolContext)).isTrue();
    }

    @Test
    void assignLectureUnitToCompetency_blankAttachmentDescription_isRejected() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        AttachmentVideoUnit unit = new AttachmentVideoUnit();
        unit.setId(LECTURE_UNIT_ID);
        unit.setDescription(" ");
        unit.setLecture(lectureInCourse(course));
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(lectureUnitRepositoryApi.findWithLectureById(LECTURE_UNIT_ID)).thenReturn(Optional.of(unit));

        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("not a linkable lecture unit");
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
        assertThat(appliedActions).isEmpty();
        assertThat(OrchestratorToolHelpers.hasWorkerMutationError(toolContext)).isTrue();
    }

    @Test
    void assignLectureUnitToCompetency_differentCourse_returnsError() {
        Course current = courseWithId(COURSE_ID);
        Course other = courseWithId(OTHER_COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, current);
        TextUnit unit = lectureUnitInCourse(LECTURE_UNIT_ID, "Foreign unit", other);
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(lectureUnitRepositoryApi.findWithLectureById(LECTURE_UNIT_ID)).thenReturn(Optional.of(unit));

        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("not a linkable lecture unit");
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
        assertThat(OrchestratorToolHelpers.hasWorkerMutationError(toolContext)).isTrue();
    }

    @Test
    void assignLectureUnitToCompetency_lectureApiAbsent_failsClosed() {
        AssignerToolsService noLectureService = new AssignerToolsService(new JsonMapper(), courseCompetencyRepository, exerciseRepository, competencyExerciseLinkRepository,
                competencyLectureUnitLinkRepository, Optional.empty(), Optional.of(competencyProgressApi));
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));

        String result = noLectureService.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 1.0, JUSTIFICATION, toolContext);

        assertThat(result).contains("not a linkable lecture unit");
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
        assertThat(OrchestratorToolHelpers.hasWorkerMutationError(toolContext)).isTrue();
    }

    @Test
    void assignLectureUnitToCompetency_missingCourseContext_failsClosed() {
        String result = service.assignLectureUnitToCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, 1.0, JUSTIFICATION, new ToolContext(Map.of()));

        assertThat(result).contains("No course context");
        verify(competencyLectureUnitLinkRepository, never()).save(any(CompetencyLectureUnitLink.class));
    }

    @Test
    void unassignLectureUnitFromCompetency_existingLink_deletesAndLogs() {
        Course course = courseWithId(COURSE_ID);
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        TextUnit unit = lectureUnitInCourse(LECTURE_UNIT_ID, "Recursion basics", course);
        CompetencyLectureUnitLink existing = new CompetencyLectureUnitLink(competency, unit, 1.0);
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(LECTURE_UNIT_ID, COMPETENCY_ID)).thenReturn(Optional.of(existing));
        when(lectureUnitRepositoryApi.findWithLectureById(LECTURE_UNIT_ID)).thenReturn(Optional.of(unit));

        String result = service.unassignLectureUnitFromCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, JUSTIFICATION, toolContext);

        assertThat(result).contains("\"status\":\"ok\"");
        verify(competencyLectureUnitLinkRepository).deleteByLectureUnitIdAndCompetencyId(LECTURE_UNIT_ID, COMPETENCY_ID);
        verify(competencyProgressApi).updateProgressByLearningObjectAsync(unit);
        assertThat(appliedActions).singleElement().satisfies(a -> {
            assertThat(a.type()).isEqualTo(AppliedActionDTO.ActionType.UNASSIGN);
            assertThat(a.lectureUnitId()).isEqualTo(LECTURE_UNIT_ID);
        });
    }

    @Test
    void unassignLectureUnitFromCompetency_missingLink_returnsNoop() {
        CourseCompetency competency = newCompetency(COMPETENCY_ID, "Target", "Desc", CompetencyTaxonomy.APPLY, courseWithId(COURSE_ID));
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(LECTURE_UNIT_ID, COMPETENCY_ID)).thenReturn(Optional.empty());

        String result = service.unassignLectureUnitFromCompetency(COMPETENCY_ID, LECTURE_UNIT_ID, JUSTIFICATION, toolContext);

        assertThat(result).contains("noop");
        assertThat(new AtlasWorkerTerminalToolService(new JsonMapper()).completeWorkerTask(true, "Already in the requested state", toolContext)).contains("\"completed\":true");
        verify(competencyLectureUnitLinkRepository, never()).deleteByLectureUnitIdAndCompetencyId(anyLong(), anyLong());
        assertThat(appliedActions).isEmpty();
        assertThat(OrchestratorToolHelpers.hasWorkerMutationError(toolContext)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "context", "competencyId", "objectId", "weight", "justification", "missingCompetency", "foreignCompetency" })
    void assignAndUnassignValidationNeverMutatesLinks(String invalid) {
        ToolContext context = invalid.equals("context") ? null : toolContext;
        Long competencyId = invalid.equals("competencyId") ? null : 5L;
        Long objectId = invalid.equals("objectId") ? null : 20L;
        Double weight = invalid.equals("weight") ? null : 0.5;
        String justification = invalid.equals("justification") ? " " : JUSTIFICATION;
        if (invalid.equals("foreignCompetency")) {
            when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(newCompetency(5L, "Foreign", "Desc", CompetencyTaxonomy.APPLY, courseWithId(OTHER_COURSE_ID))));
        }
        assertThat(service.assignExerciseToCompetency(competencyId, objectId, weight, justification, context)).contains("error");
        assertThat(service.assignLectureUnitToCompetency(competencyId, objectId, weight, justification, context)).contains("error");
        if (!invalid.equals("weight")) {
            assertThat(service.unassignExerciseFromCompetency(competencyId, objectId, justification, context)).contains("error");
            assertThat(service.unassignLectureUnitFromCompetency(competencyId, objectId, justification, context)).contains("error");
        }
        assertThat(appliedActions).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(competencyExerciseLinkRepository, competencyLectureUnitLinkRepository, competencyProgressApi);
    }

    @Test
    void unassignRejectsLinkWithMissingExerciseAndMissingLectureUnit() {
        var competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, courseWithId(COURSE_ID));
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.of(new CompetencyExerciseLink()));
        when(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(20L, 5L)).thenReturn(Optional.of(new CompetencyLectureUnitLink()));
        assertThat(service.unassignExerciseFromCompetency(5L, 20L, JUSTIFICATION, toolContext)).contains("does not belong");
        assertThat(service.unassignLectureUnitFromCompetency(5L, 20L, JUSTIFICATION, toolContext)).contains("not a linkable lecture unit");
        verify(competencyExerciseLinkRepository, never()).deleteByExerciseIdAndCompetencyIds(anyLong(), any());
        verify(competencyLectureUnitLinkRepository, never()).deleteByLectureUnitIdAndCompetencyId(anyLong(), anyLong());
    }

    @Test
    void unassignUsesStableFallbackNamesForUntitledObjects() {
        var course = courseWithId(COURSE_ID);
        var competency = newCompetency(5L, "Target", "Desc", CompetencyTaxonomy.APPLY, course);
        var exercise = exerciseInCourse(20L, null, course);
        var unit = lectureUnitInCourse(30L, null, course);
        unit.setContent("Learning");
        when(courseCompetencyRepository.findById(5L)).thenReturn(Optional.of(competency));
        var exerciseLink = new CompetencyExerciseLink(competency, exercise, 0.5);
        var unitLink = new CompetencyLectureUnitLink(competency, unit, 0.5);
        when(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(20L, 5L)).thenReturn(Optional.of(exerciseLink));
        when(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(30L, 5L)).thenReturn(Optional.of(unitLink));
        when(lectureUnitRepositoryApi.findWithLectureById(30L)).thenReturn(Optional.of(unit));
        assertThat(service.unassignExerciseFromCompetency(5L, 20L, JUSTIFICATION, toolContext)).contains("ok");
        assertThat(service.unassignLectureUnitFromCompetency(5L, 30L, JUSTIFICATION, toolContext)).contains("ok");
        assertThat(appliedActions).extracting(AppliedActionDTO::detail).containsExactly("Removed link between exercise exercise 20 and competency Target.",
                "Removed link between lecture unit lecture unit 30 and competency Target.");
    }

    private static TextUnit lectureUnitInCourse(long id, String name, Course course) {
        TextUnit unit = new TextUnit();
        unit.setId(id);
        unit.setName(name);
        unit.setContent(name + " content");
        unit.setLecture(lectureInCourse(course));
        return unit;
    }

    private static Lecture lectureInCourse(Course course) {
        Lecture lecture = new Lecture();
        lecture.setCourse(course);
        return lecture;
    }

    private static Course courseWithId(long id) {
        Course course = new Course();
        course.setId(id);
        return course;
    }

    private static CourseCompetency newCompetency(long id, String title, String description, CompetencyTaxonomy taxonomy, Course course) {
        Competency competency = new Competency(title, description, null, CourseCompetency.DEFAULT_MASTERY_THRESHOLD, taxonomy, false);
        competency.setId(id);
        competency.setCourse(course);
        return competency;
    }

    private static ProgrammingExercise exerciseInCourse(long id, String title, Course course) {
        ProgrammingExercise exercise = new ProgrammingExercise();
        exercise.setId(id);
        exercise.setTitle(title);
        exercise.setCourse(course);
        return exercise;
    }

    private static ProgrammingExercise examExercise(long id, String title) {
        // Course is intentionally null on the exercise itself; it lives behind exerciseGroup→exam→course.
        ProgrammingExercise exercise = new ProgrammingExercise();
        exercise.setId(id);
        exercise.setTitle(title);
        exercise.setExerciseGroup(new ExerciseGroup());
        return exercise;
    }
}

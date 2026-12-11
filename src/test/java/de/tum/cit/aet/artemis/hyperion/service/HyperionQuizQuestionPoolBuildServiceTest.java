package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalMap;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuild;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Category;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Range;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCellCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolFigureDescriptionRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPlanService.Cell;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

class HyperionQuizQuestionPoolBuildServiceTest {

    @Mock
    private HyperionQuizQuestionPoolMaterialService materialService;

    @Mock
    private CourseCompetencyApi courseCompetencyApi;

    @Mock
    private HyperionQuizQuestionFilterService filterService;

    @Mock
    private HyperionQuizQuestionPoolScreeningService screeningService;

    @Mock
    private HyperionQuizQuestionPoolFigureService figureService;

    @Mock
    private LLMTokenUsageService llmTokenUsageService;

    @Mock
    private QuizQuestionPoolItemRepository itemRepository;

    @Mock
    private HyperionCourseSettingsService settingsService;

    @Mock
    private CourseTestRepository courseRepository;

    @Mock
    private QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    @Mock
    private QuizQuestionPoolFigureDescriptionRepository figureDescriptionRepository;

    @Mock
    private QuizQuestionPoolBuildRepository buildRepository;

    @Mock
    private DistributedDataProvider distributedDataProvider;

    @Mock
    private ChatModel chatModel;

    private LocalMap<Long, String> leases;

    private LocalMap<Long, HyperionCourseSettings> buildSettings;

    private LocalMap<String, Boolean> cancellations;

    private AutoCloseable mocks;

    private Course course;

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        leases = new LocalMap<>();
        buildSettings = new LocalMap<>();
        cancellations = new LocalMap<>();
        lenient().when(distributedDataProvider.<Long, String>getMap(HyperionQuizQuestionPoolBuildService.BUILD_LEASES)).thenReturn(leases);
        lenient().when(distributedDataProvider.<Long, HyperionCourseSettings>getMap(HyperionQuizQuestionPoolBuildService.BUILD_SETTINGS)).thenReturn(buildSettings);
        lenient().when(distributedDataProvider.<String, Boolean>getExpiringMap(eq(HyperionQuizQuestionPoolBuildService.BUILD_CANCELLATIONS), any())).thenReturn(cancellations);
        course = new Course();
        course.setId(5L);
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void planCells_splitsEachTypeOverTheDifficultiesInAFixedOrder() {
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 21, true, 5, 1, 4, 20, 50, 30, false, false);

        Map<Cell, Integer> targets = HyperionQuizQuestionPoolPlanService.planCells(Map.of(7L, List.of(2L, 1L), 3L, List.of(5L)), QuizQuestionGenerationLanguage.DE, settings);

        List<Cell> cells = List.copyOf(targets.keySet());
        assertThat(cells).hasSize(18);
        assertThat(cells.getFirst()).isEqualTo(new Cell(3L, 5L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.EASY));
        assertThat(cells.get(3)).isEqualTo(new Cell(3L, 5L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.EASY));
        assertThat(cells.get(6)).isEqualTo(new Cell(7L, 1L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.EASY));
        assertThat(cells.getLast()).isEqualTo(new Cell(7L, 2L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.HARD));
        assertThat(List.copyOf(targets.values()).subList(0, 6)).containsExactly(4, 11, 6, 1, 3, 1);
        assertThat(targets.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(3 * 26);
    }

    @Test
    void planCells_leavesOutDisabledMultipleChoiceAndDifficultiesWithoutAQuestion() {
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 1, false, 12, 1, 4, 20, 50, 30, false, false);

        Map<Cell, Integer> targets = HyperionQuizQuestionPoolPlanService.planCells(Map.of(7L, List.of(1L)), QuizQuestionGenerationLanguage.EN, settings);

        assertThat(targets).containsExactly(entry(new Cell(7L, 1L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM), 1));
    }

    @Test
    void planCells_isEmptyWithoutLectureUnits() {
        assertThat(HyperionQuizQuestionPoolPlanService.planCells(Map.of(), QuizQuestionGenerationLanguage.EN, HyperionCourseSettings.defaultSettings())).isEmpty();
    }

    @Test
    void describe_namesTheCountsTheCorrectOptionRangeAndTheDifficultyMix() {
        assertThat(HyperionQuizQuestionPoolBuildService.describe(new HyperionCourseSettings(false, 12, true, 6, 2, 3, 20, 50, 30, false, false)))
                .isEqualTo("12 single-choice, 6 multiple-choice (2-3 correct) per lecture unit, difficulty 20/50/30 %");
        assertThat(HyperionQuizQuestionPoolBuildService.describe(new HyperionCourseSettings(false, 12, false, 6, 1, 4, 20, 50, 30, false, false)))
                .isEqualTo("12 single-choice, no multiple-choice per lecture unit, difficulty 20/50/30 %");
    }

    @Test
    void splitByPercent_givesTheRemainderToTheLargestFractionsEarlierOnesFirst() {
        assertThat(HyperionQuizQuestionPoolPlanService.splitByPercent(21, new int[] { 20, 50, 30 })).containsExactly(4, 11, 6);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByPercent(25, new int[] { 20, 50, 30 })).containsExactly(5, 13, 7);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByPercent(12, new int[] { 20, 50, 30 })).containsExactly(2, 6, 4);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByPercent(1, new int[] { 20, 50, 30 })).containsExactly(0, 1, 0);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByPercent(7, new int[] { 0, 100, 0 })).containsExactly(0, 7, 0);
    }

    @Test
    void enqueue_topsEveryCellUpToItsTargetFromOneCountQuery() {
        HyperionQuizQuestionPoolBuildService service = service();
        Course course = new Course();
        course.setId(5L);
        Competency competency = new Competency();
        competency.setId(9L);
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit)));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 12, false, 12, 1, 4, 0, 100, 0, false, false));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List
                .of(new QuizQuestionPoolCellCountDTO(9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 10, 9)));

        int created = service.enqueue(course);

        ArgumentCaptor<List<QuizQuestionPoolItem>> saved = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(saved.capture());
        assertThat(created).isEqualTo(2);
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getItemIndex).containsExactly(10, 11);
    }

    @Test
    void enqueue_numbersNewItemsAboveTheHighestIndexOfACellWithGaps() {
        HyperionQuizQuestionPoolBuildService service = service();
        Course course = new Course();
        course.setId(5L);
        Competency competency = new Competency();
        competency.setId(9L);
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit)));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 2, false, 12, 1, 4, 0, 100, 0, false, false));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List
                .of(new QuizQuestionPoolCellCountDTO(9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 1, 1)));

        int created = service.enqueue(course);

        ArgumentCaptor<List<QuizQuestionPoolItem>> saved = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(saved.capture());
        assertThat(created).isEqualTo(1);
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getItemIndex).containsExactly(2);
    }

    @Test
    void plan_sumsTheTargetsAndCountsOnlyMissingPlacesWithoutCreatingItems() {
        HyperionQuizQuestionPoolBuildService service = service();
        Course course = new Course();
        course.setId(5L);
        Competency competency = new Competency();
        competency.setId(9L);
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit)));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 12, true, 4, 1, 4, 0, 100, 0, false, false));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List.of(
                new QuizQuestionPoolCellCountDTO(9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 15, 14),
                new QuizQuestionPoolCellCountDTO(9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 1, 0)));

        QuizQuestionPoolPlanDTO plan = service.plan(course);

        assertThat(plan).isEqualTo(new QuizQuestionPoolPlanDTO(16, 3));
        verify(itemRepository, never()).saveAll(any());
        assertThat(service.settingsOfRunningBuild(5L)).isNull();
    }

    @Test
    void enqueue_keepsTheSettingsOfTheBuildUntilReleased() {
        HyperionQuizQuestionPoolBuildService service = service();
        Course course = new Course();
        course.setId(5L);
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 3, true, 2, 1, 4, 20, 50, 30, false, false);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(materialService.findGroundableUnits(List.of())).thenReturn(Map.of());
        when(settingsService.getSettings(5L)).thenReturn(settings);
        String leaseToken = service.tryStart(5L);

        service.enqueue(course);

        assertThat(service.settingsOfRunningBuild(5L)).isEqualTo(settings);
        assertThat(service.settingsOfRunningBuild(6L)).isNull();
        service.release(5L, leaseToken);
        assertThat(service.settingsOfRunningBuild(5L)).isNull();
    }

    @Test
    void correctOptionCountFor_rotatesOverTheCourseRangeForMultipleChoiceItemsAndIsOneOtherwise() {
        HyperionCourseSettings defaults = HyperionCourseSettings.defaultSettings();
        HyperionCourseSettings narrow = new HyperionCourseSettings(false, 12, true, 12, 2, 3, 20, 50, 30, false, false);

        assertThat(List.of(1L, 2L, 3L, 4L, 5L).stream()
                .map(id -> HyperionQuizQuestionPoolBuildService.correctOptionCountFor(item(id, QuizQuestionGenerationType.MULTIPLE_CHOICE), defaults)).toList())
                .containsExactly(2, 3, 4, 1, 2);
        assertThat(List.of(1L, 2L, 3L, 4L).stream()
                .map(id -> HyperionQuizQuestionPoolBuildService.correctOptionCountFor(item(id, QuizQuestionGenerationType.MULTIPLE_CHOICE), narrow)).toList())
                .containsExactly(3, 2, 3, 2);
        assertThat(HyperionQuizQuestionPoolBuildService.correctOptionCountFor(item(2L, QuizQuestionGenerationType.SINGLE_CHOICE), defaults)).isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolBuildService.correctOptionCountFor(item(2L, QuizQuestionGenerationType.TRUE_FALSE), defaults)).isEqualTo(1);
    }

    @Test
    void requestCancel_isRefusedWithoutARunningBuild() {
        HyperionQuizQuestionPoolBuildService service = service();

        assertThat(service.requestCancel(5L)).isFalse();
        service.tryStart(5L);
        assertThat(service.requestCancel(5L)).isTrue();
    }

    @Test
    void build_stopsBeforeItsNextUnitOfWorkAndDropsThePendingItemsWhenCancelled() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        when(itemRepository.deleteAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING)).thenReturn(4);
        String leaseToken = service.tryStart(5L);
        assertThat(service.requestCancel(5L)).isTrue();

        assertThat(service.build(5L, 7L, leaseToken))
                .isEqualTo(new HyperionQuizQuestionPoolBuildService.BuildOutcome(0, 0, 0, 0, 0, HyperionQuizQuestionPoolBuildService.StopReason.CANCELLED));

        verify(itemRepository).deleteAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING);
        verify(itemRepository, never()).findAllByCourseIdAndState(anyLong(), any(), any());
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void build_stopsAtItsDeadlineAndKeepsThePendingItems() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        String leaseToken = service.tryStart(5L);

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, null, leaseToken, ZonedDateTime.now().minusMinutes(1));

        assertThat(outcome.stoppedAtDeadline()).isTrue();
        verify(itemRepository, never()).deleteAllByCourseIdAndState(anyLong(), any());
        verify(itemRepository, never()).findAllByCourseIdAndState(anyLong(), any(), any());
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void buildAndRelease_recordsThatTheBuildStoppedAtItsDeadline() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        when(buildRepository.findById(3L)).thenReturn(Optional.of(build));
        String leaseToken = service.tryStart(5L);

        service.buildAndRelease(5L, null, 3L, leaseToken, ZonedDateTime.now().minusMinutes(1));

        assertThat(build.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_AT_DEADLINE);
        assertThat(service.isRunning(5L)).isFalse();
    }

    @Test
    void buildAndRelease_recordsThatTheBuildWasCancelled() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        when(buildRepository.findById(3L)).thenReturn(Optional.of(build));
        String leaseToken = service.tryStart(5L);
        service.requestCancel(5L);

        service.buildAndRelease(5L, 7L, 3L, leaseToken);

        assertThat(build.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_BY_CANCEL);
        assertThat(service.isRunning(5L)).isFalse();
    }

    @Test
    void stopReason_namesWhyAnUnfinishedBuildStopped() {
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED.failure()).isNull();
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.DEADLINE.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_AT_DEADLINE);
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.CANCELLED.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_BY_CANCEL);
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.LEASE_LOST.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_LEASE_LOST);
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.GENERATION_UNAVAILABLE.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_GENERATION_UNAVAILABLE);
    }

    @Test
    void build_ignoresACancelRequestLeftForAnEarlierBuildOfTheCourse() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        String first = service.tryStart(5L);
        service.release(5L, first);
        cancellations.put(first, Boolean.TRUE);

        String second = service.tryStart(5L);
        service.build(5L, 7L, second);

        verify(itemRepository, never()).deleteAllByCourseIdAndState(anyLong(), any());
        verify(itemRepository).findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1));
    }

    @Test
    void release_leavesTheStateOfALaterBuildAlone() {
        HyperionQuizQuestionPoolBuildService service = service();
        String expired = service.tryStart(5L);
        leases.remove(5L);
        String later = service.tryStart(5L);
        buildSettings.put(5L, HyperionCourseSettings.defaultSettings());
        service.requestCancel(5L);

        service.release(5L, expired);

        assertThat(buildSettings.get(5L)).isEqualTo(HyperionCourseSettings.defaultSettings());
        assertThat(cancellations.get(later)).isTrue();
    }

    @Test
    void requestCancel_ofAnEarlierBuildDoesNotReplaceTheCancelRequestOfTheNextBuild() {
        HyperionQuizQuestionPoolBuildService service = service();
        String first = service.tryStart(5L);
        String delayedFirstLease = leases.get(5L);
        service.release(5L, first);
        String second = service.tryStart(5L);
        service.requestCancel(5L);

        cancellations.put(delayedFirstLease.substring(0, delayedFirstLease.lastIndexOf('|')), Boolean.TRUE);

        assertThat(cancellations.get(second)).isTrue();
        service.release(5L, second);
        assertThat(cancellations.get(second)).isNull();
    }

    @Test
    void release_clearsTheCancelRequestForTheNextBuild() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        String first = service.tryStart(5L);
        service.requestCancel(5L);
        service.release(5L, first);

        String second = service.tryStart(5L);
        service.build(5L, 7L, second);

        verify(itemRepository, never()).deleteAllByCourseIdAndState(anyLong(), any());
        verify(itemRepository).findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1));
    }

    @Test
    void build_stopsAfterRepeatedBatchesFailedInsteadOfTryingEveryItem() {
        // A pool of many items, served as the repository does: a failed batch goes back to the pool and is claimed again first, until its attempts are used up.
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(10, 1);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("Network is unreachable"));
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        // The generator does not answer, so the build stops when the third different batch fails, instead of using up the attempts of every item and logging a stack trace each
        // time.
        // The first two batches used up their attempts, the third has tried once and, like all later items, is still pending.
        int usedUpBatches = HyperionQuizQuestionPoolBuildService.MAX_CONSECUTIVE_FAILED_BATCHES - 1;
        verify(chatModel, times(usedUpBatches * HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS + 1)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.GENERATION_UNAVAILABLE);
        assertThat(items.subList(0, usedUpBatches)).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION));
        assertThat(items.subList(usedUpBatches, items.size())).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING));
    }

    @Test
    void build_goesOnWhenOnlyOneBatchIsRejectedEveryTime() {
        // The generator rejects the prompt of this batch every time, for example because of its content. That uses up the attempts of the batch, not the build.
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(1, 1);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("400: the prompt is rejected"));
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        verify(chatModel, times(HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);
        assertThat(items.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
    }

    @Test
    void build_countsTheRetriesOfOneBatchOnceWhenItsExhaustedItemsLeaveTheBatch() {
        // Three items of one cell are claimed together, with two attempts, one attempt and no attempt used up. Every failed call adds an attempt to each of them, so they leave the
        // batch one by one and each retry starts with another item, although it is still the same batch.
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(3, 3);
        items.get(0).setGenerationAttempts(2);
        items.get(1).setGenerationAttempts(1);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("400: the prompt is rejected"));
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        verify(chatModel, times(3)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);
        assertThat(items).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION));
    }

    @Test
    void build_recordsACancellationThatWasRequestedDuringTheCallThatReachedTheLimit() {
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(10, 1);
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);
        when(itemRepository.deleteAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING)).thenReturn(8);
        // The first call of the third batch is the one that reaches the limit: the cancellation is accepted while it runs.
        int limitReachingCall = (HyperionQuizQuestionPoolBuildService.MAX_CONSECUTIVE_FAILED_BATCHES - 1) * HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS + 1;
        AtomicInteger calls = new AtomicInteger();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == limitReachingCall) {
                assertThat(service.requestCancel(5L)).isTrue();
            }
            throw new IllegalStateException("Network is unreachable");
        });

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        // The instructor asked for the cancellation, so the pending items are dropped as for any cancelled build, instead of the build ending as unavailable and keeping them.
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.CANCELLED);
        verify(itemRepository).deleteAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING);
        assertThat(items).hasSize(10);
    }

    @Test
    void build_doesNotDropTheItemsOfTheBuildThatTookTheCourseWhenItsLeaseWasLostDuringTheCallThatReachedTheLimit() {
        stubPendingItemsOfOneCell(10, 1);
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);
        int limitReachingCall = (HyperionQuizQuestionPoolBuildService.MAX_CONSECUTIVE_FAILED_BATCHES - 1) * HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS + 1;
        AtomicInteger calls = new AtomicInteger();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == limitReachingCall) {
                // The call takes longer than the lease: another build took over the course, and a cancellation was accepted for this build in the meantime.
                assertThat(service.requestCancel(5L)).isTrue();
                leases.put(5L, "other-node/replacement|" + System.currentTimeMillis());
            }
            throw new IllegalStateException("Network is unreachable");
        });

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        // The pending items of the course now belong to the other build, so this build must not drop them.
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.LEASE_LOST);
        verify(itemRepository, never()).deleteAllByCourseIdAndState(anyLong(), any());
    }

    /**
     * Stubs a course whose pool holds the given number of pending items of one cell, handed out oldest first as long as they are pending, up to the batch size per generation call.
     */
    private List<QuizQuestionPoolItem> stubPendingItemsOfOneCell(int count, int batchSize) {
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        Competency competency = new Competency();
        competency.setId(9L);
        competency.setTitle("Recursion");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Base cases");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        stubMaterial(unit, "Every recursion ends at a base case.");
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        List<QuizQuestionPoolItem> items = new ArrayList<>();
        for (int id = 1; id <= count; id++) {
            items.add(pendingItem(id, course));
        }
        // The next pending item, as the repository returns it: the batch that failed before is claimed again first.
        when(itemRepository.findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1)))
                .thenAnswer(invocation -> items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.PENDING).limit(1).toList());
        when(itemRepository.findAllInCellWithState(5L, 9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.MEDIUM,
                QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 8)))
                .thenAnswer(invocation -> items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.PENDING).limit(batchSize).toList());
        when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenReturn(1);
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        return items;
    }

    @Test
    void build_promptsTheScreenedMaterialWithFiguresAndSpeechAndStoresItsTestableSlidePages() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        Competency competency = new Competency();
        competency.setId(9L);
        competency.setTitle("Recursion");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        AttachmentVideoUnit unit = new AttachmentVideoUnit();
        unit.setId(4L);
        unit.setName("Base cases");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        NumberedMaterial slides = new NumberedMaterial(
                HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Recursion\nEvery recursion ends at a base case", "Ask questions in the forum")), "fp-1");
        when(materialService.numberedMaterial(unit)).thenReturn(slides);
        when(materialService.maxMaterialCharacters()).thenReturn(60_000);
        when(screeningService.screeningOf(eq(course), eq(7L), eq(unit), eq(slides), any()))
                .thenReturn(new QuizQuestionPoolScreening(List.of(new Range("p2.1", "p2.1", Category.ORGANISATIONAL, "forum"))));
        when(figureService.descriptionsOf(eq(course), eq(7L), eq(unit), eq(slides), any())).thenReturn(Map.of(1, List.of("The calls form a chain that ends in a leaf.")));
        when(materialService.withTranscript(eq(unit), any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 12, false, 12, 1, 4, 20, 50, 30, true, true));
        QuizQuestionPoolItem item = pendingItem(1L, course);
        when(itemRepository.findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1))).thenReturn(List.of(item), List.of());
        when(itemRepository.findAllInCellWithState(5L, 9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.MEDIUM,
                QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 8))).thenReturn(List.of(item));
        when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenReturn(1);
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        AtomicReference<Prompt> prompt = new AtomicReference<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompt.set(invocation.getArgument(0));
            return new ChatResponse(List.of(new Generation(new AssistantMessage("{ \"questions\": [" + question("Alpha", 2) + "] }"))));
        });
        String leaseToken = service.tryStart(5L);

        service.build(5L, 7L, leaseToken);

        assertThat(prompt.get().getUserMessage().getText()).contains("[p1.2] Every recursion ends at a base case").contains("[p1.i1] The calls form a chain that ends in a leaf.")
                .contains("[p2.1] [not assessable] organisational");
        verify(materialService).withTranscript(eq(unit), any(), any());
        // page 1 holds a line to test besides its title; page 2 holds only the line the screening marked; the store is fenced on the material read
        verify(lectureUnitRepository).updateTestablePages(eq(5L), eq(4L), eq("fp-1"), eq(List.of(1)), any(ZonedDateTime.class));
    }

    @Test
    void build_stopsPreparingTheMaterialOnceAModelCallFindsTheBuildCancelledAndGivesTheBatchBack() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        Competency competency = new Competency();
        competency.setId(9L);
        competency.setTitle("Recursion");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        AttachmentVideoUnit unit = new AttachmentVideoUnit();
        unit.setId(4L);
        unit.setName("Base cases");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        NumberedMaterial slides = new NumberedMaterial(HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Recursion\nEvery recursion ends at a base case")), "fp-1");
        when(materialService.numberedMaterial(unit)).thenReturn(slides);
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 12, false, 12, 1, 4, 20, 50, 30, false, true));
        QuizQuestionPoolItem item = pendingItem(1L, course);
        when(itemRepository.findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1))).thenReturn(List.of(item), List.of());
        when(itemRepository.findAllInCellWithState(5L, 9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.MEDIUM,
                QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 8))).thenReturn(List.of(item));
        when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenReturn(1);
        String leaseToken = service.tryStart(5L);
        // The instructor cancels while the judge screens the unit, so the screening's model call learns that the build may not go on.
        AtomicReference<Boolean> mayGoOn = new AtomicReference<>();
        when(screeningService.screeningOf(eq(course), eq(7L), eq(unit), eq(slides), any())).thenAnswer(invocation -> {
            service.requestCancel(5L);
            mayGoOn.set(invocation.<BooleanSupplier>getArgument(4).getAsBoolean());
            return null;
        });

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        assertThat(mayGoOn.get()).isFalse();
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.CANCELLED);
        verify(figureService, never()).descriptionsOf(any(), any(), any(), any(), any());
        verify(chatModel, never()).call(any(Prompt.class));
        verify(lectureUnitRepository, never()).updateTestablePages(anyLong(), anyLong(), any(), any(), any());
        // the claimed item went back to the pool without a spent attempt, and the cancellation dropped it with the other pending items
        assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(item.getGenerationAttempts()).isZero();
        verify(itemRepository).deleteAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING);
    }

    @Test
    void build_assignsEveryQuestionToItsPositionAndRequiresTheAskedNumberOfCorrectOptions() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        Course course = new Course();
        course.setId(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        Competency competency = new Competency();
        competency.setId(9L);
        competency.setTitle("Recursion");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Base cases");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        stubMaterial(unit, "Every recursion ends at a base case.");
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        QuizQuestionPoolItem first = pendingItem(1L, course);
        QuizQuestionPoolItem second = pendingItem(2L, course);
        when(itemRepository.findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1))).thenReturn(List.of(first), List.of());
        when(itemRepository.findAllInCellWithState(5L, 9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.MEDIUM,
                QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 8))).thenReturn(List.of(first, second));
        when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenReturn(1);
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        AtomicReference<Prompt> prompt = new AtomicReference<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompt.set(invocation.getArgument(0));
            return new ChatResponse(List.of(new Generation(new AssistantMessage("{ \"questions\": [" + question("Alpha", 1) + "," + question("Beta", 3) + "] }"))));
        });
        String leaseToken = service.tryStart(5L);

        service.build(5L, 7L, leaseToken);

        assertThat(prompt.get().getUserMessage().getText())
                .contains("- question 1: exactly 2 of its 4 options correct, 2 wrong\n- question 2: exactly 3 of its 4 options correct, 1 wrong");
        assertThat(first.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(first.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_NO_VALID_QUESTION);
        assertThat(first.getQuestion()).isNull();
        assertThat(second.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
        assertThat(second.getQuestion().title()).isEqualTo("Beta");
        assertThat(second.getQuestion().options()).filteredOn(GeneratedQuizAnswerOptionDTO::correct).hasSize(3);
    }

    @Test
    void constructor_rejectsAnEmptyLease() {
        assertThatThrownBy(() -> new HyperionQuizQuestionPoolBuildService(mock(HyperionQuizQuestionPoolModelService.class), planService(), new HyperionPromptTemplateService(),
                preparationService(), filterService, llmTokenUsageService, itemRepository, settingsService, courseRepository, buildRepository, distributedDataProvider, 8, 30, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("build-lease-minutes");
    }

    @Test
    void tryStart_holdsTheLeaseUntilReleased() {
        HyperionQuizQuestionPoolBuildService service = service();

        String leaseToken = service.tryStart(5L);

        assertThat(leaseToken).isNotNull();
        assertThat(service.isRunning(5L)).isTrue();
        assertThat(service.tryStart(5L)).isNull();
        assertThat(service.tryStart(6L)).isNotNull();

        service.release(5L, leaseToken);

        assertThat(service.isRunning(5L)).isFalse();
        assertThat(service.tryStart(5L)).isNotNull();
    }

    @Test
    void tryStart_takesOverAnExpiredLease() {
        HyperionQuizQuestionPoolBuildService service = service();
        leases.put(5L, "other-node/dead|" + (System.currentTimeMillis() - Duration.ofMinutes(11).toMillis()));

        assertThat(service.isRunning(5L)).isFalse();
        String leaseToken = service.tryStart(5L);

        assertThat(leaseToken).isNotNull();
        assertThat(leases.get(5L)).startsWith(leaseToken + "|");
        assertThat(service.isRunning(5L)).isTrue();
    }

    @Test
    void renewLease_failsOnceAnotherBuildTookTheCourse() {
        HyperionQuizQuestionPoolBuildService service = service();
        String leaseToken = service.tryStart(5L);
        leases.put(5L, "other-node/replacement|" + System.currentTimeMillis());

        assertThat(service.renewLease(5L, leaseToken)).isFalse();
        assertThat(leases.get(5L)).startsWith("other-node/replacement|");
    }

    @Test
    void renewLease_extendsAnOverdueLeaseNobodyElseTook() {
        HyperionQuizQuestionPoolBuildService service = service();
        String leaseToken = service.tryStart(5L);
        leases.put(5L, leaseToken + "|" + (System.currentTimeMillis() - Duration.ofMinutes(11).toMillis()));

        assertThat(service.renewLease(5L, leaseToken)).isTrue();
        assertThat(service.isRunning(5L)).isTrue();
    }

    @Test
    void release_leavesTheLeaseOfAnotherBuildAlone() {
        HyperionQuizQuestionPoolBuildService service = service();
        String expired = service.tryStart(5L);
        leases.remove(5L);
        String replacement = service.tryStart(5L);

        service.release(5L, expired);

        assertThat(leases.get(5L)).startsWith(replacement + "|");
    }

    @Test
    void buildAndRelease_dropsAQueuedBuildWhenAnotherBuildTookTheCourse() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String expired = service.tryStart(5L);
        leases.remove(5L);
        String replacement = service.tryStart(5L);

        service.buildAndRelease(5L, 7L, 3L, expired);

        assertThat(leases.get(5L)).startsWith(replacement + "|");
        verify(courseRepository, never()).findByIdElseThrow(anyLong());
    }

    @Test
    void buildAndRelease_takesTheLeaseAgainWhenItExpiredAndTheCourseIsFree() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        when(courseRepository.findByIdElseThrow(5L)).thenThrow(new IllegalStateException("stop here"));
        String expired = service.tryStart(5L);
        leases.remove(5L);

        service.buildAndRelease(5L, 7L, 3L, expired);

        verify(courseRepository).findByIdElseThrow(5L);
        assertThat(service.isRunning(5L)).isFalse();
    }

    @Test
    void recordStart_storesTheTriggerAndTheEnqueuedCount() {
        HyperionQuizQuestionPoolBuildService service = service();
        when(buildRepository.save(any(QuizQuestionPoolBuild.class))).thenAnswer(invocation -> invocation.getArgument(0));

        QuizQuestionPoolBuild build = service.recordStart(course, QuizQuestionPoolBuildTrigger.SCHEDULED, 12);

        assertThat(build.getCourse()).isSameAs(course);
        assertThat(build.getTrigger()).isEqualTo(QuizQuestionPoolBuildTrigger.SCHEDULED);
        assertThat(build.getEnqueued()).isEqualTo(12);
        assertThat(build.getFinishedAt()).isNull();
    }

    @Test
    void enqueue_recordsNewUnitsAndFillsTheirCells() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of());

        int created = service.enqueue(course);

        assertThat(created).isEqualTo(12);
        ArgumentCaptor<Collection<QuizQuestionPoolLectureUnit>> records = ArgumentCaptor.captor();
        verify(lectureUnitRepository).saveAll(records.capture());
        assertThat(records.getValue()).singleElement().satisfies(poolUnit -> {
            assertThat(poolUnit.getLectureUnitId()).isEqualTo(4L);
            assertThat(poolUnit.getFingerprint()).isEqualTo("fp-1");
            assertThat(poolUnit.isExcluded()).isFalse();
            assertThat(poolUnit.getLastBuiltAt()).isNotNull();
        });
        ArgumentCaptor<List<QuizQuestionPoolItem>> items = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(items.capture());
        assertThat(items.getValue()).hasSize(12).allSatisfy(item -> {
            assertThat(item.getCompetencyId()).isEqualTo(9L);
            assertThat(item.getLectureUnitId()).isEqualTo(4L);
        });
        verify(itemRepository, never()).deleteAllByLectureUnitExceptReviewState(anyLong(), anyLong(), any());
    }

    @Test
    void enqueue_replacesUnreviewedAndFlagsApprovedItemsOfAChangedUnitAndClearsWhatWasReadFromItsEarlierMaterial() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-2");
        QuizQuestionPoolLectureUnit poolUnit = poolUnit(4L, "fp-1", false);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit));

        service.enqueue(course);

        // the questions go first and the record after them, which takes the new fingerprint and clears the earlier analysis in one statement: a
        // failure in between leaves the earlier fingerprint, so the next build finds the change again; the figure descriptions of the earlier
        // material go last, and builds never read them meanwhile
        InOrder order = inOrder(lectureUnitRepository, itemRepository, figureDescriptionRepository);
        order.verify(itemRepository).deleteAllByLectureUnitExceptReviewState(5L, 4L, QuizQuestionReviewState.APPROVED);
        order.verify(itemRepository).markMaterialChangedByLectureUnit(eq(5L), eq(4L), any(ZonedDateTime.class));
        order.verify(lectureUnitRepository).replaceMaterial(eq(5L), eq(4L), eq("fp-2"), any(ZonedDateTime.class));
        order.verify(figureDescriptionRepository).deleteAllOfOtherMaterial(5L, 4L);
        verify(lectureUnitRepository, never()).updateBuildState(anyLong(), anyLong(), any(), any());
    }

    @Test
    void enqueue_findsTheChangeAgainWhenTheReplacementOfAChangedUnitFailedBeforeItsRecordWasUpdated() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-2");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false)));
        when(itemRepository.markMaterialChangedByLectureUnit(eq(5L), eq(4L), any())).thenThrow(new IllegalStateException("database unavailable")).thenReturn(1);

        assertThatThrownBy(() -> service.enqueue(course)).isInstanceOf(IllegalStateException.class);
        // the record still names the earlier material, so the next build replaces the questions again before it records the new material
        verify(lectureUnitRepository, never()).replaceMaterial(anyLong(), anyLong(), any(), any());
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(anyLong(), anyLong());
        service.enqueue(course);

        verify(itemRepository, times(2)).deleteAllByLectureUnitExceptReviewState(5L, 4L, QuizQuestionReviewState.APPROVED);
        verify(lectureUnitRepository).replaceMaterial(eq(5L), eq(4L), eq("fp-2"), any(ZonedDateTime.class));
    }

    @Test
    void enqueue_replacesUnreviewedAndFlagsApprovedItemsOfAUnitThatLostItsMaterial() {
        HyperionQuizQuestionPoolBuildService service = service();
        Competency competency = new Competency();
        competency.setId(9L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of());
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false), poolUnit(6L, "fp-1", true), poolUnit(7L, null, false)));

        int created = service.enqueue(course);

        assertThat(created).isZero();
        InOrder order = inOrder(lectureUnitRepository, itemRepository, figureDescriptionRepository);
        order.verify(itemRepository).deleteAllByLectureUnitExceptReviewState(5L, 4L, QuizQuestionReviewState.APPROVED);
        order.verify(itemRepository).markMaterialChangedByLectureUnit(eq(5L), eq(4L), any(ZonedDateTime.class));
        order.verify(lectureUnitRepository).replaceMaterial(eq(5L), eq(4L), isNull(), any(ZonedDateTime.class));
        order.verify(figureDescriptionRepository).deleteAllOfOtherMaterial(5L, 4L);
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(5L, 6L);
        verify(itemRepository, never()).deleteAllByLectureUnitExceptReviewState(5L, 6L, QuizQuestionReviewState.APPROVED);
        verify(itemRepository, never()).deleteAllByLectureUnitExceptReviewState(5L, 7L, QuizQuestionReviewState.APPROVED);
    }

    @Test
    void enqueue_neverWritesTheExclusionOfAnExistingUnit() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit excludedUnit = textUnit(4L);
        TextUnit includedUnit = textUnit(6L);
        Competency competency = new Competency();
        competency.setId(9L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.of(excludedUnit, includedUnit)));
        when(materialService.fingerprintOf(eq(includedUnit), any())).thenReturn("fp-1");
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 12, false, 12, 1, 4, 0, 100, 0, false, false));
        QuizQuestionPoolLectureUnit excluded = poolUnit(4L, "fp-1", true);
        QuizQuestionPoolLectureUnit included = poolUnit(6L, "fp-1", false);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(excluded, included));

        service.enqueue(course);

        ArgumentCaptor<Collection<QuizQuestionPoolLectureUnit>> inserted = ArgumentCaptor.captor();
        verify(lectureUnitRepository).saveAll(inserted.capture());
        assertThat(inserted.getValue()).isEmpty();
        verify(lectureUnitRepository, never()).save(any(QuizQuestionPoolLectureUnit.class));
        verify(lectureUnitRepository, never()).updateExcluded(anyLong(), anyLong(), anyBoolean(), any());
        verify(lectureUnitRepository, never()).updateBuildState(eq(5L), eq(4L), any(), any());
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(6L), eq("fp-1"), any(ZonedDateTime.class));
    }

    @Test
    void enqueue_leavesAnUnchangedUnitAlone() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false)));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List
                .of(new QuizQuestionPoolCellCountDTO(9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 12, 11)));

        int created = service.enqueue(course);

        assertThat(created).isZero();
        verify(itemRepository, never()).deleteAllByLectureUnitExceptReviewState(anyLong(), anyLong(), any());
        verify(itemRepository, never()).markMaterialChangedByLectureUnit(anyLong(), anyLong(), any());
        verify(lectureUnitRepository, never()).replaceMaterial(anyLong(), anyLong(), any(), any());
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(anyLong(), anyLong());
    }

    @Test
    void enqueue_bringsAFingerprintOfAnEarlierVersionToTheCurrentFormWithoutReplacingQuestionsWhileTheSourcesAreUnchanged() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-current");
        when(materialService.isEarlierFingerprint("fp-earlier", "fp-current")).thenReturn(true);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-earlier", false)));

        service.enqueue(course);

        verify(itemRepository, never()).deleteAllByLectureUnitExceptReviewState(anyLong(), anyLong(), any());
        verify(itemRepository, never()).markMaterialChangedByLectureUnit(anyLong(), anyLong(), any());
        verify(lectureUnitRepository, never()).replaceMaterial(anyLong(), anyLong(), any(), any());
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(anyLong(), anyLong());
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(4L), eq("fp-current"), any(ZonedDateTime.class));
    }

    @Test
    void enqueue_numbersReplacementItemsAfterTheFlaggedOnes() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false)));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List
                .of(new QuizQuestionPoolCellCountDTO(9L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 0, 11)));

        int created = service.enqueue(course);

        ArgumentCaptor<List<QuizQuestionPoolItem>> saved = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(saved.capture());
        assertThat(created).isEqualTo(12);
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getItemIndex).containsExactly(12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23);
    }

    @Test
    void enqueue_dropsUnreviewedItemsOfAnExcludedUnitAndCreatesNoCells() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", true)));

        int created = service.enqueue(course);

        assertThat(created).isZero();
        verify(itemRepository).deleteAllByLectureUnitExceptReviewState(5L, 4L, QuizQuestionReviewState.APPROVED);
        verify(itemRepository, never()).markMaterialChangedByLectureUnit(anyLong(), anyLong(), any());
    }

    @Test
    void toQuestion_fallsBackToTheRequestedTypeWhenTheModelOmitsIt() {
        HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput generated = new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput(null, "Loop count",
                "How often does the body run?", 1,
                List.of(new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("5 times", true, "The body runs once per value from 0 to 4."),
                        new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("4 times", false, " ")),
                "The condition is checked before every iteration.");

        Optional<GeneratedQuizQuestionDTO> question = HyperionQuizQuestionPoolQuestionMapper.toQuestion(generated, QuizQuestionGenerationType.SINGLE_CHOICE);

        assertThat(question).hasValueSatisfying(mapped -> {
            assertThat(mapped.type()).isEqualTo(QuizQuestionGenerationType.SINGLE_CHOICE);
            assertThat(mapped.options()).extracting(GeneratedQuizAnswerOptionDTO::explanation).containsExactly("The body runs once per value from 0 to 4.", null);
            assertThat(mapped.explanation()).isEqualTo("The condition is checked before every iteration.");
        });
    }

    @Test
    void toQuestion_matchesTypeNamesIgnoringCaseAndSeparators() {
        List<HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput> options = List.of(new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("A", true, null));

        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput("single_choice", "T", "Q", null, options, null),
                QuizQuestionGenerationType.SINGLE_CHOICE)).hasValueSatisfying(mapped -> assertThat(mapped.type()).isEqualTo(QuizQuestionGenerationType.SINGLE_CHOICE));
        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(
                new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput("Multiple Choice", "T", "Q", null, options, null), QuizQuestionGenerationType.SINGLE_CHOICE))
                .hasValueSatisfying(mapped -> assertThat(mapped.type()).isEqualTo(QuizQuestionGenerationType.MULTIPLE_CHOICE));
        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput("essay", "T", "Q", null, options, null),
                QuizQuestionGenerationType.SINGLE_CHOICE)).isEmpty();
        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput(null, "T", "Q", null, null, null),
                QuizQuestionGenerationType.SINGLE_CHOICE)).isEmpty();
    }

    @Test
    void toQuestion_rewritesParenthesisAndBracketMathAsDollarMath() {
        HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput generated = new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput(null, "Dual",
                "Consider \\(\\max 5x_1\\) subject to\n\\[x_1 \\leq 4\\]\nand the code `f(\\(x\\))`.", 1,
                List.of(new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("\\(y_1 \\geq 5\\)", true, "Holds since \\(y_1 = 5\\)."),
                        new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("$y_1 \\leq 5$", false, null)),
                "Because \\(y_1 \\geq 5\\).");

        Optional<GeneratedQuizQuestionDTO> question = HyperionQuizQuestionPoolQuestionMapper.toQuestion(generated, QuizQuestionGenerationType.SINGLE_CHOICE);

        assertThat(question).hasValueSatisfying(mapped -> {
            assertThat(mapped.questionText()).isEqualTo("Consider $\\max 5x_1$ subject to\n$$x_1 \\leq 4$$\nand the code `f(\\(x\\))`.");
            assertThat(mapped.options()).extracting(GeneratedQuizAnswerOptionDTO::text).containsExactly("$y_1 \\geq 5$", "$y_1 \\leq 5$");
            assertThat(mapped.options()).extracting(GeneratedQuizAnswerOptionDTO::explanation).containsExactly("Holds since $y_1 = 5$.", null);
            assertThat(mapped.explanation()).isEqualTo("Because $y_1 \\geq 5$.");
        });
    }

    @Test
    void plainTitle_removesMarkdownButKeepsIdentifiers() {
        assertThat(HyperionQuizQuestionPoolQuestionMapper.plainTitle("Behavior of `continue` in a `while` loop")).isEqualTo("Behavior of continue in a while loop");
        assertThat(HyperionQuizQuestionPoolQuestionMapper.plainTitle("**Bounds** of $n!$ and *my_var*")).isEqualTo("Bounds of n! and my_var");
        assertThat(HyperionQuizQuestionPoolQuestionMapper.plainTitle("Calling `__init__` twice")).isEqualTo("Calling __init__ twice");
        assertThat(HyperionQuizQuestionPoolQuestionMapper.plainTitle(null)).isEmpty();
    }

    @Test
    void correctOptionCounts_listsTheCountOfEveryMultipleChoiceQuestion() {
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 0, true, 6, 1, 3, 20, 50, 30, false, false);

        assertThat(HyperionQuizQuestionPoolBuildService
                .correctOptionCounts(List.of(item(3L, QuizQuestionGenerationType.MULTIPLE_CHOICE), item(4L, QuizQuestionGenerationType.MULTIPLE_CHOICE)), settings))
                .isEqualTo("- question 1: exactly 1 of its 4 options correct, 3 wrong\n- question 2: exactly 2 of its 4 options correct, 2 wrong");
        assertThat(HyperionQuizQuestionPoolBuildService.correctOptionCounts(List.of(item(3L, QuizQuestionGenerationType.SINGLE_CHOICE)), settings))
                .isEqualTo("- every question: exactly 1 correct option");
    }

    @Test
    void saveIfStillOwned_savesAnItemWhoseClaimHolds() {
        HyperionQuizQuestionPoolBuildService service = service();
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(3L);
        when(itemRepository.save(item)).thenReturn(item);

        assertThat(service.saveIfStillOwned(item)).isTrue();
    }

    @Test
    void saveIfStillOwned_discardsTheResultWhenAnotherNodeTookTheItem() {
        HyperionQuizQuestionPoolBuildService service = service();
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(3L);
        when(itemRepository.save(item)).thenThrow(new ObjectOptimisticLockingFailureException(QuizQuestionPoolItem.class, 3L));

        assertThat(service.saveIfStillOwned(item)).isFalse();
    }

    @Test
    void build_throwsWithoutAConfiguredModel() {
        HyperionQuizQuestionPoolBuildService service = service();

        assertThatThrownBy(() -> service.build(5L, 7L, "lease")).isInstanceOf(ServiceUnavailableAlertException.class).hasMessageContaining("no LLM presets assigned");
    }

    @Test
    void buildAndRelease_recordsTheFailureAndReleasesTheLease() {
        HyperionQuizQuestionPoolBuildService service = service();
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        when(buildRepository.findById(3L)).thenReturn(Optional.of(build));
        String leaseToken = service.tryStart(5L);

        service.buildAndRelease(5L, 7L, 3L, leaseToken);

        assertThat(service.isRunning(5L)).isFalse();
        assertThat(build.getFinishedAt()).isNotNull();
        assertThat(build.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.BUILD_FAILED);
        verify(buildRepository).save(build);
    }

    /** The preparation of the material over the mocked material, screening and figure services. */
    private HyperionQuizQuestionPoolPreparationService preparationService() {
        return new HyperionQuizQuestionPoolPreparationService(materialService, screeningService, figureService, Optional.of(courseCompetencyApi), lectureUnitRepository);
    }

    private HyperionQuizQuestionPoolPlanService planService() {
        return new HyperionQuizQuestionPoolPlanService(materialService, Optional.of(courseCompetencyApi), itemRepository, settingsService, lectureUnitRepository,
                figureDescriptionRepository);
    }

    private void stubCompetencyWithUnit(long competencyId, TextUnit unit, String fingerprint) {
        Competency competency = new Competency();
        competency.setId(competencyId);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency));
        when(materialService.findGroundableUnits(List.of(competencyId))).thenReturn(Map.of(competencyId, List.of(unit)));
        lenient().when(materialService.fingerprintOf(eq(unit), any())).thenReturn(fingerprint);
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 12, false, 12, 1, 4, 0, 100, 0, false, false));
    }

    private static TextUnit textUnit(long id) {
        TextUnit unit = new TextUnit();
        unit.setId(id);
        unit.setContent("content");
        return unit;
    }

    private QuizQuestionPoolLectureUnit poolUnit(long lectureUnitId, String fingerprint, boolean excluded) {
        QuizQuestionPoolLectureUnit poolUnit = new QuizQuestionPoolLectureUnit();
        poolUnit.setId(lectureUnitId * 100);
        poolUnit.setCourse(course);
        poolUnit.setLectureUnitId(lectureUnitId);
        poolUnit.setFingerprint(fingerprint);
        poolUnit.setExcluded(excluded);
        return poolUnit;
    }

    private static QuizQuestionPoolItem item(long id, QuizQuestionGenerationType type) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(id);
        item.setQuestionType(type);
        return item;
    }

    private static QuizQuestionPoolItem pendingItem(long id, Course course) {
        QuizQuestionPoolItem item = item(id, QuizQuestionGenerationType.MULTIPLE_CHOICE);
        item.setCourse(course);
        item.setCompetencyId(9L);
        item.setLectureUnitId(4L);
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setItemIndex((int) id);
        item.setState(QuizQuestionPoolItemState.PENDING);
        item.setGenerationAttempts(0);
        item.setFilterAttempts(0);
        item.setVersion(0L);
        return item;
    }

    /** A multiple-choice question whose first {@code correctCount} options are correct. */
    private static String question(String title, int correctCount) {
        return """
                { "type": "multiple-choice", "title": "%s", "questionText": "Which claims about base cases hold?",
                  "options": [ { "text": "First claim", "correct": %s }, { "text": "Second claim", "correct": %s },
                               { "text": "Third claim", "correct": %s }, { "text": "Fourth claim", "correct": %s } ],
                  "explanation": "The marked claims follow from the material." }
                """.formatted(title, correctCount >= 1, correctCount >= 2, correctCount >= 3, correctCount >= 4);
    }

    /** Lets the material service number the given text as the unit's material, which the build screens and renders. */
    private void stubMaterial(LectureUnit unit, String text) {
        when(materialService.numberedMaterial(unit)).thenReturn(new NumberedMaterial(HyperionQuizQuestionPoolMaterial.numberText(text), "fp-1"));
        when(materialService.maxMaterialCharacters()).thenReturn(60_000);
    }

    private HyperionQuizQuestionPoolBuildService service() {
        HyperionQuizQuestionPoolModelService models = mock(HyperionQuizQuestionPoolModelService.class);
        lenient().when(models.generatorChatClient()).thenThrow(HyperionQuizQuestionPoolModelService.notConfigured());
        return new HyperionQuizQuestionPoolBuildService(models, planService(), new HyperionPromptTemplateService(), preparationService(), filterService, llmTokenUsageService,
                itemRepository, settingsService, courseRepository, buildRepository, distributedDataProvider, 8, 30, 10);
    }

    private HyperionQuizQuestionPoolBuildService serviceWithChatClient() {
        HyperionQuizQuestionPoolModelService models = mock(HyperionQuizQuestionPoolModelService.class);
        lenient().when(models.isConfigured()).thenReturn(true);
        lenient().when(models.generatorChatClient()).thenReturn(ChatClient.create(chatModel));
        lenient().when(models.generatorModel()).thenReturn("generator-x");
        return new HyperionQuizQuestionPoolBuildService(models, planService(), new HyperionPromptTemplateService(), preparationService(), filterService, llmTokenUsageService,
                itemRepository, settingsService, courseRepository, buildRepository, distributedDataProvider, 8, 30, 10);
    }
}

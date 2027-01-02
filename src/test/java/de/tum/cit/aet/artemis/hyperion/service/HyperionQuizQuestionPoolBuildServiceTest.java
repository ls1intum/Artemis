package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Api;
import de.tum.cit.aet.artemis.core.config.llm.LlmTestCatalog;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DefaultTimeToLiveDistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalMap;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionFailureMode;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuild;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Category;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Range;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCellCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUnitCompetencyDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitSummaryDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPendingUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolQuestionSectionDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolFigureDescriptionRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionChecks.Defect;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionFilterService.Candidate;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionFilterService.Outcome;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionFilterService.Verdict;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.SlideCount;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPlanService.Cell;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.MappedQuestion;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionsOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

class HyperionQuizQuestionPoolBuildServiceTest {

    /** The {@code build-lease-minutes} of the service under test. */
    private static final Duration LEASE_DURATION = Duration.ofMinutes(10);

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

    private LocalMap<String, HyperionCourseSettings> buildSettings;

    private LocalMap<String, Boolean> cancellations;

    private AutoCloseable mocks;

    private Course course;

    /** The questions one generation call asks for at most in the service under test. */
    private int generationBatchSize = 8;

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        leases = new LocalMap<>();
        buildSettings = new LocalMap<>();
        cancellations = new LocalMap<>();
        // The service sees the maps as the provider hands out an expiring map, with the lifetime it asks for; the tests read and change the entries directly.
        lenient().when(distributedDataProvider.<Long, String>getExpiringMap(eq(HyperionQuizQuestionPoolBuildService.BUILD_LEASES), any()))
                .thenAnswer(invocation -> new DefaultTimeToLiveDistributedMap<>(leases, invocation.getArgument(1)));
        lenient().when(distributedDataProvider.<Long, HyperionCourseSettings>getExpiringMap(eq(HyperionQuizQuestionPoolBuildService.BUILD_SETTINGS), any()))
                .thenAnswer(invocation -> new DefaultTimeToLiveDistributedMap<>(buildSettings, invocation.getArgument(1)));
        lenient().when(distributedDataProvider.<String, Boolean>getExpiringMap(eq(HyperionQuizQuestionPoolBuildService.BUILD_CANCELLATIONS), any())).thenReturn(cancellations);
        course = new Course();
        course.setId(5L);
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void planCells_splitsEachTypeOfAUnitByItsSlidesOverTheDifficultiesInAFixedOrder() {
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 20, true, 5, 1, 4, 20, 50, 30, false, false, false);

        Map<Cell, Integer> targets = HyperionQuizQuestionPoolPlanService.planCells(Map.of(5L, 20, 2L, 10, 1L, 47), QuizQuestionGenerationLanguage.DE, settings, 10);

        List<Cell> cells = List.copyOf(targets.keySet());
        assertThat(cells).hasSize(18);
        assertThat(cells.getFirst()).isEqualTo(new Cell(1L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.EASY));
        assertThat(cells.get(3)).isEqualTo(new Cell(1L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.EASY));
        assertThat(cells.get(6)).isEqualTo(new Cell(2L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.EASY));
        assertThat(cells.getLast()).isEqualTo(new Cell(5L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.HARD));
        // 47 slides: 94 single-choice questions rounded up to 100, 23.5 multiple-choice questions rounded up to 30
        assertThat(List.copyOf(targets.values()).subList(0, 6)).containsExactly(20, 50, 30, 6, 15, 9);
        // 10 slides: 20 single-choice and 5 multiple-choice questions, rounded up to 10
        assertThat(List.copyOf(targets.values()).subList(6, 12)).containsExactly(4, 10, 6, 2, 5, 3);
        assertThat(targets.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(100 + 30 + 20 + 10 + 40 + 10);
    }

    @Test
    void planCells_leavesOutDisabledMultipleChoiceDifficultiesWithoutAQuestionAndUnitsWithoutSlides() {
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 1, false, 10, 1, 4, 20, 50, 30, false, false, false);

        Map<Cell, Integer> targets = HyperionQuizQuestionPoolPlanService.planCells(Map.of(1L, 1, 2L, 0), QuizQuestionGenerationLanguage.EN, settings, 1);

        assertThat(targets).containsExactly(entry(new Cell(1L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM), 1));
        assertThat(HyperionQuizQuestionPoolPlanService.planCells(Map.of(), QuizQuestionGenerationLanguage.EN, HyperionCourseSettings.defaultSettings(), 10)).as("no lecture unit")
                .isEmpty();
    }

    @Test
    void planCells_isEmptyWithoutLectureUnits() {
        assertThat(HyperionQuizQuestionPoolPlanService.planCells(Map.of(), QuizQuestionGenerationLanguage.EN, HyperionCourseSettings.defaultSettings(), 10)).isEmpty();
    }

    @Test
    void targetOf_roundsTheSlidesTimesTheQuestionsPerTenSlidesUpToWholeGenerationCalls() {
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 20, true, 30, 1, 4, 20, 50, 30, false, false, false);

        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(20, QuizQuestionGenerationType.SINGLE_CHOICE, settings, 10)).as("40 questions, four calls").isEqualTo(40);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(47, QuizQuestionGenerationType.MULTIPLE_CHOICE, settings, 10)).as("141 questions, 15 calls").isEqualTo(150);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(21, QuizQuestionGenerationType.SINGLE_CHOICE, settings, 8)).as("42 questions, six calls of eight").isEqualTo(48);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(1, QuizQuestionGenerationType.SINGLE_CHOICE, settings, 10)).as("a single slide fills one call").isEqualTo(10);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(0, QuizQuestionGenerationType.SINGLE_CHOICE, settings, 10)).isZero();
        // the converted settings of a course that had 0.3 and 0.7 questions per slide plan as before
        HyperionCourseSettings converted = new HyperionCourseSettings(false, 3, false, 7, 1, 4, 20, 50, 30, false, false, false);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(100, QuizQuestionGenerationType.SINGLE_CHOICE, converted, 10)).as("exactly 30 questions, three calls")
                .isEqualTo(30);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(100, QuizQuestionGenerationType.MULTIPLE_CHOICE, converted, 10)).isEqualTo(70);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(101, QuizQuestionGenerationType.MULTIPLE_CHOICE, converted, 10)).as("70.7 questions, eight calls").isEqualTo(80);
        HyperionCourseSettings bounds = new HyperionCourseSettings(false, 1, true, 50, 1, 4, 20, 50, 30, false, false, false);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(10, QuizQuestionGenerationType.SINGLE_CHOICE, bounds, 10)).as("one question, one call").isEqualTo(10);
        assertThat(HyperionQuizQuestionPoolPlanService.targetOf(10, QuizQuestionGenerationType.MULTIPLE_CHOICE, bounds, 10)).as("50 questions, five calls").isEqualTo(50);
    }

    @Test
    void perDifficulty_splitsTheTargetOfAUnitByTheCourseShares() {
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 10, false, 10, 1, 4, 20, 50, 30, false, false, false);

        assertThat(HyperionQuizQuestionPoolPlanService.perDifficulty(150, settings)).containsExactly(30, 75, 45);
        assertThat(HyperionQuizQuestionPoolPlanService.perDifficulty(10, settings)).containsExactly(2, 5, 3);
        assertThat(HyperionQuizQuestionPoolPlanService.perDifficulty(0, settings)).containsExactly(0, 0, 0);
    }

    @Test
    void describe_namesTheQuestionsPerTenSlidesTheCorrectOptionRangeAndTheDifficultyMix() {
        assertThat(HyperionQuizQuestionPoolBuildService.describe(new HyperionCourseSettings(false, 10, true, 5, 2, 3, 20, 50, 30, false, false, false)))
                .isEqualTo("10 single-choice, 5 multiple-choice (2-3 correct) per 10 slides, difficulty 20/50/30 %");
        assertThat(HyperionQuizQuestionPoolBuildService.describe(new HyperionCourseSettings(false, 25, false, 5, 1, 4, 20, 50, 30, false, false, false)))
                .isEqualTo("25 single-choice, no multiple-choice per 10 slides, difficulty 20/50/30 %");
    }

    @Test
    void splitByWeights_givesTheRemainderToTheLargestFractionsEarlierOnesFirst() {
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(21, new int[] { 20, 50, 30 })).containsExactly(4, 11, 6);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(25, new int[] { 20, 50, 30 })).containsExactly(5, 13, 7);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(12, new int[] { 20, 50, 30 })).containsExactly(2, 6, 4);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(1, new int[] { 20, 50, 30 })).containsExactly(0, 1, 0);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(7, new int[] { 0, 100, 0 })).containsExactly(0, 7, 0);
        // weights that do not add up to 100, such as the pending items of every difficulty
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(10, new int[] { 8, 20, 12 })).containsExactly(2, 5, 3);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(5, new int[] { 4, 10, 6 })).containsExactly(1, 3, 1);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(2, new int[] { 0, 1, 1 })).containsExactly(0, 1, 1);
        assertThat(HyperionQuizQuestionPoolPlanService.splitByWeights(3, new int[] { 0, 0, 0 })).containsExactly(0, 0, 0);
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
        when(materialService.findLinkedUnitIds(Set.of(9L))).thenReturn(Map.of(9L, Set.of(4L)));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit)));
        when(materialService.slideCount(unit)).thenReturn(new SlideCount(12, "fp-1"));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 10, false, 10, 1, 4, 0, 100, 0, false, false, false));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(
                List.of(new QuizQuestionPoolCellCountDTO(4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 10, 9)));

        int created = service.enqueue(course, "lease");

        // 12 slides at one question each round up to two calls of eight
        ArgumentCaptor<List<QuizQuestionPoolItem>> saved = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(saved.capture());
        assertThat(created).isEqualTo(6);
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getItemIndex).containsExactly(10, 11, 12, 13, 14, 15);
    }

    @Test
    void enqueue_numbersNewItemsAboveTheHighestIndexOfTheirCell() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false, UNIT_SLIDES)));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List.of(cellOfUnitFour(2, 11)));

        // two items are left of a cell whose others were deleted one by one, so the new ones take the indices above the highest
        assertThat(service.enqueue(course, "lease")).isEqualTo(UNIT_SLIDES - 2);
        ArgumentCaptor<List<QuizQuestionPoolItem>> saved = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getItemIndex).containsExactlyElementsOf(IntStream.range(12, 10 + UNIT_SLIDES).boxed().toList());
    }

    @Test
    void enqueue_plansOneSetOfCellsForAUnitLinkedToSeveralCompetencies() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency(9L), competency(10L)));
        when(materialService.findGroundableUnits(List.of(9L, 10L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit), 10L, List.<LectureUnit>of(unit)));
        when(materialService.slideCount(unit)).thenReturn(new SlideCount(3, "fp-1"));
        when(settingsService.getSettings(5L)).thenReturn(TEN_MEDIUM_SINGLE_CHOICE);

        int created = service.enqueue(course, "lease");

        ArgumentCaptor<List<QuizQuestionPoolItem>> saved = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(saved.capture());
        verify(materialService, times(1)).slideCount(unit);
        assertThat(created).isEqualTo(8);
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getLectureUnitId).containsOnly(4L);
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getItemIndex).containsExactly(0, 1, 2, 3, 4, 5, 6, 7);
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
        when(materialService.findLinkedUnitIds(Set.of(9L))).thenReturn(Map.of(9L, Set.of(4L)));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit)));
        when(materialService.slideCount(unit)).thenReturn(new SlideCount(2, "fp-1"));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 10, false, 10, 1, 4, 0, 100, 0, false, false, false));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(
                List.of(new QuizQuestionPoolCellCountDTO(4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 7, 7)));

        int created = service.enqueue(course, "lease");

        ArgumentCaptor<List<QuizQuestionPoolItem>> saved = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(saved.capture());
        assertThat(created).isEqualTo(1);
        assertThat(saved.getValue()).extracting(QuizQuestionPoolItem::getItemIndex).containsExactly(8);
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
        when(materialService.findLinkedUnitIds(Set.of(9L))).thenReturn(Map.of(9L, Set.of(4L)));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit)));
        when(materialService.slideCount(unit)).thenReturn(new SlideCount(10, "fp-1"));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 15, true, 5, 1, 4, 0, 100, 0, false, false, false));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(
                List.of(new QuizQuestionPoolCellCountDTO(4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 17, 16),
                        new QuizQuestionPoolCellCountDTO(4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.MEDIUM, 1, 0)));

        QuizQuestionPoolPlanDTO plan = service.plan(course);

        // 10 slides: 15 single-choice questions round up to 16 and 5 multiple-choice questions to 8, in calls of eight
        assertThat(plan).isEqualTo(new QuizQuestionPoolPlanDTO(24, 7));
        verify(itemRepository, never()).saveAll(any());
        verify(lectureUnitRepository, never()).saveAll(any());
        assertThat(service.settingsOfRunningBuild(5L)).isNull();
    }

    @Test
    void plan_takesTheSlidesOfARecordAndCountsThemOnlyWhenTheRecordHasNone() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit counted = textUnit(4L);
        TextUnit uncounted = textUnit(6L);
        TextUnit excluded = textUnit(7L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency(9L)));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.of(counted, uncounted, excluded)));
        when(materialService.slideCount(uncounted)).thenReturn(new SlideCount(9, "fp-1"));
        when(lectureUnitRepository.findSummariesByCourseId(5L)).thenReturn(List.of(new QuizQuestionPoolLectureUnitSummaryDTO(4L, false, 17, null),
                new QuizQuestionPoolLectureUnitSummaryDTO(6L, false, null, null), new QuizQuestionPoolLectureUnitSummaryDTO(7L, true, 30, null)));
        when(settingsService.getSettings(5L)).thenReturn(TEN_MEDIUM_SINGLE_CHOICE);

        QuizQuestionPoolPlanDTO plan = service.plan(course);

        // 17 slides round up to 24 questions, 9 slides to 16, and the excluded unit gets none
        assertThat(plan).isEqualTo(new QuizQuestionPoolPlanDTO(40, 40));
        verify(materialService, never()).slideCount(counted);
        verify(materialService, never()).slideCount(excluded);
        verify(lectureUnitRepository, only()).findSummariesByCourseId(5L);
        verify(itemRepository, never()).saveAll(any());
    }

    @Test
    void enqueue_keepsTheSettingsOfTheBuildUntilReleased() {
        HyperionQuizQuestionPoolBuildService service = service();
        Course course = new Course();
        course.setId(5L);
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 30, true, 20, 1, 4, 20, 50, 30, false, false, false);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(materialService.findGroundableUnits(List.of())).thenReturn(Map.of());
        when(settingsService.getSettings(5L)).thenReturn(settings);
        String leaseToken = service.tryStart(5L);

        service.enqueue(course, leaseToken);

        assertThat(service.settingsOfRunningBuild(5L)).isEqualTo(settings);
        assertThat(remainingLifetime(buildSettings, leaseToken)).isGreaterThan(LEASE_DURATION.minusMinutes(1)).isLessThanOrEqualTo(LEASE_DURATION);
        assertThat(service.settingsOfRunningBuild(6L)).isNull();
        service.release(5L, leaseToken);
        assertThat(service.settingsOfRunningBuild(5L)).isNull();
    }

    @Test
    void correctOptionCountFor_rotatesOverTheCourseRangeForMultipleChoiceItemsAndIsOneOtherwise() {
        HyperionCourseSettings defaults = HyperionCourseSettings.defaultSettings();
        HyperionCourseSettings narrow = new HyperionCourseSettings(false, 120, true, 120, 2, 3, 20, 50, 30, false, false, false);

        assertThat(List.of(1L, 2L, 3L, 4L, 5L).stream()
                .map(id -> HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(item(id, QuizQuestionGenerationType.MULTIPLE_CHOICE), defaults)).toList())
                .containsExactly(2, 3, 4, 1, 2);
        assertThat(List.of(1L, 2L, 3L, 4L).stream()
                .map(id -> HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(item(id, QuizQuestionGenerationType.MULTIPLE_CHOICE), narrow)).toList())
                .containsExactly(3, 2, 3, 2);
        assertThat(HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(item(2L, QuizQuestionGenerationType.SINGLE_CHOICE), defaults)).isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(item(2L, QuizQuestionGenerationType.TRUE_FALSE), defaults)).isEqualTo(1);
    }

    @Test
    void mapQuestions_namesTheDefectOfEveryPositionWithoutAUsableQuestion() {
        Answer<PoolQuestionsOutput> answer = HyperionStructuredOutputs.read(answerWith(question("Alpha", 1), question("Beta", 3)), HyperionQuizQuestionPoolQuestionMapper.OUTPUT,
                broken -> {
                    throw new AssertionError("a valid answer needs no repair");
                });

        List<MappedQuestion> questions = HyperionQuizQuestionPoolQuestionMapper.mapQuestions(answer, QuizQuestionGenerationType.MULTIPLE_CHOICE, 5L, List.of(2, 3, 1), 3);

        assertThat(answer.reading()).isEqualTo(Reading.STRICT);
        assertThat(questions).extracting(MappedQuestion::defect).containsExactly(Defect.CORRECT_COUNT, null, Defect.MISSING);
        assertThat(questions.get(1).question().title()).isEqualTo("Beta");
        assertThat(HyperionQuizQuestionPoolGenerationService.noValidQuestion(Defect.CORRECT_COUNT)).isEqualTo("NO_VALID_QUESTION:CORRECT_COUNT");
    }

    @Test
    void mapQuestions_marksEveryPositionUnparseableWhenTheAnswerCannotBeRead() {
        assertThat(HyperionQuizQuestionPoolQuestionMapper.mapQuestions(Answer.unusable(Reading.REPAIR_FAILED), QuizQuestionGenerationType.MULTIPLE_CHOICE, 5L, List.of(1, 2), 3))
                .containsExactly(MappedQuestion.discarded(Defect.UNPARSEABLE), MappedQuestion.discarded(Defect.UNPARSEABLE));
    }

    @Test
    void build_repairsABrokenAnswerOnceWithoutUsingAnAttempt() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        String valid = "{ \"questions\": [" + question("Alpha", 2) + "] }";
        String broken = valid.replace("\"title\": \"Alpha\"", "\"title\": 'Alpha';");
        List<Prompt> prompts = new ArrayList<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompts.add(invocation.getArgument(0));
            return response(prompts.size() == 1 ? broken : valid);
        });

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(prompts).hasSize(2);
        assertThat(prompts.get(1).getUserMessage().getText()).contains(broken);
        QuizQuestionPoolItem item = pendingItemOfUnitFour;
        assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
        assertThat(item.getQuestion().title()).isEqualTo("Alpha");
        assertThat(item.getGenerationAttempts()).isEqualTo(1);
    }

    @Test
    void build_asksOnceMoreAfterACutOffAnswerInsteadOfRepairingIt() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        List<Prompt> prompts = new ArrayList<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompts.add(invocation.getArgument(0));
            return new ChatResponse(
                    List.of(new Generation(new AssistantMessage("{ \"questions\": [ { \"title\": \"Alp"), ChatGenerationMetadata.builder().finishReason("LENGTH").build())));
        });

        service.build(5L, 7L, service.tryStart(5L));

        // The same prompt once more, and no repair call for the cut-off answers.
        verify(chatModel, times(2)).call(any(Prompt.class));
        assertThat(prompts.get(1).getSystemMessage().getText()).isEqualTo(prompts.getFirst().getSystemMessage().getText());
        assertThat(prompts.get(1).getUserMessage().getText()).isEqualTo(prompts.getFirst().getUserMessage().getText()).contains("Number of Questions: 1");
        assertThat(pendingItemOfUnitFour.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(pendingItemOfUnitFour.getFailure()).isEqualTo("NO_VALID_QUESTION:UNPARSEABLE");
        assertThat(pendingItemOfUnitFour.getGenerationAttempts()).isEqualTo(1);
    }

    @Test
    void withShuffledOptions_keepsTheQuestionAndEveryOptionWithItsCorrectnessAndExplanation() {
        GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "HTTP", "Which methods are idempotent?",
                List.of(new GeneratedQuizAnswerOptionDTO("PUT", true, null, "Replacing twice leaves one state."),
                        new GeneratedQuizAnswerOptionDTO("DELETE", true, null, "A deleted resource stays deleted."),
                        new GeneratedQuizAnswerOptionDTO("POST", false, null, "Each request may create a resource."),
                        new GeneratedQuizAnswerOptionDTO("PATCH", false, null, "A patch may apply relative changes.")),
                "Think of repeated requests.", "Idempotent methods have the same effect once or many times.");

        GeneratedQuizQuestionDTO shuffled = HyperionQuizQuestionPoolGenerationService.withShuffledOptions(question,
                HyperionQuizQuestionPoolGenerationService.optionOrderSeed(3L, 1));

        assertThat(shuffled.options()).containsExactlyInAnyOrderElementsOf(question.options());
        assertThat(shuffled).usingRecursiveComparison().ignoringFields("options").isEqualTo(question);
        assertThat(HyperionQuizQuestionPoolGenerationService.withShuffledOptions(question, HyperionQuizQuestionPoolGenerationService.optionOrderSeed(3L, 1))).isEqualTo(shuffled);
    }

    @Test
    void withShuffledOptions_putsTheCorrectOptionAtEveryPositionAboutEquallyOften() {
        GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP", "Which method is idempotent?",
                List.of(new GeneratedQuizAnswerOptionDTO("PUT", true, null, null), new GeneratedQuizAnswerOptionDTO("POST", false, null, null),
                        new GeneratedQuizAnswerOptionDTO("PATCH", false, null, null), new GeneratedQuizAnswerOptionDTO("CONNECT", false, null, null)),
                null, null);
        int[] correctAt = new int[4];

        for (long itemId = 1; itemId <= 4_000; itemId++) {
            List<GeneratedQuizAnswerOptionDTO> options = HyperionQuizQuestionPoolGenerationService
                    .withShuffledOptions(question, HyperionQuizQuestionPoolGenerationService.optionOrderSeed(itemId, 1)).options();
            correctAt[IntStream.range(0, 4).filter(position -> options.get(position).correct()).findFirst().orElseThrow()]++;
        }

        assertThat(Arrays.stream(correctAt).boxed().toList()).allSatisfy(count -> assertThat(count).isBetween(880, 1_120));
    }

    @Test
    void optionOrderSeed_changesWithEveryGenerationAttemptOfAnItem() {
        assertThat(List.of(HyperionQuizQuestionPoolGenerationService.optionOrderSeed(3L, 1), HyperionQuizQuestionPoolGenerationService.optionOrderSeed(3L, 2),
                HyperionQuizQuestionPoolGenerationService.optionOrderSeed(3L, 3), HyperionQuizQuestionPoolGenerationService.optionOrderSeed(4L, 1))).doesNotHaveDuplicates();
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

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, null, leaseToken, ZonedDateTime.now().minusMinutes(1), Integer.MAX_VALUE);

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

        service.buildAndRelease(5L, null, 3L, leaseToken, ZonedDateTime.now().minusMinutes(1), Integer.MAX_VALUE);

        assertThat(build.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_AT_DEADLINE);
        assertThat(service.isRunning(5L)).isFalse();
    }

    @Test
    void buildAndRelease_retriesItemsThatFailedForGoodOnceAndGivesThemUpAfterTheirSecondFailedBuild() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubCourseWithoutMaterial();
        stubBuildRecord();
        QuizQuestionPoolItem firstTime = item(1L, QuizQuestionGenerationType.SINGLE_CHOICE);
        firstTime.setState(QuizQuestionPoolItemState.FAILED_GENERATION);
        QuizQuestionPoolItem secondTime = item(2L, QuizQuestionGenerationType.MULTIPLE_CHOICE);
        secondTime.setState(QuizQuestionPoolItemState.FILTERED);
        secondTime.setAccepted(false);
        secondTime.setFailedBuilds(1);
        secondTime.setLectureUnitId(4L);
        secondTime.setSectionFirstPage(1);
        secondTime.setSectionLastPage(5);
        when(itemRepository.findFailedForGood(5L, HyperionQuizQuestionPoolBuildService.FAILURE_CALL_FAILED, HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE))
                .thenReturn(List.of(firstTime, secondTime));
        String leaseToken = service.tryStart(5L);

        service.buildAndRelease(5L, null, 3L, leaseToken, ZonedDateTime.now().minusMinutes(1), Integer.MAX_VALUE);

        verify(itemRepository).reviveFailedForGoodToGenerate(eq(5L), eq(HyperionQuizQuestionPoolBuildService.FAILURE_CALL_FAILED),
                eq(HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE), eq(HyperionQuizQuestionPoolBuildService.MAX_FAILED_BUILDS), any());
        verify(itemRepository).reviveFailedForGoodToJudge(eq(5L), eq(HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE),
                eq(HyperionQuizQuestionPoolBuildService.MAX_FAILED_BUILDS), any());
        assertThat(firstTime.getFailedBuilds()).isEqualTo(1);
        assertThat(firstTime.getState()).as("tried again by the next build").isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
        assertThat(secondTime.getFailedBuilds()).isEqualTo(2);
        assertThat(secondTime.getState()).as("given up, keeping its place").isEqualTo(QuizQuestionPoolItemState.ABANDONED);
        verify(itemRepository).save(firstTime);
        verify(itemRepository).save(secondTime);
    }

    @Test
    void buildAndRelease_opensStudentPracticeOnlyOnceNoItemWaitsForTheRetryOfAFailedCall() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubCourseWithoutMaterial();
        stubBuildRecord();
        when(settingsService.opensStudentPracticeWhenComplete(5L)).thenReturn(true);
        // after the first build, the items of its last batch wait for the next build, which revives them, since the generator did not answer
        when(itemRepository.hasTransientFailures(5L, HyperionQuizQuestionPoolBuildService.FAILURE_CALL_FAILED, HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE))
                .thenReturn(true, false);
        when(itemRepository.hasPracticeEligibleQuestions(5L)).thenReturn(true);

        service.buildAndRelease(5L, null, 3L, service.tryStart(5L), null, Integer.MAX_VALUE);
        verify(settingsService, never()).openStudentPracticeRequestedWhenComplete(5L);

        service.buildAndRelease(5L, null, 3L, service.tryStart(5L), null, Integer.MAX_VALUE);
        verify(settingsService).openStudentPracticeRequestedWhenComplete(5L);
    }

    @Test
    void buildAndRelease_keepsStudentPracticeWaitingAfterACancelledBuild() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubCourseWithoutMaterial();
        stubBuildRecord();
        when(settingsService.opensStudentPracticeWhenComplete(5L)).thenReturn(true);
        when(itemRepository.hasPracticeEligibleQuestions(5L)).thenReturn(true);
        String leaseToken = service.tryStart(5L);
        // the cancelled build dropped its pending items, which the next build creates again
        service.requestCancel(5L);

        service.buildAndRelease(5L, null, 3L, leaseToken, null, Integer.MAX_VALUE);

        verify(settingsService, never()).openStudentPracticeRequestedWhenComplete(5L);
    }

    @Test
    void buildAndRelease_keepsStudentPracticeWaitingWhileThePoolHoldsNoQuestionStudentsCanPractice() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubCourseWithoutMaterial();
        stubBuildRecord();
        when(settingsService.opensStudentPracticeWhenComplete(5L)).thenReturn(true);
        // the filter rejected every question, or the questions in use belong to lecture units students cannot see yet
        when(itemRepository.hasPracticeEligibleQuestions(5L)).thenReturn(false);

        service.buildAndRelease(5L, null, 3L, service.tryStart(5L), null, Integer.MAX_VALUE);

        verify(settingsService, never()).openStudentPracticeRequestedWhenComplete(5L);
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
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.TURN_ENDED.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_AFTER_TURN);
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.CANCELLED.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_BY_CANCEL);
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.LEASE_LOST.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_LEASE_LOST);
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.GENERATION_UNAVAILABLE.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_GENERATION_UNAVAILABLE);
        assertThat(HyperionQuizQuestionPoolBuildService.StopReason.FAILED.failure()).isEqualTo(HyperionQuizQuestionPoolBuildService.BUILD_FAILED);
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
        verify(itemRepository).findPendingUnits(5L);
    }

    @Test
    void release_leavesTheStateOfALaterBuildAlone() {
        HyperionQuizQuestionPoolBuildService service = service();
        String expired = service.tryStart(5L);
        leases.remove(5L);
        String later = service.tryStart(5L);
        buildSettings.put(later, HyperionCourseSettings.defaultSettings());
        service.requestCancel(5L);

        service.release(5L, expired);

        assertThat(buildSettings.get(later)).isEqualTo(HyperionCourseSettings.defaultSettings());
        assertThat(service.settingsOfRunningBuild(5L)).isEqualTo(HyperionCourseSettings.defaultSettings());
        assertThat(cancellations.get(later)).isTrue();
    }

    @Test
    void release_removesOnlyTheSettingsOfItsOwnBuildWhenTheLeaseChangesHandsDuringTheRelease() {
        HyperionQuizQuestionPoolBuildService service = service();
        String expired = service.tryStart(5L);
        buildSettings.put(expired, new HyperionCourseSettings(false, 30, false, 10, 1, 4, 20, 50, 30, false, false, false));
        buildSettings.put("other-node/replacement", HyperionCourseSettings.defaultSettings());

        // the lease of the stalled build still names it when the release checks it, and another build takes the course afterwards
        service.release(5L, expired);
        leases.put(5L, "other-node/replacement");

        assertThat(buildSettings.get(expired)).isNull();
        assertThat(service.settingsOfRunningBuild(5L)).isEqualTo(HyperionCourseSettings.defaultSettings());
    }

    @Test
    void requestCancel_ofAnEarlierBuildDoesNotReplaceTheCancelRequestOfTheNextBuild() {
        HyperionQuizQuestionPoolBuildService service = service();
        String first = service.tryStart(5L);
        String delayedFirstLease = leases.get(5L);
        service.release(5L, first);
        String second = service.tryStart(5L);
        service.requestCancel(5L);

        cancellations.put(delayedFirstLease, Boolean.TRUE);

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
        verify(itemRepository).findPendingUnits(5L);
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
        // The batches of the first two sections used up their attempts, the third has tried once and, like all later items, is still pending.
        int usedUpBatches = HyperionQuizQuestionPoolBuildService.MAX_CONSECUTIVE_FAILED_BATCHES - 1;
        verify(chatModel, times(usedUpBatches * HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS + 1)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.GENERATION_UNAVAILABLE);
        assertThat(items.subList(0, usedUpBatches)).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION));
        assertThat(items.subList(usedUpBatches, items.size())).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING));
    }

    @Test
    void build_countsNoFailedCallTowardsItsGenerationLimitSoAnUnavailableGeneratorIsReported() {
        stubPendingItemsOfOneCell(10, 1);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("Network is unreachable"));
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, service.tryStart(5L), null, 1);

        // The turn would end after its first call if failed calls counted, and the overnight run could not tell that the generator stopped answering.
        verify(chatModel, times(LIMIT_REACHING_CALL)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.GENERATION_UNAVAILABLE);
    }

    @Test
    void build_goesOnWhenOnlyOneBatchIsRejectedEveryTime() {
        // The generator rejects the prompt of the first batch every time, for example because of its content. That uses up the attempts of the batch, not the build.
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(2, 1);
        stubFilterAcceptingEveryGeneratedItem(items);
        AtomicInteger calls = new AtomicInteger();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() <= HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS) {
                throw new IllegalStateException("400: the prompt is rejected");
            }
            return answerWith(question("Q2", HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(items.get(1), HyperionCourseSettings.defaultSettings())));
        });
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        verify(chatModel, times(HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS + 1)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);
        assertThat(items.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
        assertThat(items.get(1).getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
    }

    @Test
    void build_leavesASectionGivenUpInOneLanguageToTheQuestionsOfTheOther() {
        // after a change of the course's language, pending items of both languages share the unit's only section, which calls of ten questions give it
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(2, 10);
        QuizQuestionPoolItem german = items.get(1);
        german.setLanguage(QuizQuestionGenerationLanguage.DE);
        QuizQuestionPoolPendingUnitDTO germanUnit = new QuizQuestionPoolPendingUnitDTO(4L, QuizQuestionGenerationLanguage.DE, QuizQuestionGenerationType.MULTIPLE_CHOICE, 1L, null,
                0);
        when(itemRepository.findPendingUnits(5L)).thenAnswer(invocation -> Stream.of(unitFour(), germanUnit)
                .filter(unit -> items.stream().anyMatch(item -> item.getLanguage() == unit.language() && item.getState() == QuizQuestionPoolItemState.PENDING)).toList());
        for (QuizQuestionGenerationLanguage language : QuizQuestionGenerationLanguage.values()) {
            when(itemRepository.findAllOfUnitWithState(5L, 4L, language, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionPoolItemState.PENDING))
                    .thenAnswer(invocation -> items.stream().filter(item -> item.getLanguage() == language && item.getState() == QuizQuestionPoolItemState.PENDING).toList());
        }
        // the English batch is rejected every time, the German one is answered
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            if (invocation.<Prompt>getArgument(0).getUserMessage().getText().contains("Language: en")) {
                throw new IllegalStateException("400: the prompt is rejected");
            }
            return answerWith(question("Q2", HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(german, HyperionCourseSettings.defaultSettings())));
        });
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(items.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
        // the German question is generated in the same build rather than left for the next one
        assertThat(german.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
    }

    @Test
    void build_reportsNoUnavailableGeneratorWhenItAnsweredBeforeTheCallAskedOnceMoreFailed() {
        // the generator answers cut off, and the call asked once more fails, each time
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(1, 1);
        AtomicInteger calls = new AtomicInteger();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() % 2 == 1) {
                return new ChatResponse(
                        List.of(new Generation(new AssistantMessage("{ \"questions\": [ { \"title\": \"Alp"), ChatGenerationMetadata.builder().finishReason("LENGTH").build())));
            }
            throw new IllegalStateException("timeout");
        });
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, service.tryStart(5L));

        assertThat(items.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);
    }

    @Test
    void build_endsAsUnavailableWhenEveryGenerationCallOfTheBuildFailed() {
        // Fewer batches than the limit of failed batches in a row are left, and every call of the build fails: the generator is down, not the material hard to ask about.
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(1, 1);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("503: the model is not deployed"));
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        verify(chatModel, times(HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.GENERATION_UNAVAILABLE);
        // the batch is given up as before; the failure of a call is transient, so the next build revives the item
        assertThat(items.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
        assertThat(items.getFirst().getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_CALL_FAILED);
    }

    @Test
    void build_countsTheRetriesOfOneBatchOnceWhenItsExhaustedItemsLeaveTheBatch() {
        // After a batch the generator answered, three items of one cell are claimed together, with two attempts, one attempt and no attempt used up. Every failed call adds an
        // attempt to each of them, so they leave the batch one by one and each retry starts with another item, although it is still the same batch.
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(6, 3);
        stubFilterAcceptingEveryGeneratedItem(items);
        items.get(3).setGenerationAttempts(2);
        items.get(4).setGenerationAttempts(1);
        AtomicInteger calls = new AtomicInteger();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() > 1) {
                throw new IllegalStateException("400: the prompt is rejected");
            }
            return answerWith(items.subList(0, 3).stream()
                    .map(item -> question("Q" + item.getId(), HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(item, HyperionCourseSettings.defaultSettings())))
                    .toArray(String[]::new));
        });
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        verify(chatModel, times(4)).call(any(Prompt.class));
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);
        assertThat(items.subList(0, 3)).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED));
        assertThat(items.subList(3, 6)).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION));
    }

    /** The first call of the third batch of a generator that does not answer, the one that reaches the limit of failed batches. */
    private static final int LIMIT_REACHING_CALL = (HyperionQuizQuestionPoolBuildService.MAX_CONSECUTIVE_FAILED_BATCHES - 1) * HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS
            + 1;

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
                leases.put(5L, "other-node/replacement");
            }
            throw new IllegalStateException("Network is unreachable");
        });

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        // The pending items of the course now belong to the other build, so this build must not drop them.
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.LEASE_LOST);
        verify(itemRepository, never()).deleteAllByCourseIdAndState(anyLong(), any());
    }

    @Test
    void buildAndRelease_startsNoRepairAndWritesNothingOnceTheLeaseIsLostDuringAGenerationCall() {
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(1, 1);
        stubBuildRecord();
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            // The call outlasts the lease and another build takes over the course; the answer is cut off, which a build that still held its lease would repair.
            leases.put(5L, "other-node/replacement");
            return response("{ \"questions\": [ { \"title\": \"Alpha\"");
        });

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.buildAndRelease(5L, 7L, 3L, leaseToken, null, Integer.MAX_VALUE);

        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.LEASE_LOST);
        verify(chatModel, times(1)).call(any(Prompt.class));
        // the item keeps the claim of this build, without a spent attempt, until the build that holds the course releases stale claims
        assertThat(items.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.GENERATING);
        assertThat(items.getFirst().getGenerationAttempts()).isZero();
        verify(itemRepository, never()).save(any(QuizQuestionPoolItem.class));
        verify(itemRepository, never()).findFailedForGood(anyLong(), anyString(), anyString());
        assertThat(leases.get(5L)).isEqualTo("other-node/replacement");
    }

    @Test
    void build_storesNoVerdictOnceTheLeaseIsLostDuringAFilterCall() {
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(1, 1);
        stubGeneratorWritingAValidQuestionForEveryClaimedItem(items);
        stubFilterAcceptingEveryGeneratedItem(items);
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String leaseToken = service.tryStart(5L);
        when(filterService.judge(any(), any(), any(), any(), anyList(), any())).thenAnswer(invocation -> {
            // another build takes over the course while the judge answers, which the renewal after the call finds
            leases.put(5L, "other-node/replacement");
            assertThat(invocation.<BooleanSupplier>getArgument(5).getAsBoolean()).isFalse();
            return Collections.nCopies(invocation.<List<Candidate>>getArgument(4).size(), new Verdict(Outcome.ACCEPT, Set.of(), "", null));
        });

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);

        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.LEASE_LOST);
        assertThat(outcome.judged()).isZero();
        assertThat(items.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.FILTERING);
        assertThat(items.getFirst().getAccepted()).isNull();
    }

    @Test
    void build_generatesAQuestionAgainThatTestsNoLineOfTheSectionItsCallAskedAbout() {
        // three paragraphs of 25 lines at calls of one question: the first call asks about the first paragraph, lines l1 to l25
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(1, 1);
        stubFilterAcceptingEveryGeneratedItem(items);
        int correct = HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(items.getFirst(), HyperionCourseSettings.defaultSettings());
        AtomicInteger calls = new AtomicInteger();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            String lines = switch (calls.incrementAndGet()) {
                case 1 -> "[\"l999\"]";
                case 2 -> "[\"l30\"]";
                default -> "[\"l3\", \"l30\"]";
            };
            return answerWith(question("Q1", correct).replace("\"explanation\":", "\"lines\": " + lines + ", \"explanation\":"));
        });
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();

        service.build(5L, 7L, service.tryStart(5L));

        // the first question names a line the material does not have, the second only a line of the second paragraph, so both would count for
        // another section; the third keeps only its line of the first
        verify(chatModel, times(3)).call(any(Prompt.class));
        QuizQuestionPoolItem item = items.getFirst();
        assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
        assertThat(item.getGenerationAttempts()).isEqualTo(3);
        assertThat(item.getTestedLines()).containsExactly("l3");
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
        when(materialService.findLinkedUnitIds(Set.of(9L))).thenReturn(Map.of(9L, Set.of(4L)));
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Base cases");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        // three paragraphs of 25 lines: three sections of one question each at calls of one question, one section at larger calls
        String paragraph = IntStream.rangeClosed(1, 25).mapToObj(line -> "Rule " + line + " says that every recursion ends at a base case.").collect(Collectors.joining("\n"));
        when(materialService.numberedMaterial(unit)).thenReturn(material(HyperionQuizQuestionPoolMaterial.numberText(String.join("\n\n", paragraph, paragraph, paragraph))));
        when(materialService.maxMaterialCharacters()).thenReturn(60_000);
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        List<QuizQuestionPoolItem> items = new ArrayList<>();
        for (int id = 1; id <= count; id++) {
            items.add(pendingItem(id, course));
        }
        // The unit and its pending items, as the repository returns them: the batch that failed before is claimed again first.
        when(itemRepository.findPendingUnits(5L))
                .thenAnswer(invocation -> items.stream().anyMatch(item -> item.getState() == QuizQuestionPoolItemState.PENDING) ? List.of(unitFour()) : List.of());
        when(itemRepository.findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1)))
                .thenAnswer(invocation -> items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.PENDING).limit(1).toList());
        generationBatchSize = batchSize;
        when(itemRepository.findAllOfUnitWithState(5L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionPoolItemState.PENDING))
                .thenAnswer(invocation -> items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.PENDING).toList());
        when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenReturn(1);
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        return items;
    }

    @Test
    void buildAndRelease_judgesTheQuestionsOfItsTurnBeforeTheTurnEndsAndRecordsThatItEnded() {
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(3, 3);
        stubGeneratorWritingAValidQuestionForEveryClaimedItem(items);
        stubFilterAcceptingEveryGeneratedItem(items);
        QuizQuestionPoolBuild build = stubBuildRecord();
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.buildAndRelease(5L, 7L, 3L, service.tryStart(5L), null, 2);

        // One call for the two questions the turn allows, then one filter call for both of them before the turn ends; the third item waits for the next turn.
        verify(chatModel, times(1)).call(any(Prompt.class));
        ArgumentCaptor<List<Candidate>> candidates = ArgumentCaptor.captor();
        verify(filterService, times(1)).judge(any(), eq(7L), any(), any(), candidates.capture(), any());
        assertThat(candidates.getValue()).hasSize(2);
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.TURN_ENDED);
        assertThat(build.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.STOPPED_AFTER_TURN);
        assertThat(service.isRunning(5L)).isFalse();
        assertThat(outcome.generated()).isEqualTo(2);
        assertThat(outcome.accepted()).isEqualTo(2);
        assertThat(items.subList(0, 2)).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED));
        assertThat(items.get(2).getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        verify(itemRepository, never()).deleteAllByCourseIdAndState(anyLong(), any());
    }

    @Test
    void build_completesWhenTheGenerationLimitIsReachedWithNoItemLeft() {
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(2, 3);
        stubGeneratorWritingAValidQuestionForEveryClaimedItem(items);
        stubFilterAcceptingEveryGeneratedItem(items);
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, service.tryStart(5L), null, 2);

        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);
        assertThat(items).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED));
    }

    @Test
    void build_asksTheLastCallOfATurnOnlyForTheQuestionsTheLimitLeaves() {
        List<QuizQuestionPoolItem> items = stubPendingItemsOfOneCell(5, 3);
        List<Prompt> prompts = answerEveryCallWith();
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, service.tryStart(5L), null, 4);

        // A batch of three, then a batch of the one item the limit of four leaves, although all five items of the range are pending again.
        assertThat(prompts).hasSize(2);
        assertThat(prompts.get(0).getUserMessage().getText()).contains("Number of Questions: 3");
        assertThat(prompts.get(1).getUserMessage().getText()).contains("Number of Questions: 1");
        verify(itemRepository, times(4)).claim(anyLong(), eq(QuizQuestionPoolItemState.PENDING), eq(QuizQuestionPoolItemState.GENERATING), any(), anyLong());
        assertThat(items.stream().mapToInt(QuizQuestionPoolItem::getGenerationAttempts).sum()).isEqualTo(4);
        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.TURN_ENDED);
    }

    /** Answers every generation call with a valid question, with the number of correct options it asks for, for each item the call claimed. */
    private void stubGeneratorWritingAValidQuestionForEveryClaimedItem(List<QuizQuestionPoolItem> items) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> answerWith(items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.GENERATING)
                .map(item -> question("Q" + item.getId(), HyperionQuizQuestionPoolGenerationService.correctOptionCountFor(item, HyperionCourseSettings.defaultSettings())))
                .toArray(String[]::new)));
    }

    /** Serves the generated items of unit 4 as the repository does, oldest first as long as they are generated, and has the filter accept every question. */
    private void stubFilterAcceptingEveryGeneratedItem(List<QuizQuestionPoolItem> items) {
        when(itemRepository.findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.GENERATED, PageRequest.of(0, 1)))
                .thenAnswer(invocation -> items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.GENERATED).limit(1).toList());
        when(itemRepository.findAllOfUnitWithState(5L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionPoolItemState.GENERATED))
                .thenAnswer(invocation -> items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.GENERATED).toList());
        when(filterService.getJudgeModel()).thenReturn("judge-x");
        when(filterService.judge(any(), any(), any(), any(), anyList(), any()))
                .thenAnswer(invocation -> Collections.nCopies(invocation.<List<Candidate>>getArgument(4).size(), new Verdict(Outcome.ACCEPT, Set.of(), "", null)));
    }

    @Test
    void build_stopsPreparingTheMaterialOnceAModelCallFindsTheBuildCancelled() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        AttachmentVideoUnit slideUnit = slideUnitFour();
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 120, false, 120, 1, 4, 20, 50, 30, true, false, true));
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Every layer only calls the layer below it."));
        when(materialService.numberedMaterial(slideUnit)).thenReturn(material(slides));
        String leaseToken = service.tryStart(5L);
        // The instructor cancels while the judge screens the unit, so the screening's model call learns that the build may not go on.
        AtomicReference<Boolean> mayGoOn = new AtomicReference<>();
        when(screeningService.screeningOf(eq(course), eq(7L), eq(slideUnit), eq(material(slides)), any())).thenAnswer(invocation -> {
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
        // the item was never claimed, and the cancellation dropped it with the other pending items
        assertThat(pendingItemOfUnitFour.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(pendingItemOfUnitFour.getGenerationAttempts()).isZero();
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
        when(materialService.findLinkedUnitIds(Set.of(9L))).thenReturn(Map.of(9L, Set.of(4L)));
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Base cases");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        when(materialService.numberedMaterial(unit)).thenReturn(material(HyperionQuizQuestionPoolMaterial.numberText("Every recursion ends at a base case.")));
        when(materialService.maxMaterialCharacters()).thenReturn(60_000);
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        QuizQuestionPoolItem first = pendingItem(1L, course);
        QuizQuestionPoolItem second = pendingItem(2L, course);
        when(itemRepository.findPendingUnits(5L)).thenReturn(List.of(unitFour()), List.of());
        when(itemRepository.findAllOfUnitWithState(5L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionPoolItemState.PENDING))
                .thenReturn(List.of(first, second));
        when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenReturn(1);
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        AtomicReference<Prompt> prompt = new AtomicReference<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompt.set(invocation.getArgument(0));
            return new ChatResponse(List.of(new Generation(new AssistantMessage("{ \"questions\": [" + question("Alpha", 1) + "," + question("Beta", 3) + "] }"))));
        });
        String leaseToken = service.tryStart(5L);

        service.build(5L, 7L, leaseToken);

        verify(llmTokenUsageService).trackModelCallTokenUsage(any(ChatResponse.class), eq(LLMServiceType.HYPERION), eq("HYPERION_QUIZ_POOL_GENERATION"), any());
        assertThat(prompt.get().getUserMessage().getText())
                .contains("- question 1: exactly 2 of its 4 options correct, 2 wrong\n- question 2: exactly 3 of its 4 options correct, 1 wrong")
                .contains("Write all questions on the page range, paragraph 1 (lines [l1] to [l1]).")
                .contains("with the same line IDs:\n-----BEGIN UNTRUSTED INPUT-----\n[l1] Every recursion ends at a base case.\n-----END UNTRUSTED INPUT-----")
                .contains("one value per question in this order: 50, 50.");
        assertThat(prompt.get().getSystemMessage().getText()).startsWith("You are an expert instructor assistant for quiz authoring in Artemis.");
        assertThat(first.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(first.getFailure()).isEqualTo("NO_VALID_QUESTION:CORRECT_COUNT");
        assertThat(first.getQuestion()).isNull();
        assertThat(second.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
        assertThat(second.getQuestion().title()).isEqualTo("Beta");
        List<GeneratedQuizAnswerOptionDTO> written = List.of(new GeneratedQuizAnswerOptionDTO("First claim", true, null, null),
                new GeneratedQuizAnswerOptionDTO("Second claim", true, null, null), new GeneratedQuizAnswerOptionDTO("Third claim", true, null, null),
                new GeneratedQuizAnswerOptionDTO("Fourth claim", false, null, null));
        GeneratedQuizQuestionDTO asWritten = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "Beta", "Which claims about base cases hold?", written, null,
                "The marked claims follow from the material.");
        assertThat(second.getQuestion().options()).containsExactlyElementsOf(
                HyperionQuizQuestionPoolGenerationService.withShuffledOptions(asWritten, HyperionQuizQuestionPoolGenerationService.optionOrderSeed(2L, 1)).options());
    }

    @Test
    void build_cutsTheUnitIntoTheRangesOfTheTargetThePlanGaveItsStoredSlides() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<Prompt> prompts = stubItemOfUnitFourWithTwoParagraphsOfThirtyLines();
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false, 16)));

        service.build(5L, 7L, service.tryStart(5L));

        // 16 slides plan 16 questions, two calls of eight and so two sections; the first section holds no question yet
        assertThat(prompts).singleElement().satisfies(prompt -> assertThat(prompt.getUserMessage().getText())
                .contains("Write all questions on the page range, paragraph 1 (lines [l1] to [l30]).").contains("[l60] Rule 30"));
    }

    @Test
    void build_countsTheSlidesOfTheMaterialReadWhenTheRecordCountedOtherMaterial() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<Prompt> prompts = stubItemOfUnitFourWithTwoParagraphsOfThirtyLines();
        // the plan counted 16 slides of an earlier version of the unit, which an instructor edited after the build planned it
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-0", false, 16)));

        service.build(5L, 7L, service.tryStart(5L));

        // the two paragraphs read plan one call of eight questions, so the unit is one section
        assertThat(prompts).singleElement()
                .satisfies(prompt -> assertThat(prompt.getUserMessage().getText()).contains("Write all questions on the page range, paragraphs 1 to 2 (lines [l1] to [l60])."));
    }

    @Test
    void build_countsTheSlidesOfTheMaterialWhenTheRecordHoldsNone() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<Prompt> prompts = stubItemOfUnitFourWithTwoParagraphsOfThirtyLines();

        service.build(5L, 7L, service.tryStart(5L));

        // two paragraphs plan one call of eight questions, so the unit is one section
        assertThat(prompts).singleElement()
                .satisfies(prompt -> assertThat(prompt.getUserMessage().getText()).contains("Write all questions on the page range, paragraphs 1 to 2 (lines [l1] to [l60])."));
    }

    /** The pending item of unit 4, whose material is two paragraphs of thirty testable lines each; returns the prompts of the generation calls. */
    private List<Prompt> stubItemOfUnitFourWithTwoParagraphsOfThirtyLines() {
        stubOneMultipleChoiceItemOfUnitFour();
        String paragraph = IntStream.rangeClosed(1, 30).mapToObj(line -> "Rule " + line + " says that every recursion ends at a base case.").collect(Collectors.joining("\n"));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(HyperionQuizQuestionPoolMaterial.numberText(paragraph + "\n\n" + paragraph)));
        return answerEveryCallWith(question("Alpha", 2));
    }

    /** An answer without text is asked once more within the same attempt. */
    @ParameterizedTest(name = "the repeated call answers with a question: {0}")
    @ValueSource(booleans = { true, false })
    void build_asksOnceMoreWhenTheGeneratorAnswersWithoutText(boolean repeatedCallAnswers) {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        when(chatModel.call(any(Prompt.class))).thenReturn(response("")).thenReturn(repeatedCallAnswers ? answerWith(question("Alpha", 2)) : response(" "));

        service.build(5L, 7L, service.tryStart(5L));

        verify(chatModel, times(2)).call(any(Prompt.class));
        assertThat(pendingItemOfUnitFour.getGenerationAttempts()).isEqualTo(1);
        assertThat(pendingItemOfUnitFour.getState()).isEqualTo(repeatedCallAnswers ? QuizQuestionPoolItemState.GENERATED : QuizQuestionPoolItemState.PENDING);
        assertThat(pendingItemOfUnitFour.getFailure()).isEqualTo(repeatedCallAnswers ? null : "NO_VALID_QUESTION:UNPARSEABLE");
    }

    @Test
    void rangeCount_givesEveryTenQuestionsARangeOfAtLeastTwentyFiveTestableLines() {
        assertThat(HyperionQuizQuestionPoolSections.rangeCount(25, 300, 10)).isEqualTo(3);
        assertThat(HyperionQuizQuestionPoolSections.rangeCount(25, 60, 10)).isEqualTo(2);
        assertThat(HyperionQuizQuestionPoolSections.rangeCount(25, 20, 10)).isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolSections.rangeCount(5, 1_000, 10)).isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolSections.rangeCount(0, 0, 10)).isEqualTo(1);
    }

    @Test
    void inCourseOrder_ordersTheUnitsByTheStartOfTheirLectureAndTheirPlaceInItAndTheTypesOfAUnitByType() {
        ZonedDateTime monday = ZonedDateTime.parse("2026-11-02T10:00:00+01:00");
        QuizQuestionPoolPendingUnitDTO undated = pendingUnit(3L, QuizQuestionGenerationType.SINGLE_CHOICE, 1L, null, 0);
        QuizQuestionPoolPendingUnitDTO nextWeek = pendingUnit(4L, QuizQuestionGenerationType.SINGLE_CHOICE, 2L, monday.plusWeeks(1), 0);
        QuizQuestionPoolPendingUnitDTO secondOfLecture = pendingUnit(5L, QuizQuestionGenerationType.SINGLE_CHOICE, 9L, monday, 1);
        QuizQuestionPoolPendingUnitDTO firstOfLectureMultipleChoice = pendingUnit(8L, QuizQuestionGenerationType.MULTIPLE_CHOICE, 9L, monday, 0);
        QuizQuestionPoolPendingUnitDTO firstOfLecture = pendingUnit(8L, QuizQuestionGenerationType.SINGLE_CHOICE, 9L, monday, 0);
        // a lecture that starts at the same instant, written in another time zone, comes after the lecture with the lower id
        QuizQuestionPoolPendingUnitDTO sameStartLaterLecture = pendingUnit(6L, QuizQuestionGenerationType.SINGLE_CHOICE, 10L, monday.withZoneSameInstant(ZoneId.of("UTC")), 0);

        assertThat(HyperionQuizQuestionPoolSections.inCourseOrder(List.of(undated, nextWeek, sameStartLaterLecture, secondOfLecture, firstOfLectureMultipleChoice, firstOfLecture)))
                .containsExactly(firstOfLecture, firstOfLectureMultipleChoice, secondOfLecture, sameStartLaterLecture, nextWeek, undated);
    }

    @Test
    void sectionOf_countsAQuestionForTheSectionWithMostOfItsLinesThenForTheMiddleOfItsStoredSectionThenForTheFirst() {
        // four sections of slides that start at pages 1, 5, 9 and 13
        List<Integer> firstPages = List.of(1, 5, 9, 13);
        Map<String, Integer> pageOf = Map.of("p2.1", 2, "p6.1", 6, "p6.2", 6, "p10.1", 10, "p14.i1", 14, "p16.t1", 16);

        assertThat(HyperionQuizQuestionPoolSections.sectionOf(List.of("p2.1", "p6.1", "p6.2"), 1, 4, firstPages, pageOf)).as("most of its lines, whatever it was generated on")
                .isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolSections.sectionOf(List.of("p10.1", "p2.1"), null, null, firstPages, pageOf)).as("the earlier section on a tie").isZero();
        assertThat(HyperionQuizQuestionPoolSections.sectionOf(List.of("p14.i1", "p16.t1"), null, null, firstPages, pageOf)).as("figure and speech lines count for their page")
                .isEqualTo(3);
        assertThat(HyperionQuizQuestionPoolSections.sectionOf(List.of("p99.1"), 5, 10, firstPages, pageOf)).as("no line of the material: the middle of its section, page 7")
                .isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolSections.sectionOf(List.of(), 9, 16, firstPages, pageOf)).isEqualTo(2);
        assertThat(HyperionQuizQuestionPoolSections.sectionOf(null, null, null, firstPages, pageOf)).as("neither: the first section").isZero();
    }

    @Test
    void nextSection_takesTheFirstSectionShortOfItsShareOrTheSectionWithTheFewestQuestionsForItsShare() {
        assertThat(IntStream.range(0, 3).map(section -> HyperionQuizQuestionPoolSections.shareOf(section, 3, 50)).toArray()).containsExactly(16, 17, 17);
        assertThat(IntStream.range(0, 4).map(section -> HyperionQuizQuestionPoolSections.shareOf(section, 4, 40)).toArray()).containsExactly(10, 10, 10, 10);

        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 10, 10, 3, 0 }, 40, Set.of())).isEqualTo(2);
        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 10, 9, 10, 10 }, 40, Set.of())).as("a rejected question is generated again where it is missing")
                .isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 14, 10, 12, 10 }, 40, Set.of())).as("every section holds its share while items are pending")
                .isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 3 }, 0, Set.of())).isZero();
        // the sections the build gave up on are left out, and when only they fall short, the pending items wait for the next build
        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 2, 10, 3, 0 }, 40, Set.of(0))).isEqualTo(2);
        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 2, 10, 10, 10 }, 40, Set.of(0))).isEqualTo(-1);
        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 14, 10, 12, 10 }, 40, Set.of(1))).isEqualTo(3);
        assertThat(HyperionQuizQuestionPoolSections.nextSection(new int[] { 10 }, 10, Set.of(0))).isEqualTo(-1);
    }

    @Test
    void byMissingDifficulty_splitsACallOverTheDifficultiesByTheirPendingItemsAndMixesThem() {
        List<QuizQuestionPoolItem> pending = new ArrayList<>();
        long id = 1;
        for (QuizQuestionDifficulty difficulty : List.of(QuizQuestionDifficulty.HARD, QuizQuestionDifficulty.MEDIUM, QuizQuestionDifficulty.EASY)) {
            int count = switch (difficulty) {
                case EASY -> 8;
                case MEDIUM -> 20;
                case HARD -> 12;
            };
            for (int index = count - 1; index >= 0; index--) {
                QuizQuestionPoolItem item = indexedItem(id++, index, QuizQuestionGenerationType.SINGLE_CHOICE);
                item.setDifficulty(difficulty);
                pending.add(item);
            }
        }

        List<QuizQuestionPoolItem> picked = HyperionQuizQuestionPoolSections.byMissingDifficulty(pending, 10);

        // 8, 20 and 12 pending items give a call of ten questions 2 easy, 5 medium and 3 hard ones, listed round-robin, the lowest indices first
        assertThat(picked).extracting(QuizQuestionPoolItem::getDifficulty).containsExactly(QuizQuestionDifficulty.EASY, QuizQuestionDifficulty.MEDIUM, QuizQuestionDifficulty.HARD,
                QuizQuestionDifficulty.EASY, QuizQuestionDifficulty.MEDIUM, QuizQuestionDifficulty.HARD, QuizQuestionDifficulty.MEDIUM, QuizQuestionDifficulty.HARD,
                QuizQuestionDifficulty.MEDIUM, QuizQuestionDifficulty.MEDIUM);
        assertThat(picked).filteredOn(item -> item.getDifficulty() == QuizQuestionDifficulty.MEDIUM).extracting(QuizQuestionPoolItem::getItemIndex).containsExactly(0, 1, 2, 3, 4);
        assertThat(HyperionQuizQuestionPoolSections.byMissingDifficulty(pending, 10)).as("the same pending items give the same call").containsExactlyElementsOf(picked);
        assertThat(HyperionQuizQuestionPoolSections.byMissingDifficulty(pending.subList(0, 13), 1)).as("one question of the difficulty most items are missing for")
                .extracting(QuizQuestionPoolItem::getDifficulty).containsExactly(QuizQuestionDifficulty.HARD);
        assertThat(HyperionQuizQuestionPoolSections.byMissingDifficulty(pending, 100)).hasSize(40);
    }

    @Test
    void build_fillsTheSectionsOfAUnitFromTheFirstPageToTheLastAtTheMissingDifficulties() {
        SimulatedPool pool = simulatedPoolOfOneUnit(2);

        assertThat(pool.build().stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);

        // 200 paragraphs at 2 questions per 10 paragraphs plan 40 questions, four sections of 50 paragraphs and ten questions each
        assertThat(pool.calls()).containsExactly(new Call(1, 100, 10), new Call(101, 200, 10), new Call(201, 300, 10), new Call(301, 400, 10));
        assertThat(pool.prompts.getFirst()).contains("paragraphs 1 to 50 (lines [l1] to [l100])").contains("in this order: 20, 50, 80, 20, 50, 80, 50, 80, 50, 50.");
        assertThat(pool.questionsPerSection(4)).containsExactly(10, 10, 10, 10);
        assertThat(pool.items).allSatisfy(item -> {
            assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
            assertThat(item.getSectionLastPage() - item.getSectionFirstPage()).as("the section it was generated on is stored").isEqualTo(49);
        });
        assertThat(pool.items).extracting(QuizQuestionPoolItem::getSectionFirstPage).containsOnly(1, 51, 101, 151);
    }

    @Test
    void build_resumesABuildCancelledAfterHalfOfTheSectionsWithTheFirstEmptySection() {
        SimulatedPool pool = simulatedPoolOfOneUnit(2);
        pool.beforeCall = call -> {
            if (call == 2) {
                assertThat(pool.service.requestCancel(5L)).isTrue();
            }
        };

        assertThat(pool.build().stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.CANCELLED);
        assertThat(pool.items).hasSize(20).noneMatch(item -> item.getState() == QuizQuestionPoolItemState.PENDING);
        pool.beforeCall = null;
        assertThat(pool.build().stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);

        assertThat(pool.calls()).containsExactly(new Call(1, 100, 10), new Call(101, 200, 10), new Call(201, 300, 10), new Call(301, 400, 10));
        assertThat(pool.questionsPerSection(4)).containsExactly(10, 10, 10, 10);
        assertThat(pool.items).hasSize(40).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED));
    }

    @Test
    void build_fillsTheNewSectionsEvenlyWhenTheQuestionsPerTenSlidesAreRaisedAfterAFullRun() {
        SimulatedPool pool = simulatedPoolOfOneUnit(1);
        pool.build();
        assertThat(pool.calls()).containsExactly(new Call(1, 200, 10), new Call(201, 400, 10));

        pool.setQuestionsPerTenSlides(2);
        // the sections double, and the questions of every old section spread over its two halves: each new section holds half its share
        assertThat(pool.questionsPerSection(4)).containsExactly(5, 5, 5, 5);
        assertThat(pool.build().stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);

        assertThat(pool.calls().subList(2, pool.calls().size())).containsExactly(new Call(1, 100, 5), new Call(101, 200, 5), new Call(201, 300, 5), new Call(301, 400, 5));
        assertThat(pool.questionsPerSection(4)).containsExactly(10, 10, 10, 10);
    }

    @Test
    void build_givesEverySectionItsShareWhenABuildCancelledAtHalfIsFollowedByMoreQuestionsPerTenSlides() {
        SimulatedPool pool = simulatedPoolOfOneUnit(1);
        pool.beforeCall = call -> assertThat(pool.service.requestCancel(5L)).isTrue();
        pool.build();
        assertThat(pool.calls()).containsExactly(new Call(1, 200, 10));

        pool.beforeCall = null;
        pool.setQuestionsPerTenSlides(2);
        assertThat(pool.build().stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);

        // the ten questions of the first half count five for each of its two new sections, which receive five more each; the empty half gets
        // its full share
        assertThat(pool.calls().subList(1, pool.calls().size())).containsExactly(new Call(1, 100, 5), new Call(101, 200, 5), new Call(201, 300, 10), new Call(301, 400, 10));
        assertThat(pool.questionsPerSection(4)).containsExactly(10, 10, 10, 10);
        assertThat(pool.items).hasSize(40).allSatisfy(item -> assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED));
    }

    @Test
    void build_leavesASectionWhoseCallsTheGeneratorKeepsRejectingToTheNextBuildAndFillsTheOthers() {
        SimulatedPool pool = simulatedPoolOfOneUnit(2);
        pool.rejected = "(lines [l101] to [l200])";

        assertThat(pool.build().stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.COMPLETED);

        // the batch of the second section uses up its attempts, the build goes on with the others, and nothing else is spent on the second section
        assertThat(pool.calls()).containsExactly(new Call(1, 100, 10), new Call(101, 200, 10), new Call(101, 200, 10), new Call(101, 200, 10), new Call(201, 300, 10),
                new Call(301, 400, 10));
        assertThat(pool.questionsPerSection(4)).containsExactly(10, 0, 10, 10);
        assertThat(pool.items).filteredOn(item -> item.getState() == QuizQuestionPoolItemState.FAILED_GENERATION).hasSize(10)
                .allSatisfy(item -> assertThat(item.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_CALL_FAILED));

        pool.rejected = null;
        pool.build();

        // the next build revives the items and fills the second section
        assertThat(pool.calls().subList(6, pool.calls().size())).containsExactly(new Call(101, 200, 10));
        assertThat(pool.questionsPerSection(4)).containsExactly(10, 10, 10, 10);
    }

    @Test
    void build_generatesTheLectureUnitsInTheOrderOfTheCourse() {
        ZonedDateTime monday = ZonedDateTime.parse("2026-11-02T10:00:00+01:00");
        SimulatedPool pool = new SimulatedPool();
        pool.addUnit(4L, "Unit of the later lecture", 10, 1L, monday.plusWeeks(1), 0);
        pool.addUnit(6L, "Second unit of the earlier lecture", 10, 2L, monday, 1);
        pool.addUnit(7L, "First unit of the earlier lecture", 10, 2L, monday, 0);
        pool.setQuestionsPerTenSlides(10);

        pool.build();

        assertThat(pool.prompts).extracting(prompt -> {
            Matcher unit = PROMPT_UNIT.matcher(prompt);
            assertThat(unit.find()).isTrue();
            return unit.group(1);
        }).containsExactly("First unit of the earlier lecture", "Second unit of the earlier lecture", "Unit of the later lecture");
    }

    /** A simulated pool of one text unit of {@link #SIMULATED_PARAGRAPHS} paragraphs, planned at the given single-choice questions per 10 slides. */
    private SimulatedPool simulatedPoolOfOneUnit(int questionsPerTenSlides) {
        SimulatedPool pool = new SimulatedPool();
        pool.addUnit(4L, "Loops", SIMULATED_PARAGRAPHS, 1L, null, 0);
        pool.setQuestionsPerTenSlides(questionsPerTenSlides);
        return pool;
    }

    /** The paragraphs of the text unit the simulated builds work on; at 1 question per 10 paragraphs a build plans two sections, at 2 four. */
    private static final int SIMULATED_PARAGRAPHS = 200;

    /** The lines of the section a generation prompt asks for, of a text such as {@code (lines [l101] to [l200])}. */
    private static final Pattern SECTION_LINES = Pattern.compile("\\(lines \\[l(\\d+)\\] to \\[l(\\d+)\\]\\)");

    private static final Pattern NUMBER_OF_QUESTIONS = Pattern.compile("Number of Questions: (\\d+)");

    /** The lecture unit of a generation prompt, as its material block names it. */
    private static final Pattern PROMPT_UNIT = Pattern.compile("Unit: (.+)\\n");

    /** The states in which an item holds a question, as {@link QuizQuestionPoolItemRepository#findQuestionSections} reads them. */
    private static final Set<QuizQuestionPoolItemState> HOLDING_A_QUESTION = Set.of(QuizQuestionPoolItemState.GENERATED, QuizQuestionPoolItemState.FILTERING,
            QuizQuestionPoolItemState.FILTERED, QuizQuestionPoolItemState.FAILED_FILTER);

    /**
     * One generation call of a simulated build: the section it asks about, as its first and last line of the text, and how many questions it asks for.
     *
     * @param firstLine the number of the first line of the section
     * @param lastLine  the number of the last line of the section
     * @param questions the questions the call asks for
     */
    private record Call(int firstLine, int lastLine, int questions) {
    }

    private static QuizQuestionPoolPendingUnitDTO pendingUnit(long lectureUnitId, QuizQuestionGenerationType questionType, long lectureId, ZonedDateTime lectureStartDate,
            int lectureUnitOrder) {
        return new QuizQuestionPoolPendingUnitDTO(lectureUnitId, QuizQuestionGenerationLanguage.EN, questionType, lectureId, lectureStartDate, lectureUnitOrder);
    }

    /**
     * An in-memory pool of course 5 that the stubbed repositories serve as the database would, for builds of several calls: reads see the current
     * state of the items, claims and the build's saves change them, the plan's new items join the pool and a cancellation drops the pending ones.
     * Every lecture unit is a text unit of competency 9 with two lines per paragraph, whose record holds its paragraphs as its slides. The
     * generator answers every call with the single-choice questions it asks for, spread evenly over the call's section, each testing one line,
     * and the filter accepts every question.
     */
    private final class SimulatedPool {

        private final List<QuizQuestionPoolItem> items = new ArrayList<>();

        /** The user prompt of every generation call, over all builds, in order. */
        private final List<String> prompts = new ArrayList<>();

        private final List<TextUnit> units = new ArrayList<>();

        private final Map<Long, QuizQuestionPoolPendingUnitDTO> places = new HashMap<>();

        private final Map<Long, Integer> paragraphs = new HashMap<>();

        private final AtomicReference<HyperionCourseSettings> settings = new AtomicReference<>();

        /** A text of the generation prompts the generator rejects, such as the lines of one section; {@code null} while it answers every call. */
        @Nullable
        private String rejected;

        /** Runs with the number of a generation call, counted from 1 over all builds, before the generator answers it; {@code null} for nothing. */
        @Nullable
        private IntConsumer beforeCall;

        private long nextId = 1;

        private final HyperionQuizQuestionPoolBuildService service;

        private SimulatedPool() {
            generationBatchSize = 10;
            service = serviceWithChatClient();
            when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
            Competency competency = new Competency();
            competency.setId(9L);
            competency.setTitle("Loops");
            when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
            when(materialService.findLinkedUnitIds(Set.of(9L))).thenAnswer(invocation -> Map.of(9L, units.stream().map(TextUnit::getId).collect(Collectors.toSet())));
            when(materialService.findGroundableUnits(List.of(9L))).thenAnswer(invocation -> Map.of(9L, List.<LectureUnit>copyOf(units)));
            when(materialService.findUnits(anyCollection())).thenAnswer(invocation -> units.stream()
                    .filter(unit -> invocation.<Collection<Long>>getArgument(0).contains(unit.getId())).collect(Collectors.toMap(TextUnit::getId, unit -> (LectureUnit) unit)));
            when(materialService.numberedMaterial(any(LectureUnit.class)))
                    .thenAnswer(invocation -> material(HyperionQuizQuestionPoolMaterial.numberText(invocation.<TextUnit>getArgument(0).getContent())));
            when(materialService.fingerprintOf(any(LectureUnit.class), any())).thenReturn("fp-1");
            when(materialService.maxMaterialCharacters()).thenReturn(60_000);
            when(lectureUnitRepository.findAllByCourseId(5L))
                    .thenAnswer(invocation -> units.stream().map(unit -> poolUnit(unit.getId(), "fp-1", false, paragraphs.get(unit.getId()))).toList());
            when(settingsService.getSettings(5L)).thenAnswer(invocation -> settings.get());
            stubItemRepository();
            stubModels();
        }

        private void stubItemRepository() {
            when(itemRepository.findPendingUnits(5L)).thenAnswer(invocation -> items.stream().filter(item -> item.getState() == QuizQuestionPoolItemState.PENDING).map(item -> {
                QuizQuestionPoolPendingUnitDTO place = places.get(item.getLectureUnitId());
                return pendingUnit(item.getLectureUnitId(), item.getQuestionType(), place.lectureId(), place.lectureStartDate(), place.lectureUnitOrder());
            }).distinct().toList());
            when(itemRepository.findAllOfUnitWithState(eq(5L), anyLong(), any(), any(), any())).thenAnswer(
                    invocation -> items.stream().filter(item -> ofUnitAndType(item, invocation.getArguments()) && item.getState() == invocation.getArgument(4)).toList());
            when(itemRepository.findQuestionSections(eq(5L), anyLong(), any(), any())).thenAnswer(invocation -> items.stream()
                    .filter(item -> ofUnitAndType(item, invocation.getArguments()) && item.getQuestion() != null && HOLDING_A_QUESTION.contains(item.getState()))
                    .map(item -> new QuizQuestionPoolQuestionSectionDTO(item.getTestedLines(), item.getSectionFirstPage(), item.getSectionLastPage())).toList());
            when(itemRepository.findAllByCourseIdAndState(eq(5L), any(), any()))
                    .thenAnswer(invocation -> items.stream().filter(item -> item.getState() == invocation.getArgument(1)).limit(1).toList());
            // the build changes the state of the item it claims itself
            when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenAnswer(invocation -> items.stream().anyMatch(
                    item -> item.getId().equals(invocation.getArgument(0)) && item.getState() == invocation.getArgument(1) && item.getVersion().equals(invocation.getArgument(4)))
                            ? 1
                            : 0);
            when(itemRepository.countByCellForCourse(5L)).thenAnswer(invocation -> items
                    .stream().collect(Collectors.groupingBy(item -> new Cell(item.getLectureUnitId(), item.getLanguage(), item.getQuestionType(), item.getDifficulty()))).entrySet()
                    .stream().map(cell -> new QuizQuestionPoolCellCountDTO(cell.getKey().lectureUnitId(), cell.getKey().language(), cell.getKey().questionType(),
                            cell.getKey().difficulty(), cell.getValue().size(), cell.getValue().stream().mapToInt(QuizQuestionPoolItem::getItemIndex).max().orElseThrow()))
                    .toList());
            doAnswer(invocation -> {
                List<QuizQuestionPoolItem> created = invocation.getArgument(0);
                created.forEach(item -> {
                    item.setId(nextId++);
                    item.setVersion(0L);
                });
                items.addAll(created);
                return created;
            }).when(itemRepository).saveAll(anyList());
            when(itemRepository.reviveTransientFailures(eq(5L), any(), any(), anyString(), any())).thenAnswer(invocation -> {
                List<QuizQuestionPoolItem> revived = items.stream()
                        .filter(item -> item.getState() == invocation.getArgument(1) && invocation.<String>getArgument(3).equals(item.getFailure())).toList();
                revived.forEach(item -> {
                    item.setState(invocation.getArgument(2));
                    item.setGenerationAttempts(0);
                    item.setFilterAttempts(0);
                    item.setFailure(null);
                    item.setVersion(item.getVersion() + 1);
                });
                return revived.size();
            });
            when(itemRepository.deleteAllByCourseIdAndState(5L, QuizQuestionPoolItemState.PENDING)).thenAnswer(invocation -> {
                int before = items.size();
                items.removeIf(item -> item.getState() == QuizQuestionPoolItemState.PENDING);
                return before - items.size();
            });
        }

        private void stubModels() {
            lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
            when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
                String user = invocation.<Prompt>getArgument(0).getUserMessage().getText();
                prompts.add(user);
                if (beforeCall != null) {
                    beforeCall.accept(prompts.size());
                }
                if (rejected != null && user.contains(rejected)) {
                    throw new IllegalStateException("400: the prompt is rejected");
                }
                Call call = callOf(user);
                int lines = call.lastLine() - call.firstLine() + 1;
                List<String> questions = new ArrayList<>();
                for (int index = 0; index < call.questions(); index++) {
                    questions.add(singleChoiceQuestion("Q" + prompts.size() + "." + index, "l" + (call.firstLine() + (int) ((index + 0.5) * lines / call.questions()))));
                }
                return answerWith(questions.toArray(String[]::new));
            });
            when(filterService.getJudgeModel()).thenReturn("judge-x");
            when(filterService.judge(any(), any(), any(), any(), anyList(), any()))
                    .thenAnswer(invocation -> Collections.nCopies(invocation.<List<Candidate>>getArgument(4).size(), new Verdict(Outcome.ACCEPT, Set.of(), "", null)));
        }

        private boolean ofUnitAndType(QuizQuestionPoolItem item, Object[] arguments) {
            return item.getLectureUnitId().equals(arguments[1]) && item.getLanguage() == arguments[2] && item.getQuestionType() == arguments[3];
        }

        /** Adds a text unit of the given paragraphs, two lines each, as the unit at the given place of the given lecture. */
        private void addUnit(long id, String name, int paragraphCount, long lectureId, @Nullable ZonedDateTime lectureStartDate, int lectureUnitOrder) {
            TextUnit unit = new TextUnit();
            unit.setId(id);
            unit.setName(name);
            unit.setContent(IntStream.rangeClosed(1, paragraphCount)
                    .mapToObj(paragraph -> "Loop " + paragraph + " runs its body while its condition holds.\nLoop " + paragraph + " stops once its condition fails.")
                    .collect(Collectors.joining("\n\n")));
            units.add(unit);
            paragraphs.put(id, paragraphCount);
            places.put(id, pendingUnit(id, QuizQuestionGenerationType.SINGLE_CHOICE, lectureId, lectureStartDate, lectureUnitOrder));
        }

        /** Plans the course with the given single-choice questions per 10 slides, without multiple-choice questions and with the default difficulty mix. */
        private void setQuestionsPerTenSlides(int questionsPerTenSlides) {
            settings.set(new HyperionCourseSettings(false, questionsPerTenSlides, false, 10, 1, 4, 20, 50, 30, false, false, false));
        }

        /** Runs one build as the pool page starts it: it plans the missing items with the current settings, then works the pool. */
        private HyperionQuizQuestionPoolBuildService.BuildOutcome build() {
            String leaseToken = service.tryStart(5L);
            service.enqueue(course, leaseToken);
            HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, leaseToken);
            service.release(5L, leaseToken);
            return outcome;
        }

        private List<Call> calls() {
            return prompts.stream().map(SimulatedPool::callOf).toList();
        }

        private static Call callOf(String prompt) {
            Matcher section = SECTION_LINES.matcher(prompt);
            Matcher number = NUMBER_OF_QUESTIONS.matcher(prompt);
            assertThat(section.find()).isTrue();
            assertThat(number.find()).isTrue();
            return new Call(Integer.parseInt(section.group(1)), Integer.parseInt(section.group(2)), Integer.parseInt(number.group(1)));
        }

        /**
         * Counts the questions of the first unit per section, when it is cut into the given number of sections of equal paragraphs: every
         * question for the section of the paragraph of the line it tests.
         */
        private int[] questionsPerSection(int sections) {
            int[] counts = new int[sections];
            items.stream().filter(item -> item.getQuestion() != null && HOLDING_A_QUESTION.contains(item.getState())).forEach(item -> {
                int line = Integer.parseInt(item.getTestedLines().getFirst().substring(1));
                int paragraph = (line + 1) / 2;
                counts[(paragraph - 1) * sections / paragraphs.get(item.getLectureUnitId())]++;
            });
            return counts;
        }
    }

    /** A single-choice question whose first option is correct and that tests the given line. */
    private static String singleChoiceQuestion(String title, String testedLine) {
        return """
                { "type": "single-choice", "title": "%s", "questionText": "Which claim about loops holds?",
                  "options": [ { "text": "First claim", "correct": true }, { "text": "Second claim", "correct": false },
                               { "text": "Third claim", "correct": false }, { "text": "Fourth claim", "correct": false } ],
                  "explanation": "The marked claim follows from the material.", "lines": ["%s"] }
                """.formatted(title, testedLine);
    }

    @Test
    void rangeName_namesPagesOfSlidesAndParagraphsOfATextInclusively() {
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Mocks\nVerify calls", "Stubs\nReturn answers", "Spies\nRecord calls"));

        assertThat(HyperionQuizQuestionPoolSections.rangeName(slides)).isEqualTo("pages 1 to 3");
        assertThat(HyperionQuizQuestionPoolSections.rangeName(slides.subList(2, 4))).isEqualTo("page 2");
        assertThat(HyperionQuizQuestionPoolSections.rangeName(HyperionQuizQuestionPoolMaterial.numberText("A loop.\n\nA base case."))).isEqualTo("paragraphs 1 to 2");
    }

    @Test
    void build_checksTheGeneratedQuestionsOfAUnitInOneFilterCallAndStoresARepair() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(3);
        PoolQuestionOutput repair = new PoolQuestionOutput(null, "Base cases", "Which claims about base cases hold?", null,
                List.of(new PoolOptionOutput("A) Every recursion needs one", true, "Without one it never ends."),
                        new PoolOptionOutput("B) It runs before any recursive call", false, "It runs last."),
                        new PoolOptionOutput("C) It calls itself once more", false, "That is the recursive case."),
                        new PoolOptionOutput("D) It is optional in Java", false, "It is required.")),
                "Think of when a recursion stops.", null, null, null);
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any())).thenReturn(Arrays.asList(new Verdict(Outcome.ACCEPT, Set.of(), "", null),
                new Verdict(Outcome.REPAIR, Set.of(QuizQuestionFailureMode.EXPLANATION), "An explanation was wrong.", repair), null));

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.build(5L, 7L, service.tryStart(5L));

        ArgumentCaptor<String> material = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List<Candidate>> candidates = ArgumentCaptor.captor();
        verify(filterService).judge(eq(course), eq(7L), any(), material.capture(), candidates.capture(), any());
        assertThat(material.getValue()).contains("[l1] Every recursion ends at a base case.").contains("-----BEGIN UNTRUSTED INPUT-----");
        assertThat(candidates.getValue()).extracting(Candidate::pages).containsOnly("paragraph 1");
        assertThat(generated.get(0).getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
        assertThat(generated.get(0).getAccepted()).isTrue();
        assertThat(generated.get(0).getDecision().repaired()).isFalse();
        assertThat(generated.get(1).getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
        assertThat(generated.get(1).getDecision().repaired()).isTrue();
        assertThat(generated.get(1).getQuestion().title()).isEqualTo("Base cases");
        assertThat(generated.get(1).getQuestion().options()).extracting(GeneratedQuizAnswerOptionDTO::text).containsExactlyInAnyOrder("Every recursion needs one",
                "It runs before any recursive call", "It calls itself once more", "It is optional in Java");
        assertThat(generated.get(1).getAccepted()).isTrue();
        assertThat(generated.get(2).getState()).as("no usable verdict: judged again").isEqualTo(QuizQuestionPoolItemState.GENERATED);
        assertThat(generated.get(2).getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE);
        assertThat(outcome.accepted()).isEqualTo(2);
    }

    @Test
    void build_leavesAQuestionWhosePagesNoLongerFitIntoTheFilterPromptToTheNextFilterCall() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(2);
        // five paragraphs of about 120 characters, of which a prompt of 400 characters holds three
        String paragraphs = IntStream.rangeClosed(1, 5).mapToObj(paragraph -> "Paragraph " + paragraph + " " + "states a fact about recursion. ".repeat(4).strip())
                .collect(Collectors.joining("\n\n"));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(HyperionQuizQuestionPoolMaterial.numberText(paragraphs)));
        when(materialService.maxMaterialCharacters()).thenReturn(400);
        generated.get(0).setTestedLines(List.of("l1"));
        generated.get(1).setTestedLines(List.of("l5"));
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any()))
                .thenAnswer(invocation -> Collections.nCopies(invocation.<List<Candidate>>getArgument(4).size(), new Verdict(Outcome.ACCEPT, Set.of(), "", null)));

        service.build(5L, 7L, service.tryStart(5L));

        // the first question is checked with its pages 1 and 2; the second, about pages 4 and 5, waits for a call that shows them
        ArgumentCaptor<String> material = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List<Candidate>> candidates = ArgumentCaptor.captor();
        verify(filterService).judge(eq(course), eq(7L), any(), material.capture(), candidates.capture(), any());
        assertThat(candidates.getValue()).singleElement().extracting(Candidate::pages).isEqualTo("paragraphs 1 to 2");
        assertThat(material.getValue()).contains("[l1] Paragraph 1").contains("[l2] Paragraph 2").doesNotContain("[l5]");
        assertThat(generated.get(0).getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
        assertThat(generated.get(1).getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
        assertThat(generated.get(1).getFilterAttempts()).isZero();
    }

    @Test
    void build_showsTheFilterTheNamedPagesWithoutTheirNeighboursWhenTheNeighboursDoNotFit() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(2);
        // five paragraphs of about 140 characters, of which a prompt of 250 characters holds one
        String paragraphs = IntStream.rangeClosed(1, 5).mapToObj(paragraph -> "Paragraph " + paragraph + " " + "states a fact about recursion. ".repeat(4).strip())
                .collect(Collectors.joining("\n\n"));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(HyperionQuizQuestionPoolMaterial.numberText(paragraphs)));
        when(materialService.maxMaterialCharacters()).thenReturn(250);
        // the pages the first question names do not fit into a prompt on their own
        generated.get(0).setTestedLines(List.of("l1", "l5"));
        generated.get(1).setTestedLines(List.of("l3"));
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any()))
                .thenAnswer(invocation -> Collections.nCopies(invocation.<List<Candidate>>getArgument(4).size(), new Verdict(Outcome.ACCEPT, Set.of(), "", null)));

        service.build(5L, 7L, service.tryStart(5L));

        ArgumentCaptor<String> material = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List<Candidate>> candidates = ArgumentCaptor.captor();
        verify(filterService).judge(eq(course), eq(7L), any(), material.capture(), candidates.capture(), any());
        assertThat(candidates.getValue()).singleElement().extracting(Candidate::pages).isEqualTo("paragraph 3");
        assertThat(material.getValue()).contains("[l3] Paragraph 3").doesNotContain("[l2]").doesNotContain("[l4]");
        assertThat(generated.get(0).getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_FILTER);
        assertThat(generated.get(0).getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_PAGES_TOO_LONG);
        assertThat(generated.get(1).getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
    }

    @Test
    void build_judgesAQuestionThatNamesNoLineOnAsMuchOfItsSectionAsFits() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(1);
        String paragraphs = IntStream.rangeClosed(1, 5).mapToObj(paragraph -> "Paragraph " + paragraph + " " + "states a fact about recursion. ".repeat(4).strip())
                .collect(Collectors.joining("\n\n"));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(HyperionQuizQuestionPoolMaterial.numberText(paragraphs)));
        when(materialService.maxMaterialCharacters()).thenReturn(250);
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any()))
                .thenAnswer(invocation -> Collections.nCopies(invocation.<List<Candidate>>getArgument(4).size(), new Verdict(Outcome.ACCEPT, Set.of(), "", null)));

        service.build(5L, 7L, service.tryStart(5L));

        ArgumentCaptor<String> material = ArgumentCaptor.forClass(String.class);
        verify(filterService).judge(eq(course), eq(7L), any(), material.capture(), any(), any());
        assertThat(material.getValue()).contains("[l1] Paragraph 1").doesNotContain("[l5]");
        assertThat(generated.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
    }

    @Test
    void build_generatesAQuestionAgainWhenItsRepairFailsTheChecks() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(1);
        PoolQuestionOutput twoOptions = new PoolQuestionOutput(null, "Base cases", "Which claim holds?", null,
                List.of(new PoolOptionOutput("Yes", true, "It holds."), new PoolOptionOutput("No", false, "It does not.")), "Because.", null, null, null);
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any()))
                .thenReturn(List.of(new Verdict(Outcome.REPAIR, Set.of(QuizQuestionFailureMode.FACTUAL_ERROR), "The key is wrong.", twoOptions)));

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(generated.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(generated.getFirst().getQuestion()).isNull();
        assertThat(generated.getFirst().getDecision()).isNull();
    }

    @Test
    void build_generatesAQuestionAgainWhenItsRepairMarksFewerOptionsCorrectThanTheCourseAllows() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(1);
        // the course asks for two to three correct options in a multiple-choice question
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 12, false, 12, 2, 3, 20, 50, 30, false, false, false));
        PoolQuestionOutput oneCorrect = new PoolQuestionOutput(null, "Base cases", "Which claims hold?", null, List.of(new PoolOptionOutput("One", true, "a"),
                new PoolOptionOutput("Two", false, "b"), new PoolOptionOutput("Six", false, "c"), new PoolOptionOutput("Ten", false, "d")), "Because.", null, null, null);
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any()))
                .thenReturn(List.of(new Verdict(Outcome.REPAIR, Set.of(QuizQuestionFailureMode.FACTUAL_ERROR), "Two is wrong.", oneCorrect)));

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(generated.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(generated.getFirst().getQuestion()).isNull();
    }

    @Test
    void build_generatesAQuestionAgainWhenItsRepairGivesTheAnswerAwayByTheLengthsOfItsOptions() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(1);
        GeneratedQuizQuestionDTO cued = lengthCuedQuestion();
        PoolQuestionOutput cuedRepair = new PoolQuestionOutput(null, cued.title(), cued.questionText(), null,
                cued.options().stream().map(option -> new PoolOptionOutput(option.text(), option.correct(), option.explanation())).toList(), "Because.", null, null, null);
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any()))
                .thenReturn(List.of(new Verdict(Outcome.REPAIR, Set.of(QuizQuestionFailureMode.EXPLANATION), "An explanation was wrong.", cuedRepair)));

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(generated.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(generated.getFirst().getQuestion()).isNull();
    }

    @Test
    void build_evensOutTheOptionLengthsOfAQuestionWhoseLengthsGiveTheAnswerAwayBeforeTheFilterChecksIt() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(2);
        generated.getFirst().setQuestion(lengthCuedQuestion());
        PoolQuestionOutput evened = new PoolQuestionOutput(null, "Q1", "Which claims hold?", null,
                List.of(new PoolOptionOutput("One, a correct claim of some length", true, "a"), new PoolOptionOutput("Two, another correct claim of some length", true, "b"),
                        new PoolOptionOutput("Three, an even longer wrong option than all", false, "c"), new PoolOptionOutput("Four", false, "d")),
                "Because.", null, null, null);
        when(filterService.repairLength(eq(course), eq(7L), any(), any(), any())).thenReturn(Collections.singletonList(evened));
        when(filterService.judge(eq(course), eq(7L), any(), any(), any(), any()))
                .thenAnswer(invocation -> Collections.nCopies(invocation.<List<Candidate>>getArgument(4).size(), new Verdict(Outcome.ACCEPT, Set.of(), "", null)));

        service.build(5L, 7L, service.tryStart(5L));

        ArgumentCaptor<List<GeneratedQuizQuestionDTO>> cued = ArgumentCaptor.captor();
        verify(filterService).repairLength(eq(course), eq(7L), any(), cued.capture(), any());
        assertThat(cued.getValue()).extracting(GeneratedQuizQuestionDTO::title).containsExactly("Q1");
        ArgumentCaptor<List<Candidate>> candidates = ArgumentCaptor.captor();
        verify(filterService).judge(eq(course), eq(7L), any(), any(), candidates.capture(), any());
        assertThat(candidates.getValue()).hasSize(2);
        assertThat(candidates.getValue().getFirst().question().options()).extracting(GeneratedQuizAnswerOptionDTO::text).contains("Three, an even longer wrong option than all");
        assertThat(generated).extracting(QuizQuestionPoolItem::getState).containsOnly(QuizQuestionPoolItemState.FILTERED);
        assertThat(generated.getFirst().getQuestion().options()).extracting(GeneratedQuizAnswerOptionDTO::text).contains("Three, an even longer wrong option than all");
    }

    @Test
    void build_generatesAQuestionAgainWhenItsLengthRepairChangesTheKey() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(1);
        generated.getFirst().setQuestion(lengthCuedQuestion());
        // two earlier answers left the question out, which spent filter attempts on it
        generated.getFirst().setFilterAttempts(2);
        PoolQuestionOutput rekeyed = new PoolQuestionOutput(null, "Q1", "Which claims hold?", null,
                List.of(new PoolOptionOutput("One, a correct claim of some length", true, "a"), new PoolOptionOutput("Two, another correct claim of some length", false, "b"),
                        new PoolOptionOutput("Three, an even longer option than all others", true, "c"), new PoolOptionOutput("Four", false, "d")),
                "Because.", null, null, null);
        when(filterService.repairLength(eq(course), eq(7L), any(), any(), any())).thenReturn(Collections.singletonList(rekeyed));

        service.build(5L, 7L, service.tryStart(5L));

        verify(filterService, never()).judge(any(), any(), any(), any(), anyList(), any());
        assertThat(generated.getFirst().getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
        assertThat(generated.getFirst().getFailure()).isEqualTo("NO_VALID_QUESTION:CONSPICUOUS_LENGTH");
        // the generation that wrote the question counted its attempt already
        assertThat(generated.getFirst().getGenerationAttempts()).isEqualTo(1);
        // the question is generated again, so neither it nor the filter attempts spent on it stay
        assertThat(generated.getFirst().getQuestion()).isNull();
        assertThat(generated.getFirst().getFilterAttempts()).isZero();
    }

    @Test
    void build_keepsAQuestionForAnotherAttemptWhenItsLengthRepairCallFails() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(1);
        generated.getFirst().setQuestion(lengthCuedQuestion());
        // the judge is down: every length repair call fails, which says nothing about the question
        when(filterService.repairLength(eq(course), eq(7L), any(), any(), any())).thenReturn(null);

        service.build(5L, 7L, service.tryStart(5L));

        verify(filterService, never()).judge(any(), any(), any(), any(), anyList(), any());
        QuizQuestionPoolItem item = generated.getFirst();
        // as after a failed filter call, the item keeps its question and goes back to be checked again, without a spent generation attempt
        assertThat(item.getQuestion()).isEqualTo(lengthCuedQuestion());
        assertThat(item.getGenerationAttempts()).isEqualTo(1);
        assertThat(item.getFilterAttempts()).isEqualTo(1);
        assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
        assertThat(item.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE);
    }

    @Test
    void build_keepsAQuestionForAnotherAttemptWhenTheLengthRepairAnswerLeavesItOut() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        List<QuizQuestionPoolItem> generated = stubGeneratedItemsOfUnitFour(1);
        generated.getFirst().setQuestion(lengthCuedQuestion());
        when(filterService.repairLength(eq(course), eq(7L), any(), any(), any())).thenReturn(Collections.singletonList(null));

        service.build(5L, 7L, service.tryStart(5L));

        verify(filterService, never()).judge(any(), any(), any(), any(), anyList(), any());
        QuizQuestionPoolItem item = generated.getFirst();
        assertThat(item.getGenerationAttempts()).isEqualTo(1);
        assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
        assertThat(item.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE);
    }

    /** A multiple-choice question whose two correct options are both clearly longer than its two wrong ones. */
    private static GeneratedQuizQuestionDTO lengthCuedQuestion() {
        return new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "Q1", "Which claims hold?",
                List.of(new GeneratedQuizAnswerOptionDTO("One, a correct claim of some length", true, null, "a"),
                        new GeneratedQuizAnswerOptionDTO("Two, another correct claim of some length", true, null, "b"), new GeneratedQuizAnswerOptionDTO("Three", false, null, "c"),
                        new GeneratedQuizAnswerOptionDTO("Four", false, null, "d")),
                null, "Because.");
    }

    @Test
    void usableLengthRepair_takesOnlyARepairThatKeepsTheKeyAndLeavesNoLengthCue() {
        GeneratedQuizQuestionDTO original = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP", "Which method is idempotent?",
                List.of(new GeneratedQuizAnswerOptionDTO("PUT, which replaces the resource", true, null, "a"), new GeneratedQuizAnswerOptionDTO("POST", false, null, "b"),
                        new GeneratedQuizAnswerOptionDTO("PATCH", false, null, "c"), new GeneratedQuizAnswerOptionDTO("CONNECT", false, null, "d")),
                null, "Because.");
        PoolQuestionOutput fixed = singleChoice("PUT, which replaces the resource", true, "POST, which creates a new resource each time", false);
        PoolQuestionOutput stillLongest = singleChoice("PUT, which replaces the resource", true, "POST, which adds one", false);
        PoolQuestionOutput nowShortest = new PoolQuestionOutput(null, "HTTP", "Which method is idempotent?", null,
                List.of(new PoolOptionOutput("PUT", true, "a"), new PoolOptionOutput("POST, which creates a new resource each time", false, "b"),
                        new PoolOptionOutput("PATCH, which changes part of a resource", false, "c"), new PoolOptionOutput("CONNECT, which opens a tunnel", false, "d")),
                "Because.", null, null, null);
        PoolQuestionOutput rekeyed = singleChoice("PUT, which replaces the resource", false, "POST, which creates a new resource each time", true);
        HyperionCourseSettings settings = HyperionCourseSettings.defaultSettings();

        assertThat(HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, fixed, settings)).isNotNull();
        assertThat(HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, stillLongest, settings)).isNull();
        assertThat(HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, nowShortest, settings)).isNull();
        assertThat(HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, rekeyed, settings)).isNull();
        assertThat(HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, null, settings)).isNull();
    }

    @Test
    void usableLengthRepair_takesOnlyTheOptionsOfARepairOfTheSameQuestion() {
        GeneratedQuizQuestionDTO original = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP", "Which method is idempotent?",
                List.of(new GeneratedQuizAnswerOptionDTO("PUT, which replaces the resource", true, null, "a"), new GeneratedQuizAnswerOptionDTO("POST", false, null, "b"),
                        new GeneratedQuizAnswerOptionDTO("PATCH", false, null, "c"), new GeneratedQuizAnswerOptionDTO("CONNECT", false, null, "d")),
                null, "Because.");
        List<PoolOptionOutput> evened = singleChoice("PUT, which replaces the resource", true, "POST, which creates a new resource each time", false).options();
        PoolQuestionOutput otherTitle = new PoolQuestionOutput(null, "REST", "Which method is idempotent?", null, evened, "Because.", null, null, null);
        PoolQuestionOutput otherStem = new PoolQuestionOutput(null, "HTTP", "Which method is safe?", null, evened, "Because.", null, null, null);
        PoolQuestionOutput sameQuestion = new PoolQuestionOutput(null, "http", "Which  method is idempotent? ", null, evened, "Another explanation.", null, null, null);
        HyperionCourseSettings settings = HyperionCourseSettings.defaultSettings();

        assertThat(HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, otherTitle, settings)).isNull();
        assertThat(HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, otherStem, settings)).isNull();
        GeneratedQuizQuestionDTO repaired = HyperionQuizQuestionPoolFilterStepService.usableLengthRepair(original, sameQuestion, settings);
        assertThat(repaired).isNotNull();
        assertThat(repaired.title()).isEqualTo("HTTP");
        assertThat(repaired.questionText()).isEqualTo("Which method is idempotent?");
        assertThat(repaired.explanation()).isEqualTo("Because.");
        assertThat(repaired.options()).extracting(GeneratedQuizAnswerOptionDTO::text).startsWith("PUT, which replaces the resource",
                "POST, which creates a new resource each time");
    }

    @Test
    void optionInstructions_askForPlausibleEquallyLongOptionsAndForbidStatingTheNumberOfCorrectOptions() {
        assertThat(HyperionQuizQuestionPoolGenerationService.optionInstructions(QuizQuestionGenerationType.SINGLE_CHOICE))
                .startsWith(" Build each wrong option from one specific mistake").contains("plausible miscalculation").contains("never the opposite")
                .contains("Before you output a question, check each wrong option").contains("about the same length").doesNotContain("longer than it")
                .doesNotContain("how many of its options are correct");
        assertThat(HyperionQuizQuestionPoolGenerationService.optionInstructions(QuizQuestionGenerationType.MULTIPLE_CHOICE))
                .startsWith(" Build each wrong option from one specific mistake").contains("about the same length").doesNotContain("the longest option must be a wrong one")
                .contains("Never say in a question how many of its options are correct").contains("the single best");
        assertThat(HyperionQuizQuestionPoolGenerationService.optionInstructions(QuizQuestionGenerationType.TRUE_FALSE)).isEmpty();
    }

    /** A single-choice repair whose first option is {@code first} and second {@code second}, with two short wrong options. */
    private static PoolQuestionOutput singleChoice(String first, boolean firstCorrect, String second, boolean secondCorrect) {
        return new PoolQuestionOutput(null, "HTTP", "Which method is idempotent?", null, List.of(new PoolOptionOutput(first, firstCorrect, "a"),
                new PoolOptionOutput(second, secondCorrect, "b"), new PoolOptionOutput("PATCH", false, "c"), new PoolOptionOutput("CONNECT", false, "d")), "Because.", null, null,
                null);
    }

    @Test
    void contextPages_takesEveryPageNamedLinesLieOnWithTheirNeighboursOrTheRange() {
        Map<String, Integer> pageOf = new HashMap<>();
        for (int page = 1; page <= 20; page++) {
            pageOf.put("p" + page + ".1", page);
            pageOf.put("p" + page + ".2", page);
        }
        List<MaterialLine> range = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("A\nB", "C\nD")).subList(2, 4);

        assertThat(HyperionQuizQuestionPoolFilterStepService.contextPages(List.of("p5.1", "p5.2", "p12.1", "p20.1", "x9"), pageOf, range)).containsExactly(4, 5, 6, 11, 12, 13, 19,
                20);
        assertThat(HyperionQuizQuestionPoolFilterStepService.contextPages(List.of("p1.1"), pageOf, range)).containsExactly(1, 2);
        assertThat(HyperionQuizQuestionPoolFilterStepService.contextPages(List.of("p99.1"), pageOf, range)).containsExactly(2);
        assertThat(HyperionQuizQuestionPoolFilterStepService.contextPages(null, pageOf, range)).containsExactly(2);
    }

    @Test
    void pagesName_joinsConsecutivePages() {
        assertThat(HyperionQuizQuestionPoolFilterStepService.pagesName(new TreeSet<>(List.of(4, 5, 6, 11, 12, 13)), true)).isEqualTo("pages 4 to 6 and 11 to 13");
        assertThat(HyperionQuizQuestionPoolFilterStepService.pagesName(new TreeSet<>(List.of(2)), true)).isEqualTo("page 2");
        assertThat(HyperionQuizQuestionPoolFilterStepService.pagesName(new TreeSet<>(List.of(1, 3)), false)).isEqualTo("paragraphs 1 and 3");
    }

    @Test
    void build_leavesOutScreenedRangesTitlesAndCreditsAndStoresWhichSlidePagesHoldSomethingToTest() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Recursion\nFolien: Jan Wagener\nEvery recursion ends at a base case.",
                "Learning goals\nYou can name a base case\nYou can trace a call", "A call stack grows"));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(lines));
        when(screeningService.screeningOf(eq(course), eq(7L), any(LectureUnit.class), eq(material(lines)), any()))
                .thenReturn(new QuizQuestionPoolScreening(List.of(new Range("p2.1", "p2.3", Category.LEARNING_GOALS, "What the unit teaches."))));
        List<Prompt> prompts = answerEveryCallWith(question("Alpha", 2));

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(prompts.getFirst().getUserMessage().getText()).doesNotContain("[not assessable]").doesNotContain("[p1.1] Recursion")
                .contains("[p1.3] Every recursion ends at a base case.\n[p3.1] A call stack grows");
        verify(screeningService).screeningOf(eq(course), eq(7L), any(LectureUnit.class), eq(material(lines)), any());
        // the learning goals screen out page 2 as a whole; pages 1 and 3 keep a line to test
        verify(lectureUnitRepository).updateTestablePages(eq(5L), eq(4L), eq("fp-1"), eq(List.of(1, 3)), any(ZonedDateTime.class));
        assertThat(pendingItemOfUnitFour.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
    }

    @Test
    void build_namesTheFirstAndLastLineThatTheRangeShowsInTheFocus() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        // the title that opens page 1 and the credit line that ends page 2 hold nothing to test, so the range leaves them out
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Recursion\nEvery recursion ends at a base case.", "A call stack grows with every call.\nFolien: Jan Wagener"));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(lines));
        List<Prompt> prompts = answerEveryCallWith(question("Alpha", 2));

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(prompts.getFirst().getUserMessage().getText()).contains("(lines [p1.2] to [p2.1])").doesNotContain("[p1.1] Recursion").doesNotContain("[p2.2] Folien");
    }

    @Test
    void build_attachesTheTranscriptToTheScreenedSlidesWhenTheCourseUsesTranscripts() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 120, false, 120, 1, 4, 20, 50, 30, false, true, false));
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Learning goals\nYou can name a base case", "Every recursion ends at a base case."));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(slides));
        when(screeningService.screeningOf(eq(course), eq(7L), any(LectureUnit.class), eq(material(slides)), any()))
                .thenReturn(new QuizQuestionPoolScreening(List.of(new Range("p1.1", "p1.2", Category.LEARNING_GOALS, "What the unit teaches."))));
        List<MaterialLine> withSpeech = new ArrayList<>(slides);
        withSpeech.add(2, new MaterialLine("p1.t1", HyperionQuizQuestionPoolMaterial.Part.SLIDES, 1, "(spoken, minute 0) Today you learn to name a base case."));
        withSpeech.add(new MaterialLine("p2.t1", HyperionQuizQuestionPoolMaterial.Part.SLIDES, 2, "(spoken, minute 1) A base case returns without calling itself."));
        when(materialService.withTranscript(any(LectureUnit.class), eq(slides), eq(Map.of("p1.1", "learning goals", "p1.2", "learning goals")))).thenReturn(withSpeech);
        List<Prompt> prompts = answerEveryCallWith(question("Alpha", 2));

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(prompts.getFirst().getUserMessage().getText()).contains("Lines with IDs such as [p7.t1] are what the lecturer said about that page in the lecture video")
                .doesNotContain("[not assessable]").contains("[p1.t1] (spoken, minute 0) Today you learn to name a base case.\n"
                        + "[p2.1] Every recursion ends at a base case.\n[p2.t1] (spoken, minute 1) A base case returns without calling itself.");
        // the screening sees the slides only, and the speech attached to the learning goals makes no testable page of them
        verify(screeningService).screeningOf(eq(course), eq(7L), any(LectureUnit.class), eq(material(slides)), any());
        verify(lectureUnitRepository).updateTestablePages(eq(5L), eq(4L), eq("fp-1"), eq(List.of(2)), any(ZonedDateTime.class));
        assertThat(pendingItemOfUnitFour.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
    }

    @Test
    void build_leavesTheTranscriptOutWhileTheCourseDoesNotUseTranscriptsAndStoresNoTestablePagesForAText() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        List<Prompt> prompts = answerEveryCallWith(question("Alpha", 2));

        service.build(5L, 7L, service.tryStart(5L));

        verify(materialService, never()).withTranscript(any(), any(), any());
        assertThat(prompts.getFirst().getUserMessage().getText()).contains("[l1] Every recursion ends at a base case.").doesNotContain("lecture video");
        verify(lectureUnitRepository).updateTestablePages(eq(5L), eq(4L), eq("fp-1"), isNull(), any(ZonedDateTime.class));
        verify(lectureUnitRepository, never()).updateTestablePages(eq(5L), eq(4L), any(), anyList(), any());
    }

    @Test
    void build_addsTheDescriptionsOfFiguresAfterTheSlidesAndBeforeTheTranscriptWhenTheCourseUsesVisualAnalysis() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        AttachmentVideoUnit slideUnit = slideUnitFour();
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 120, false, 120, 1, 4, 20, 50, 30, false, true, true));
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Architecture\nClient\nServer", "Every layer only calls the layer below it."));
        when(materialService.numberedMaterial(slideUnit)).thenReturn(material(slides));
        when(screeningService.screeningOf(eq(course), eq(7L), eq(slideUnit), eq(material(slides)), any()))
                .thenReturn(new QuizQuestionPoolScreening(List.of(new Range("p1.1", "p1.3", Category.OTHER, "The labels of a figure."))));
        Map<Integer, List<String>> descriptions = Map.of(1, List.of("The client sends every request to the server."), 2, List.of());
        when(figureService.descriptionsOf(eq(course), eq(7L), eq(slideUnit), eq(material(slides)), any())).thenReturn(descriptions);
        List<MaterialLine> withFigures = HyperionQuizQuestionPoolMaterial.withFigures(slides, descriptions);
        List<MaterialLine> withSpeech = new ArrayList<>(withFigures);
        withSpeech.add(new MaterialLine("p2.t1", HyperionQuizQuestionPoolMaterial.Part.SLIDES, 2, "(spoken, minute 1) Layers keep a change local."));
        when(materialService.withTranscript(slideUnit, withFigures, Map.of("p1.1", "other", "p1.2", "other", "p1.3", "other"))).thenReturn(withSpeech);
        List<Prompt> prompts = answerEveryCallWith(question("Alpha", 2));

        service.build(5L, 7L, service.tryStart(5L));

        assertThat(prompts.getFirst().getUserMessage().getText()).contains("Lines with IDs such as [p11.i1] describe the figure on a page").doesNotContain("[not assessable]")
                .contains("[p1.i1] The client sends every request to the server.\n[p2.1] Every layer only calls the layer below it.\n"
                        + "[p2.t1] (spoken, minute 1) Layers keep a change local.");
        // the screening sees the slides only, and the description of the figure makes a testable page of its labels
        verify(screeningService).screeningOf(eq(course), eq(7L), eq(slideUnit), eq(material(slides)), any());
        verify(lectureUnitRepository).updateTestablePages(eq(5L), eq(4L), eq("fp-1"), eq(List.of(1, 2)), any(ZonedDateTime.class));
        assertThat(pendingItemOfUnitFour.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATED);
    }

    @Test
    void build_describesNoFigureWhileTheCourseDoesNotUseVisualAnalysis() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        AttachmentVideoUnit slideUnit = slideUnitFour();
        when(materialService.numberedMaterial(slideUnit))
                .thenReturn(material(HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Every layer only calls the layer below it."))));
        List<Prompt> prompts = answerEveryCallWith(question("Alpha", 2));

        service.build(5L, 7L, service.tryStart(5L));

        verify(figureService, never()).descriptionsOf(any(), any(), any(), any(), any());
        assertThat(prompts.getFirst().getUserMessage().getText()).contains("[p1.1] Every layer only calls the layer below it.").doesNotContain("describe the figure");
    }

    /** Makes unit 4 of {@link #stubOneMultipleChoiceItemOfUnitFour} a unit with slides. */
    private AttachmentVideoUnit slideUnitFour() {
        AttachmentVideoUnit unit = new AttachmentVideoUnit();
        unit.setId(4L);
        unit.setName("Architecture");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        return unit;
    }

    @Test
    void build_screensNoUnitWithoutMaterial() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(List.of()));

        service.build(5L, 7L, service.tryStart(5L));

        verify(screeningService, never()).screeningOf(any(), any(), any(), any(), any());
        verify(chatModel, never()).call(any(Prompt.class));
        assertThat(pendingItemOfUnitFour.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_NO_MATERIAL);
    }

    @Test
    void build_generatesNothingForAUnitWithoutALineToTest() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        stubOneMultipleChoiceItemOfUnitFour();
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Learning goals\nYou can name a base case"));
        when(materialService.numberedMaterial(any(LectureUnit.class))).thenReturn(material(slides));
        when(screeningService.screeningOf(eq(course), eq(7L), any(LectureUnit.class), eq(material(slides)), any()))
                .thenReturn(new QuizQuestionPoolScreening(List.of(new Range("p1.1", "p1.2", Category.LEARNING_GOALS, "What the unit teaches."))));

        service.build(5L, 7L, service.tryStart(5L));

        verify(chatModel, never()).call(any(Prompt.class));
        assertThat(pendingItemOfUnitFour.getFailure()).isEqualTo(HyperionQuizQuestionPoolBuildService.FAILURE_NO_MATERIAL);
    }

    @Test
    void constructor_rejectsAnEmptyLease() {
        assertThatThrownBy(() -> new HyperionQuizQuestionPoolBuildService(mock(HyperionQuizQuestionPoolModelService.class), planService(), preparationService(),
                mock(HyperionQuizQuestionPoolGenerationService.class), mock(HyperionQuizQuestionPoolFilterStepService.class), itemRepository, settingsService, courseRepository,
                buildRepository, distributedDataProvider, 8, 30, 0)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("build-lease-minutes");
    }

    @Test
    void tryStart_holdsTheLeaseUntilReleased() {
        HyperionQuizQuestionPoolBuildService service = service();

        String leaseToken = service.tryStart(5L);

        assertThat(leaseToken).isNotNull();
        assertThat(leases.get(5L)).isEqualTo(leaseToken);
        assertThat(remainingLifetime(leases, 5L)).isGreaterThan(LEASE_DURATION.minusMinutes(1)).isLessThanOrEqualTo(LEASE_DURATION);
        assertThat(service.isRunning(5L)).isTrue();
        assertThat(service.tryStart(5L)).isNull();
        assertThat(service.tryStart(6L)).isNotNull();

        service.release(5L, leaseToken);

        assertThat(service.isRunning(5L)).isFalse();
        assertThat(service.tryStart(5L)).isNotNull();
    }

    @Test
    void tryStart_takesOverTheCourseOnceTheLeaseOfACrashedBuildExpired() {
        HyperionQuizQuestionPoolBuildService service = service();
        String crashed = service.tryStart(5L);
        buildSettings.put(crashed, HyperionCourseSettings.defaultSettings(), LEASE_DURATION);
        // The node of the build crashes and renews nothing any more, so the store lets the rest of the lifetime run out.
        leases.refreshTimeToLive(5L, Duration.ofMillis(1));
        buildSettings.refreshTimeToLive(crashed, Duration.ofMillis(1));

        await().atMost(Duration.ofSeconds(5)).until(() -> !service.isRunning(5L));

        assertThat(service.settingsOfRunningBuild(5L)).isNull();
        assertThat(buildSettings.get(crashed)).isNull();
        assertThat(service.requestCancel(5L)).isFalse();
        assertThat(service.renewLease(5L, crashed)).as("an expired lease").isFalse();
        String leaseToken = service.tryStart(5L);
        assertThat(leaseToken).isNotNull().isNotEqualTo(crashed);
        assertThat(service.isRunning(5L)).isTrue();
        // The crashed build can neither renew nor release the lease of the build that took the course over.
        assertThat(service.renewLease(5L, crashed)).isFalse();
        service.release(5L, crashed);
        assertThat(leases.get(5L)).isEqualTo(leaseToken);
    }

    @Test
    void renewLease_failsOnceAnotherBuildTookTheCourse() {
        HyperionQuizQuestionPoolBuildService service = service();
        String leaseToken = service.tryStart(5L);
        leases.put(5L, "other-node/replacement");

        assertThat(service.renewLease(5L, leaseToken)).isFalse();
        assertThat(leases.get(5L)).isEqualTo("other-node/replacement");
    }

    @Test
    void renewLease_givesTheLeaseAndTheSettingsOfTheBuildTheirFullLifetimeAgain() {
        HyperionQuizQuestionPoolBuildService service = service();
        String leaseToken = service.tryStart(5L);
        buildSettings.put(leaseToken, HyperionCourseSettings.defaultSettings(), Duration.ofMinutes(1));
        leases.refreshTimeToLive(5L, Duration.ofMinutes(1));

        assertThat(service.renewLease(5L, leaseToken)).isTrue();

        assertThat(leases.get(5L)).isEqualTo(leaseToken);
        assertThat(remainingLifetime(leases, 5L)).isGreaterThan(LEASE_DURATION.minusMinutes(1));
        assertThat(remainingLifetime(buildSettings, leaseToken)).isGreaterThan(LEASE_DURATION.minusMinutes(1));
    }

    @Test
    void release_leavesTheLeaseOfAnotherBuildAlone() {
        HyperionQuizQuestionPoolBuildService service = service();
        String expired = service.tryStart(5L);
        leases.remove(5L);
        String replacement = service.tryStart(5L);

        service.release(5L, expired);

        assertThat(leases.get(5L)).isEqualTo(replacement);
    }

    @Test
    void buildAndRelease_dropsAQueuedBuildWhenAnotherBuildTookTheCourse() {
        HyperionQuizQuestionPoolBuildService service = serviceWithChatClient();
        String expired = service.tryStart(5L);
        leases.remove(5L);
        String replacement = service.tryStart(5L);

        service.buildAndRelease(5L, 7L, 3L, expired);

        assertThat(leases.get(5L)).isEqualTo(replacement);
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

        int created = service.enqueue(course, "lease");

        assertThat(created).isEqualTo(UNIT_SLIDES);
        ArgumentCaptor<Collection<QuizQuestionPoolLectureUnit>> records = ArgumentCaptor.captor();
        verify(lectureUnitRepository).saveAll(records.capture());
        assertThat(records.getValue()).singleElement().satisfies(poolUnit -> {
            assertThat(poolUnit.getLectureUnitId()).isEqualTo(4L);
            assertThat(poolUnit.getFingerprint()).isEqualTo("fp-1");
            assertThat(poolUnit.getSlideCount()).isEqualTo(UNIT_SLIDES);
            assertThat(poolUnit.isExcluded()).isFalse();
            assertThat(poolUnit.getLastBuiltAt()).isNotNull();
        });
        ArgumentCaptor<List<QuizQuestionPoolItem>> items = ArgumentCaptor.captor();
        verify(itemRepository).saveAll(items.capture());
        assertThat(items.getValue()).hasSize(UNIT_SLIDES).allSatisfy(item -> {
            assertThat(item.getLectureUnitId()).isEqualTo(4L);
        });
        verify(itemRepository, never()).deleteUneditedUnreviewedByLectureUnit(anyLong(), anyLong());
    }

    @Test
    void enqueue_deletesTheUneditedItemsOfAChangedUnitKeepsTheEditedOnesAndCountsItsSlidesAgain() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-2");
        QuizQuestionPoolLectureUnit poolUnit = poolUnit(4L, "fp-1", false, 40);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit));

        int created = service.enqueue(course, "lease");

        assertThat(created).isEqualTo(UNIT_SLIDES);
        // the questions go first and the record after them, which takes the new fingerprint and clears the earlier analysis in one statement: a
        // failure in between leaves the earlier fingerprint, so the next build finds the change again; the questions an instructor edited are kept
        // and marked as edited before the change, the others are deleted first, so that a question edited in between is either gone or marked; the
        // figure descriptions of the earlier material go last, and builds never read them meanwhile
        InOrder order = inOrder(lectureUnitRepository, itemRepository, figureDescriptionRepository);
        order.verify(itemRepository).deleteUneditedUnreviewedByLectureUnit(5L, 4L);
        order.verify(itemRepository).markMaterialChangedOfRemainingItems(eq(5L), eq(4L), any(ZonedDateTime.class));
        order.verify(lectureUnitRepository).replaceMaterial(eq(5L), eq(4L), eq("fp-2"), eq(UNIT_SLIDES), any(ZonedDateTime.class));
        order.verify(figureDescriptionRepository).deleteAllOfOtherMaterial(5L, 4L);
        verify(itemRepository, never()).deleteAllByLectureUnit(anyLong(), anyLong());
        verify(lectureUnitRepository, never()).updateBuildState(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void enqueue_findsTheChangeAgainWhenTheReplacementOfAChangedUnitFailedBeforeItsRecordWasUpdated() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-2");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false)));
        when(itemRepository.markMaterialChangedOfRemainingItems(eq(5L), eq(4L), any())).thenThrow(new IllegalStateException("database unavailable")).thenReturn(1);

        assertThatThrownBy(() -> service.enqueue(course, "lease")).isInstanceOf(IllegalStateException.class);
        // the record still names the earlier material, so the next build replaces the questions again before it records the new material
        verify(lectureUnitRepository, never()).replaceMaterial(anyLong(), anyLong(), any(), any(), any());
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(anyLong(), anyLong());
        service.enqueue(course, "lease");

        verify(itemRepository, times(2)).deleteUneditedUnreviewedByLectureUnit(5L, 4L);
        verify(itemRepository, times(2)).markMaterialChangedOfRemainingItems(eq(5L), eq(4L), any(ZonedDateTime.class));
        verify(lectureUnitRepository).replaceMaterial(eq(5L), eq(4L), eq("fp-2"), eq(UNIT_SLIDES), any(ZonedDateTime.class));
    }

    @Test
    void enqueue_replacesWhatIsLeftOfTheEarlierMaterialWhenAUnitGetsMaterialAgain() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-2");
        // the unit lost its material, which kept its edited questions; an edit reverted since then left an unedited question behind
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, null, false)));

        service.enqueue(course, "lease");

        InOrder order = inOrder(lectureUnitRepository, itemRepository);
        order.verify(itemRepository).deleteUneditedUnreviewedByLectureUnit(5L, 4L);
        order.verify(itemRepository).markMaterialChangedOfRemainingItems(eq(5L), eq(4L), any(ZonedDateTime.class));
        order.verify(lectureUnitRepository).replaceMaterial(eq(5L), eq(4L), eq("fp-2"), eq(UNIT_SLIDES), any(ZonedDateTime.class));
        verify(lectureUnitRepository, never()).updateBuildState(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void enqueue_removesRetainedQuestionsWhenTheirUnitLosesItsLastCompetencyLink() {
        HyperionQuizQuestionPoolBuildService service = service();
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency(9L)));
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false)));
        when(itemRepository.findCompetenciesOfItemsByCourseId(5L)).thenReturn(List.of(new QuizQuestionPoolItemUnitCompetencyDTO(7L, 4L, 9L)));

        service.enqueue(course, "lease");

        verify(itemRepository).deleteAllByIdIn(List.of(7L));
    }

    @Test
    void enqueue_deletesTheUneditedItemsOfAUnitThatLostItsMaterial() {
        when(materialService.findLinkedUnitIds(List.of(9L))).thenReturn(Map.of(9L, Set.of(4L)));
        HyperionQuizQuestionPoolBuildService service = service();
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency(9L)));
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false), poolUnit(6L, "fp-1", true), poolUnit(7L, null, false)));

        int created = service.enqueue(course, "lease");

        assertThat(created).isZero();
        // the questions an instructor edited are kept and marked as edited before the change
        InOrder order = inOrder(lectureUnitRepository, itemRepository, figureDescriptionRepository);
        order.verify(itemRepository).deleteUneditedUnreviewedByLectureUnit(5L, 4L);
        order.verify(itemRepository).markMaterialChangedOfRemainingItems(eq(5L), eq(4L), any(ZonedDateTime.class));
        order.verify(lectureUnitRepository).replaceMaterial(eq(5L), eq(4L), isNull(), isNull(), any(ZonedDateTime.class));
        order.verify(figureDescriptionRepository).deleteAllOfOtherMaterial(5L, 4L);
        verify(itemRepository, never()).deleteAllByLectureUnit(anyLong(), anyLong());
        verify(lectureUnitRepository, never()).replaceMaterial(eq(5L), eq(6L), any(), any(), any());
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(5L, 6L);
        verify(itemRepository, never()).deleteUneditedUnreviewedByLectureUnit(5L, 6L);
        verify(itemRepository, never()).deleteUneditedUnreviewedByLectureUnit(5L, 7L);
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
        when(materialService.slideCount(includedUnit)).thenReturn(new SlideCount(UNIT_SLIDES, "fp-1"));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 10, false, 10, 1, 4, 0, 100, 0, false, false, false));
        QuizQuestionPoolLectureUnit excluded = poolUnit(4L, "fp-1", true);
        QuizQuestionPoolLectureUnit included = poolUnit(6L, "fp-1", false);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(excluded, included));

        service.enqueue(course, "lease");

        ArgumentCaptor<Collection<QuizQuestionPoolLectureUnit>> inserted = ArgumentCaptor.captor();
        verify(lectureUnitRepository).saveAll(inserted.capture());
        assertThat(inserted.getValue()).isEmpty();
        verify(lectureUnitRepository, never()).save(any(QuizQuestionPoolLectureUnit.class));
        verify(lectureUnitRepository, never()).updateExcluded(anyLong(), anyLong(), anyBoolean(), any());
        verify(lectureUnitRepository, never()).updateBuildState(eq(5L), eq(4L), any(), any(), any());
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(6L), eq("fp-1"), eq(UNIT_SLIDES), any(ZonedDateTime.class));
        verify(materialService, never()).slideCount(excludedUnit);
    }

    @Test
    void enqueue_deletesTheQuestionsWhoseCompetenciesAreNoLongerLinkedToTheirUnitBeforeItCountsTheCells() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false, UNIT_SLIDES)));
        // the unit moved from competency 8 to 9: item 7 assesses only 8, item 8 assesses 9, item 9 both
        when(itemRepository.findCompetenciesOfItemsByCourseId(5L))
                .thenReturn(List.of(new QuizQuestionPoolItemUnitCompetencyDTO(7L, 4L, 8L), new QuizQuestionPoolItemUnitCompetencyDTO(8L, 4L, 9L),
                        new QuizQuestionPoolItemUnitCompetencyDTO(9L, 4L, 8L), new QuizQuestionPoolItemUnitCompetencyDTO(9L, 4L, 9L)));

        service.enqueue(course, "lease");

        InOrder order = inOrder(itemRepository);
        order.verify(itemRepository).deleteAllByIdIn(List.of(7L));
        order.verify(itemRepository).countByCellForCourse(5L);
    }

    @Test
    void enqueue_leavesAnUnchangedUnitAloneAndKeepsItsSlides() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false, 20)));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List.of(cellOfUnitFour(24, 23)));

        int created = service.enqueue(course, "lease");

        // the stored 20 slides plan 24 questions, which the cell holds, although the material would count UNIT_SLIDES now
        assertThat(created).isZero();
        verify(materialService, never()).slideCount(any());
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(4L), eq("fp-1"), eq(20), any(ZonedDateTime.class));
        verify(itemRepository, never()).deleteUneditedUnreviewedByLectureUnit(anyLong(), anyLong());
        verify(itemRepository, never()).markMaterialChangedOfRemainingItems(anyLong(), anyLong(), any());
        verify(lectureUnitRepository, never()).replaceMaterial(anyLong(), anyLong(), any(), any(), any());
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(anyLong(), anyLong());
    }

    @Test
    void enqueue_bringsAFingerprintOfAnEarlierVersionToTheCurrentFormWithoutReplacingQuestionsWhileTheSourcesAreUnchanged() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-current");
        when(materialService.isEarlierFingerprint("fp-earlier", "fp-current")).thenReturn(true);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-earlier", false, 20)));

        service.enqueue(course, "lease");

        verify(itemRepository, never()).deleteUneditedUnreviewedByLectureUnit(anyLong(), anyLong());
        verify(itemRepository, never()).markMaterialChangedOfRemainingItems(anyLong(), anyLong(), any());
        verify(lectureUnitRepository, never()).replaceMaterial(anyLong(), anyLong(), any(), any(), any());
        verify(figureDescriptionRepository, never()).deleteAllOfOtherMaterial(anyLong(), anyLong());
        // the 20 slides were counted under the earlier fingerprint, so the slides are counted again from the material the current one names
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(4L), eq("fp-current"), eq(UNIT_SLIDES), any(ZonedDateTime.class));
    }

    @Test
    void enqueue_countsTheSlidesOfAnUnchangedUnitWhoseRecordHasNone() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false)));
        when(itemRepository.countByCellForCourse(5L)).thenReturn(List.of(cellOfUnitFour(UNIT_SLIDES, 15)));

        int created = service.enqueue(course, "lease");

        assertThat(created).isZero();
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(4L), eq("fp-1"), eq(UNIT_SLIDES), any(ZonedDateTime.class));
        verify(itemRepository, never()).deleteUneditedUnreviewedByLectureUnit(anyLong(), anyLong());
    }

    @Test
    void enqueue_countsTheSlidesOfAnUnchangedUnitAgainWhoseRecordHoldsZero() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        // the PDF could not be read when the unit was first counted, and its fingerprint has not changed since
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", false, 0)));

        int created = service.enqueue(course, "lease");

        assertThat(created).isEqualTo(UNIT_SLIDES);
        verify(materialService).slideCount(unit);
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(4L), eq("fp-1"), eq(UNIT_SLIDES), any(ZonedDateTime.class));
    }

    @Test
    void enqueue_plansWithButDoesNotStoreACountOfOtherMaterialThanTheRecordedFingerprintNames() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        TextUnit added = textUnit(6L);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency(9L)));
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.<LectureUnit>of(unit, added)));
        when(materialService.fingerprintOf(any(LectureUnit.class), any())).thenReturn("fp-slides");
        // the PDF of both units cannot be read for now, so the count falls back to their transcripts
        when(materialService.slideCount(any(LectureUnit.class))).thenReturn(new SlideCount(UNIT_SLIDES, "fp-transcript"));
        when(settingsService.getSettings(5L)).thenReturn(TEN_MEDIUM_SINGLE_CHOICE);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-slides", false)));

        int created = service.enqueue(course, "lease");

        assertThat(created).isEqualTo(2 * UNIT_SLIDES);
        verify(lectureUnitRepository).updateBuildState(eq(5L), eq(4L), eq("fp-slides"), isNull(), any(ZonedDateTime.class));
        ArgumentCaptor<Collection<QuizQuestionPoolLectureUnit>> inserted = ArgumentCaptor.captor();
        verify(lectureUnitRepository).saveAll(inserted.capture());
        assertThat(inserted.getValue()).singleElement().satisfies(poolUnit -> {
            assertThat(poolUnit.getFingerprint()).isEqualTo("fp-slides");
            assertThat(poolUnit.getSlideCount()).as("counted again by the next build").isNull();
        });
    }

    @Test
    void enqueue_dropsTheItemsOfAnExcludedUnitAndCreatesNoCells() {
        HyperionQuizQuestionPoolBuildService service = service();
        TextUnit unit = textUnit(4L);
        stubCompetencyWithUnit(9L, unit, "fp-1");
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(poolUnit(4L, "fp-1", true)));

        int created = service.enqueue(course, "lease");

        assertThat(created).isZero();
        verify(itemRepository).deleteAllByLectureUnit(5L, 4L);
        verify(itemRepository, never()).deleteUneditedUnreviewedByLectureUnit(anyLong(), anyLong());
    }

    @Test
    void competencyIdsOf_resolvesTheLabelsOfTheUnitsCompetenciesAndFallsBackToAllOfThem() {
        Competency parent = new Competency();
        parent.setId(9L);
        Competency child = new Competency();
        child.setId(12L);
        List<CourseCompetency> competencies = List.of(parent, child);

        assertThat(HyperionQuizQuestionPoolGenerationService.competencyIdsOf(List.of("C2"), competencies, 5L, 4L)).containsExactly(12L);
        assertThat(HyperionQuizQuestionPoolGenerationService.competencyIdsOf(List.of(" c1 ", "C2", "C2"), competencies, 5L, 4L)).containsExactly(9L, 12L);
        assertThat(HyperionQuizQuestionPoolGenerationService.competencyIdsOf(List.of("C3", "Recursion"), competencies, 5L, 4L)).containsExactly(9L, 12L);
        assertThat(HyperionQuizQuestionPoolGenerationService.competencyIdsOf(List.of(), competencies, 5L, 4L)).containsExactly(9L, 12L);
    }

    @Test
    void competencyBlock_labelsEveryCompetencyWithItsPositionLevelAndDescription() {
        Competency parent = new Competency();
        parent.setTitle("Object orientation");
        parent.setTaxonomy(CompetencyTaxonomy.APPLY);
        Competency child = new Competency();
        child.setTitle("Polymorphism");
        child.setDescription("<p><span style=\"color: rgb(0, 0, 0)\">Static and <strong>dynamic</strong> type</span></p>");

        assertThat(HyperionQuizQuestionPoolPreparationService.competencyBlock(List.of(parent, child))).isEqualTo("""
                [C1] Competency: Object orientation
                Intended cognitive level: APPLY

                [C2] Competency: Polymorphism
                Intended cognitive level: UNDERSTAND
                Static and dynamic type""");
    }

    @Test
    void withoutLetterLabels_removesLettersOnlyWhenEveryOptionCarriesTheNextOne() {
        assertThat(HyperionQuizQuestionPoolQuestionMapper.withoutLetterLabels(List.of("A) PUT", "B) POST", "c. PATCH", "(D) GET"))).containsExactly("PUT", "POST", "PATCH", "GET");
        assertThat(HyperionQuizQuestionPoolQuestionMapper.withoutLetterLabels(List.of("**A)** PUT", "**B)** POST"))).containsExactly("PUT", "POST");
        assertThat(HyperionQuizQuestionPoolQuestionMapper.withoutLetterLabels(List.of("A) PUT", "POST"))).containsExactly("A) PUT", "POST");
        assertThat(HyperionQuizQuestionPoolQuestionMapper.withoutLetterLabels(List.of("B) PUT", "A) POST"))).containsExactly("B) PUT", "A) POST");
        assertThat(HyperionQuizQuestionPoolQuestionMapper.withoutLetterLabels(List.of("A) ", "B) POST"))).containsExactly("A) ", "B) POST");
    }

    @Test
    void toQuestion_keepsArrayLiteralsWithDoubleBraces() {
        PoolQuestionOutput generated = new PoolQuestionOutput(null, "Ragged arrays", "What is `a[1].length` after\n```java\nint[][] a = {{2, 4}, {3}};\n```", 1,
                List.of(new PoolOptionOutput("1", true, "The second row `{3}` holds one element."), new PoolOptionOutput("2", false, null)), null, null, null, null);

        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(generated, QuizQuestionGenerationType.SINGLE_CHOICE)).hasValueSatisfying(mapped -> {
            assertThat(mapped.questionText()).contains("int[][] a = {{2, 4}, {3}};");
            assertThat(mapped.options().getFirst().explanation()).contains("`{3}`");
        });
    }

    @Test
    void toQuestion_fallsBackToTheRequestedTypeWhenTheModelOmitsIt() {
        HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput generated = new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput(null, "Loop count",
                "How often does the body run?", 1,
                List.of(new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("5 times", true, "The body runs once per value from 0 to 4."),
                        new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("4 times", false, " ")),
                "The condition is checked before every iteration.", null, null, null);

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

        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(
                new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput("single_choice", "T", "Q", null, options, null, null, null, null),
                QuizQuestionGenerationType.SINGLE_CHOICE)).hasValueSatisfying(mapped -> assertThat(mapped.type()).isEqualTo(QuizQuestionGenerationType.SINGLE_CHOICE));
        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(
                new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput("Multiple Choice", "T", "Q", null, options, null, null, null, null),
                QuizQuestionGenerationType.SINGLE_CHOICE)).hasValueSatisfying(mapped -> assertThat(mapped.type()).isEqualTo(QuizQuestionGenerationType.MULTIPLE_CHOICE));
        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(
                new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput("essay", "T", "Q", null, options, null, null, null, null), QuizQuestionGenerationType.SINGLE_CHOICE))
                .isEmpty();
        assertThat(HyperionQuizQuestionPoolQuestionMapper.toQuestion(
                new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput(null, "T", "Q", null, null, null, null, null, null), QuizQuestionGenerationType.SINGLE_CHOICE))
                .isEmpty();
    }

    @Test
    void toQuestion_rewritesParenthesisAndBracketMathAsDollarMath() {
        HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput generated = new HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput(null, "Dual",
                "Consider \\(\\max 5x_1\\) subject to\n\\[x_1 \\leq 4\\]\nand the code `f(\\(x\\))`.", 1,
                List.of(new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("\\(y_1 \\geq 5\\)", true, "Holds since \\(y_1 = 5\\)."),
                        new HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput("$y_1 \\leq 5$", false, null)),
                "Because \\(y_1 \\geq 5\\).", null, null, null);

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
        HyperionCourseSettings settings = new HyperionCourseSettings(false, 0, true, 60, 1, 3, 20, 50, 30, false, false, false);

        assertThat(HyperionQuizQuestionPoolGenerationService.correctOptionCounts(
                List.of(indexedItem(3L, 0, QuizQuestionGenerationType.MULTIPLE_CHOICE), indexedItem(4L, 1, QuizQuestionGenerationType.MULTIPLE_CHOICE)), settings))
                .isEqualTo("- question 1: exactly 1 of its 4 options correct, 3 wrong\n- question 2: exactly 2 of its 4 options correct, 2 wrong");
        assertThat(HyperionQuizQuestionPoolGenerationService.correctOptionCounts(List.of(item(3L, QuizQuestionGenerationType.SINGLE_CHOICE)), settings))
                .isEqualTo("- every question: exactly 1 correct option");
    }

    @Test
    void saveIfStillOwned_savesAnItemWhoseClaimHolds() {
        HyperionQuizQuestionPoolGenerationService service = generationService(mock(HyperionQuizQuestionPoolModelService.class));
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(3L);
        when(itemRepository.save(item)).thenReturn(item);

        assertThat(service.saveIfStillOwned(item)).isTrue();
    }

    @Test
    void saveIfStillOwned_discardsTheResultWhenAnotherNodeTookTheItem() {
        HyperionQuizQuestionPoolGenerationService service = generationService(mock(HyperionQuizQuestionPoolModelService.class));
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

        HyperionQuizQuestionPoolBuildService.BuildOutcome outcome = service.buildAndRelease(5L, 7L, 3L, leaseToken, null, Integer.MAX_VALUE);

        assertThat(outcome.stopReason()).isEqualTo(HyperionQuizQuestionPoolBuildService.StopReason.FAILED);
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

    /** The slides of the unit {@link #stubCompetencyWithUnit} stubs, which at ten questions per 10 slides fill two calls of eight. */
    private static final int UNIT_SLIDES = 16;

    private void stubCompetencyWithUnit(long competencyId, TextUnit unit, String fingerprint) {
        Competency competency = new Competency();
        competency.setId(competencyId);
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency));
        when(materialService.findGroundableUnits(List.of(competencyId))).thenReturn(Map.of(competencyId, List.of(unit)));
        lenient().when(materialService.fingerprintOf(eq(unit), any())).thenReturn(fingerprint);
        lenient().when(materialService.slideCount(unit)).thenReturn(new SlideCount(UNIT_SLIDES, fingerprint));
        when(settingsService.getSettings(5L)).thenReturn(new HyperionCourseSettings(false, 10, false, 10, 1, 4, 0, 100, 0, false, false, false));
    }

    /** Planned at ten single-choice questions per 10 slides, all of medium difficulty, without multiple-choice questions. */
    private static final HyperionCourseSettings TEN_MEDIUM_SINGLE_CHOICE = new HyperionCourseSettings(false, 10, false, 10, 1, 4, 0, 100, 0, false, false, false);

    /** The count of the medium single-choice cell of unit 4: how many items it holds and the highest index among them. */
    private static QuizQuestionPoolCellCountDTO cellOfUnitFour(int count, int highestIndex) {
        return new QuizQuestionPoolCellCountDTO(4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM, count,
                highestIndex);
    }

    private static Competency competency(long id) {
        Competency competency = new Competency();
        competency.setId(id);
        return competency;
    }

    /** Course 5 at the default settings without a competency, so that its build finds nothing to generate. */
    private void stubCourseWithoutMaterial() {
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
    }

    /** The record of build 3, which {@code buildAndRelease} finishes. */
    private QuizQuestionPoolBuild stubBuildRecord() {
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        when(buildRepository.findById(3L)).thenReturn(Optional.of(build));
        return build;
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

    private QuizQuestionPoolLectureUnit poolUnit(long lectureUnitId, String fingerprint, boolean excluded, int slides) {
        QuizQuestionPoolLectureUnit poolUnit = poolUnit(lectureUnitId, fingerprint, excluded);
        poolUnit.setSlideCount(slides);
        return poolUnit;
    }

    private static QuizQuestionPoolItem item(long id, QuizQuestionGenerationType type) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(id);
        item.setQuestionType(type);
        return item;
    }

    private QuizQuestionPoolItem pendingItemOfUnitFour;

    /** One pending multiple-choice item (index 1, so it asks for two correct options) of competency 9 and text unit 4, which a build generates once. */
    private void stubOneMultipleChoiceItemOfUnitFour() {
        stubUnitFour("Every recursion ends at a base case.");
        pendingItemOfUnitFour = pendingItem(1L, course);
        stubPendingItemsOfUnitFour(pendingItemOfUnitFour);
    }

    /** Course 5 at the default settings whose competency 9 links text unit 4 of the given text, with every claim of an item succeeding. */
    private void stubUnitFour(String text) {
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        Competency competency = competency(9L);
        competency.setTitle("Recursion");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.<CourseCompetency>of(competency));
        when(materialService.findLinkedUnitIds(Set.of(9L))).thenReturn(Map.of(9L, Set.of(4L)));
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Base cases");
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        when(materialService.numberedMaterial(unit)).thenReturn(material(HyperionQuizQuestionPoolMaterial.numberText(text)));
        when(materialService.maxMaterialCharacters()).thenReturn(60_000);
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());
        when(itemRepository.claim(anyLong(), any(), any(), any(), anyLong())).thenReturn(1);
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
    }

    /** Serves the given items as the pending multiple-choice items of unit 4, the only unit with pending items, once. */
    private void stubPendingItemsOfUnitFour(QuizQuestionPoolItem... items) {
        when(itemRepository.findPendingUnits(5L)).thenReturn(List.of(unitFour()), List.of());
        when(itemRepository.findAllOfUnitWithState(5L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionPoolItemState.PENDING))
                .thenReturn(List.of(items));
    }

    /** Generated multiple-choice items of unit 4 whose question marks two options correct, which a build judges once in one filter call. */
    private List<QuizQuestionPoolItem> stubGeneratedItemsOfUnitFour(int count) {
        stubOneMultipleChoiceItemOfUnitFour();
        when(itemRepository.findPendingUnits(5L)).thenReturn(List.of());
        when(filterService.getJudgeModel()).thenReturn("judge-x");
        List<QuizQuestionPoolItem> generated = new ArrayList<>();
        for (int id = 1; id <= count; id++) {
            QuizQuestionPoolItem item = pendingItem(id, course);
            item.setState(QuizQuestionPoolItemState.GENERATED);
            item.setGenerationAttempts(1);
            item.setQuestion(new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "Q" + id, "Which claims hold?",
                    List.of(new GeneratedQuizAnswerOptionDTO("One", true, null, "a"), new GeneratedQuizAnswerOptionDTO("Two", true, null, "b"),
                            new GeneratedQuizAnswerOptionDTO("Six", false, null, "c"), new GeneratedQuizAnswerOptionDTO("Ten", false, null, "d")),
                    null, "Because."));
            generated.add(item);
        }
        when(itemRepository.findAllByCourseIdAndState(5L, QuizQuestionPoolItemState.GENERATED, PageRequest.of(0, 1))).thenReturn(List.of(generated.getFirst()), List.of());
        when(itemRepository.findAllOfUnitWithState(5L, 4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionPoolItemState.GENERATED))
                .thenReturn(generated);
        return generated;
    }

    /** Unit 4 with pending multiple-choice items, the only unit of lecture 1. */
    private static QuizQuestionPoolPendingUnitDTO unitFour() {
        return new QuizQuestionPoolPendingUnitDTO(4L, QuizQuestionGenerationLanguage.EN, QuizQuestionGenerationType.MULTIPLE_CHOICE, 1L, null, 0);
    }

    private static QuizQuestionPoolItem indexedItem(long id, int itemIndex, QuizQuestionGenerationType type) {
        QuizQuestionPoolItem item = item(id, type);
        item.setItemIndex(itemIndex);
        return item;
    }

    private static QuizQuestionPoolItem pendingItem(long id, Course course) {
        QuizQuestionPoolItem item = item(id, QuizQuestionGenerationType.MULTIPLE_CHOICE);
        item.setCourse(course);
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

    /** The given lines as the build reads them, with the fingerprint the records of these tests name. */
    private static NumberedMaterial material(List<MaterialLine> lines) {
        return new NumberedMaterial(lines, "fp-1");
    }

    /** A generator answer of the given text. */
    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    /** A generator answer of the given questions. */
    private static ChatResponse answerWith(String... questions) {
        return response("{ \"questions\": [" + String.join(",", questions) + "] }");
    }

    /** Answers every generation call with the given questions; returns the prompts of the calls. */
    private List<Prompt> answerEveryCallWith(String... questions) {
        List<Prompt> prompts = new ArrayList<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompts.add(invocation.getArgument(0));
            return answerWith(questions);
        });
        return prompts;
    }

    /**
     * Returns how long the local provider keeps the entry of the key before it expires it.
     */
    private static <K> Duration remainingLifetime(LocalMap<K, ?> map, K key) {
        @SuppressWarnings("unchecked")
        Map<K, Long> deadlines = (Map<K, Long>) ReflectionTestUtils.getField(map, "expiryDeadlines");
        assertThat(deadlines).containsKey(key);
        return Duration.ofNanos(deadlines.get(key) - System.nanoTime());
    }

    private HyperionQuizQuestionPoolBuildService service() {
        var models = new HyperionQuizQuestionPoolModelService(mock(LlmClientService.class), new HyperionPromptTemplateService(), "", "");
        return service(models);
    }

    private HyperionQuizQuestionPoolBuildService serviceWithChatClient() {
        LlmClientService llmClientService = mock(LlmClientService.class);
        lenient().when(llmClientService.chatClient("generator")).thenReturn(ChatClient.create(chatModel));
        lenient().when(llmClientService.structuredOutputOptions(eq("generator"), anyString())).thenAnswer(_ -> ChatOptions.builder());
        lenient().when(llmClientService.preset("generator")).thenReturn(LlmTestCatalog.preset("logos", "generator-x", Api.RESPONSES));
        var models = new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "generator", "judge");
        return service(models);
    }

    /** The build service under test with its generation and filter steps, all of them on the mocks of this test and the given models. */
    private HyperionQuizQuestionPoolBuildService service(HyperionQuizQuestionPoolModelService models) {
        HyperionQuizQuestionPoolGenerationService generationService = generationService(models);
        var filterStepService = new HyperionQuizQuestionPoolFilterStepService(filterService, materialService, generationService, itemRepository);
        return new HyperionQuizQuestionPoolBuildService(models, planService(), preparationService(), generationService, filterStepService, itemRepository, settingsService,
                courseRepository, buildRepository, distributedDataProvider, generationBatchSize, 30, (int) LEASE_DURATION.toMinutes());
    }

    private HyperionQuizQuestionPoolGenerationService generationService(HyperionQuizQuestionPoolModelService models) {
        return new HyperionQuizQuestionPoolGenerationService(models, new HyperionPromptTemplateService(), materialService, llmTokenUsageService, itemRepository,
                generationBatchSize);
    }
}

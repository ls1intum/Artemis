package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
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
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolBuildDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolBuildStartDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCompetencyDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolProgressDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolStateCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolTestedLinesDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

class HyperionQuizQuestionPoolServiceTest {

    @Mock
    private HyperionQuizQuestionPoolBuildService buildService;

    @Mock
    private HyperionQuizQuestionPoolTaskService taskService;

    @Mock
    private QuizQuestionPoolItemRepository itemRepository;

    @Mock
    private HyperionCourseSettingsService settingsService;

    @Mock
    private CourseCompetencyApi courseCompetencyApi;

    @Mock
    private LectureUnitApi lectureUnitApi;

    @Mock
    private QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    @Mock
    private QuizQuestionPoolBuildRepository buildRepository;

    @Mock
    private HyperionQuizQuestionPoolMaterialService materialService;

    @Mock
    private CourseTestRepository courseRepository;

    @Mock
    private HyperionQuizQuestionPoolModelService modelService;

    @Mock
    private HyperionQuizQuestionPoolSelectionService selectionService;

    @Mock
    private DistributedDataProvider distributedDataProvider;

    private LocalMap<String, List<Long>> overnightQueue;

    private HyperionQuizQuestionPoolService service;

    private AutoCloseable mocks;

    private Course course;

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        when(modelService.isConfigured()).thenReturn(true);
        overnightQueue = new LocalMap<>();
        when(distributedDataProvider.<String, List<Long>>getExpiringMap(eq(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE), any())).thenReturn(overnightQueue);
        service = new HyperionQuizQuestionPoolService(buildService, taskService, itemRepository, settingsService, Optional.of(courseCompetencyApi), Optional.of(lectureUnitApi),
                lectureUnitRepository, buildRepository, materialService, courseRepository, modelService, selectionService, distributedDataProvider, "0 0 22 * * *");
        course = new Course();
        course.setId(5L);
        lenient().when(buildRepository.findAllByCourseIdNewestFirst(eq(5L), any())).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void updateLectureUnitRelevance_deletesTheQuestionsOfAnExcludedUnitBeforeItStoresTheExclusion() {
        Lecture lecture = new Lecture();
        lecture.setCourse(course);
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setLecture(lecture);
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(lectureUnitRepository.updateExcluded(eq(5L), eq(4L), eq(true), any())).thenReturn(1);

        service.updateLectureUnitRelevance(5L, 4L, true);

        // should storing the exclusion fail, the unit stays included with its questions gone, rather than excluded with its questions in use
        InOrder order = inOrder(itemRepository, lectureUnitRepository);
        order.verify(itemRepository).deleteAllByLectureUnit(5L, 4L);
        order.verify(lectureUnitRepository).updateExcluded(eq(5L), eq(4L), eq(true), any());
    }

    @Test
    void startBuild_enqueuesRecordsAndDispatchesWhenTheLeaseIsFree() {
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(buildService.enqueue(course, "lease")).thenReturn(12);
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        when(buildService.recordStart(course, QuizQuestionPoolBuildTrigger.MANUAL, 12)).thenReturn(build);

        QuizQuestionPoolBuildStartDTO result = service.startBuild(course, 7L);

        assertThat(result).isEqualTo(new QuizQuestionPoolBuildStartDTO(true, 12));
        verify(taskService).runBuildAsync(5L, 7L, 3L, "lease");
    }

    @Test
    void startBuild_isRefusedWithoutAConfiguredModel() {
        when(modelService.isConfigured()).thenReturn(false);

        assertThatThrownBy(() -> service.startBuild(course, 7L)).isInstanceOf(ServiceUnavailableAlertException.class).hasMessageContaining("no LLM presets assigned");
        verify(buildService, never()).tryStart(anyLong());
        verify(buildService, never()).enqueue(eq(course), any());
    }

    @Test
    void startBuild_reportsAConflictWhenABuildIsRunning() {
        when(buildService.tryStart(5L)).thenReturn(null);

        QuizQuestionPoolBuildStartDTO result = service.startBuild(course, 7L);

        assertThat(result).isEqualTo(new QuizQuestionPoolBuildStartDTO(false, 0));
        verify(buildService, never()).enqueue(eq(course), any());
        verify(taskService, never()).runBuildAsync(eq(5L), eq(7L), anyLong(), any());
    }

    @Test
    void startBuild_freesTheSlotWhenDispatchFails() {
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(buildService.enqueue(course, "lease")).thenReturn(12);
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        when(buildService.recordStart(course, QuizQuestionPoolBuildTrigger.MANUAL, 12)).thenReturn(build);
        TaskRejectedException rejected = new TaskRejectedException("executor queue full");
        doThrow(rejected).when(taskService).runBuildAsync(5L, 7L, 3L, "lease");

        assertThatThrownBy(() -> service.startBuild(course, 7L)).isSameAs(rejected);

        verify(buildService).recordDispatchFailure(3L);
        verify(buildService).release(5L, "lease");
    }

    @Test
    void startBuild_freesTheSlotAndKeepsTheDispatchFailureWhenRecordingItFails() {
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(buildService.enqueue(course, "lease")).thenReturn(12);
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        when(buildService.recordStart(course, QuizQuestionPoolBuildTrigger.MANUAL, 12)).thenReturn(build);
        TaskRejectedException rejected = new TaskRejectedException("executor queue full");
        doThrow(rejected).when(taskService).runBuildAsync(5L, 7L, 3L, "lease");
        IllegalStateException recordFailure = new IllegalStateException("database unavailable");
        doThrow(recordFailure).when(buildService).recordDispatchFailure(3L);

        assertThatThrownBy(() -> service.startBuild(course, 7L)).isSameAs(rejected).hasSuppressedException(recordFailure);

        verify(buildService).release(5L, "lease");
    }

    @Test
    void startBuild_freesTheSlotWhenEnqueuingFails() {
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(buildService.enqueue(course, "lease")).thenThrow(new IllegalStateException("no competencies"));

        assertThatThrownBy(() -> service.startBuild(course, 7L)).isInstanceOf(IllegalStateException.class);

        verify(buildService).release(5L, "lease");
        verify(taskService, never()).runBuildAsync(eq(5L), eq(7L), anyLong(), any());
    }

    @Test
    void getProgress_aggregatesTheStateCountsWithoutTheGivenUpItems() {
        when(buildService.isRunning(5L)).thenReturn(true);
        when(itemRepository.countByStateForCourse(5L)).thenReturn(List.of(new QuizQuestionPoolStateCountDTO(QuizQuestionPoolItemState.PENDING, null, 3),
                new QuizQuestionPoolStateCountDTO(QuizQuestionPoolItemState.GENERATING, null, 1), new QuizQuestionPoolStateCountDTO(QuizQuestionPoolItemState.GENERATED, null, 2),
                new QuizQuestionPoolStateCountDTO(QuizQuestionPoolItemState.FILTERED, true, 8), new QuizQuestionPoolStateCountDTO(QuizQuestionPoolItemState.FILTERED, false, 2),
                new QuizQuestionPoolStateCountDTO(QuizQuestionPoolItemState.FAILED_FILTER, null, 1),
                // a given-up item keeps the verdict of its last question, which counts neither as accepted nor as rejected
                new QuizQuestionPoolStateCountDTO(QuizQuestionPoolItemState.ABANDONED, false, 3)));

        ZonedDateTime before = ZonedDateTime.now();
        QuizQuestionPoolProgressDTO progress = service.getProgress(5L);

        assertThat(progress).usingRecursiveComparison().ignoringFields("nextOvernightBuild")
                .isEqualTo(new QuizQuestionPoolProgressDTO(true, 17, 4, 2, 10, 8, 2, 1, 9, 3, null, true, null, null));
        assertThat(progress.accepted() + progress.toRetry()).as("the accepted and the retried items add up to the planned ones").isEqualTo(progress.total());
        assertThat(progress.nextOvernightBuild()).as("the next 22:00 after now").isAfter(before).isBeforeOrEqualTo(before.plusDays(1))
                .satisfies(next -> assertThat(next.toLocalTime()).isEqualTo(LocalTime.of(22, 0)));
    }

    @Test
    void getProgress_tellsHowManyCoursesWaitBeforeTheCourseInTheRunningOvernightRun() {
        when(itemRepository.countByStateForCourse(anyLong())).thenReturn(List.of());
        overnightQueue.put(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY, new ArrayList<>(List.of(8L, 5L, 9L)));

        assertThat(service.getProgress(5L).overnightCoursesAhead()).isEqualTo(1);
        assertThat(service.getProgress(8L).overnightCoursesAhead()).isZero();
        assertThat(service.getProgress(7L).overnightCoursesAhead()).as("a course that does not wait").isNull();

        overnightQueue.remove(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY);
        assertThat(service.getProgress(5L).overnightCoursesAhead()).as("no overnight run lasts").isNull();
    }

    @Test
    void getProgress_namesNoNextOvernightBuildWhileTheScheduleIsDisabled() {
        when(itemRepository.countByStateForCourse(5L)).thenReturn(List.of());
        HyperionQuizQuestionPoolService unscheduled = new HyperionQuizQuestionPoolService(buildService, taskService, itemRepository, settingsService,
                Optional.of(courseCompetencyApi), Optional.of(lectureUnitApi), lectureUnitRepository, buildRepository, materialService, courseRepository, modelService,
                selectionService, distributedDataProvider, "-");

        assertThat(unscheduled.getProgress(5L).nextOvernightBuild()).isNull();
    }

    @Test
    void cancelBuild_throwsConflictWithoutARunningBuild() {
        when(buildService.requestCancel(5L)).thenReturn(false);

        assertThatThrownBy(() -> service.cancelBuild(5L)).isInstanceOf(ConflictException.class);
    }

    @Test
    void cancelBuild_asksTheRunningBuildToStop() {
        when(buildService.requestCancel(5L)).thenReturn(true);

        service.cancelBuild(5L);

        verify(buildService).requestCancel(5L);
    }

    @Test
    void selectQuestions_mapsTheDrawnItemsWithTheirNames() {
        Competency competency = new Competency();
        competency.setId(9L);
        competency.setTitle("Arrays");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency));
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Arrays in Java");
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of(unit));
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(11L);
        item.setCourse(course);
        item.setLectureUnitId(4L);
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(QuizQuestionGenerationType.SINGLE_CHOICE);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setAccepted(true);
        QuizQuestionPoolSelectionRequestDTO request = new QuizQuestionPoolSelectionRequestDTO(List.of(9L, 10L), null, 3, null, null);
        when(selectionService.select(5L, request)).thenReturn(new HyperionQuizQuestionPoolSelectionService.Selection(List.of(item), List.of(10L)));
        when(itemRepository.findCompetencyIdsPerItem(List.of(11L))).thenReturn(Map.of(11L, Set.of(9L)));
        when(settingsService.getSettings(5L)).thenReturn(HyperionCourseSettings.defaultSettings());

        QuizQuestionPoolSelectionDTO selection = service.selectQuestions(5L, request);

        assertThat(selection.requested()).isEqualTo(3);
        assertThat(selection.competencyIdsWithoutQuestions()).containsExactly(10L);
        assertThat(selection.questions()).singleElement().satisfies(question -> {
            assertThat(question.id()).isEqualTo(11L);
            assertThat(question.competencies()).containsExactly(new QuizQuestionPoolCompetencyDTO(9L, "Arrays"));
            assertThat(question.lectureUnitName()).isEqualTo("Arrays in Java");
        });
    }

    @Test
    void selectQuestions_leavesOutTheExplanationsUnlessTheCourseShowsThemToStudents() {
        QuizQuestionPoolItem item = item(11L);
        // the expected question is kept apart from the item, so that a selection that replaced the item's question would not change what the test expects
        GeneratedQuizQuestionDTO original = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "Arrays", "What does new int[3] hold?",
                List.of(new GeneratedQuizAnswerOptionDTO("Three zeros", true, "Think of defaults", "int elements start at 0."),
                        new GeneratedQuizAnswerOptionDTO("Three nulls", false, null, "Only object arrays start with null.")),
                null, "Arrays of a primitive type start with its default value.");
        item.setQuestion(original);
        QuizQuestionPoolSelectionRequestDTO request = new QuizQuestionPoolSelectionRequestDTO(List.of(9L), null, 1, null, null);
        when(selectionService.select(5L, request)).thenReturn(new HyperionQuizQuestionPoolSelectionService.Selection(List.of(item), List.of()));
        HyperionCourseSettings hidden = HyperionCourseSettings.defaultSettings();
        HyperionCourseSettings shown = new HyperionCourseSettings(hidden.poolGenerationEnabled(), hidden.singleChoiceQuestionsPerTenSlides(), hidden.multipleChoiceEnabled(),
                hidden.multipleChoiceQuestionsPerTenSlides(), hidden.multipleChoiceMinCorrectOptions(), hidden.multipleChoiceMaxCorrectOptions(), hidden.easyPercent(),
                hidden.mediumPercent(), hidden.hardPercent(), true, false, false);
        when(settingsService.getSettings(5L)).thenReturn(hidden, shown);

        GeneratedQuizQuestionDTO withoutExplanations = service.selectQuestions(5L, request).questions().getFirst().question();
        GeneratedQuizQuestionDTO withExplanations = service.selectQuestions(5L, request).questions().getFirst().question();

        assertThat(withoutExplanations.explanation()).isNull();
        assertThat(withoutExplanations.options()).extracting(GeneratedQuizAnswerOptionDTO::explanation).containsOnlyNulls();
        assertThat(withoutExplanations.options()).extracting(GeneratedQuizAnswerOptionDTO::text, GeneratedQuizAnswerOptionDTO::correct, GeneratedQuizAnswerOptionDTO::hint)
                .containsExactly(tuple("Three zeros", true, "Think of defaults"), tuple("Three nulls", false, null));
        assertThat(withExplanations).isEqualTo(original);
        assertThat(item.getQuestion()).isEqualTo(original);
    }

    @Test
    void getProgress_carriesTheLastBuild() {
        when(buildService.isRunning(5L)).thenReturn(false);
        when(itemRepository.countByStateForCourse(5L)).thenReturn(List.of());
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(3L);
        build.setCourse(course);
        build.setTrigger(QuizQuestionPoolBuildTrigger.SCHEDULED);
        build.setEnqueued(12);
        build.setGenerated(12);
        build.setJudged(12);
        build.setAccepted(9);
        build.setRejected(3);
        when(buildRepository.findAllByCourseIdNewestFirst(eq(5L), any())).thenReturn(List.of(build));

        QuizQuestionPoolProgressDTO progress = service.getProgress(5L);

        assertThat(progress.lastBuild()).isEqualTo(QuizQuestionPoolBuildDTO.of(build));
        assertThat(progress.lastBuild().trigger()).isEqualTo(QuizQuestionPoolBuildTrigger.SCHEDULED);
        assertThat(progress.lastBuild().accepted()).isEqualTo(9);
    }

    @Test
    void getLectureUnits_listsTheUnitsOfEachCompetencyWithQuestionCountsAndExclusion() {
        stubCompetencyArrays();
        TextUnit unit = unitOfCourse(4L, "Arrays in Java", 5L);
        TextUnit other = unitOfCourse(6L, "Arrays, continued", 5L);
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.of(unit, other)));
        QuizQuestionPoolLectureUnit record = new QuizQuestionPoolLectureUnit();
        record.setLectureUnitId(6L);
        record.setExcluded(true);
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(List.of(record));
        when(itemRepository.countByLectureUnitForCourse(5L)).thenReturn(List.of(new QuizQuestionPoolLectureUnitCountDTO(4L, 12L)));

        List<QuizQuestionPoolLectureUnitDTO> units = service.getLectureUnits(5L);

        assertThat(units).hasSize(2);
        assertThat(units.getFirst()).isEqualTo(new QuizQuestionPoolLectureUnitDTO(9L, "Arrays", 4L, "Arrays in Java", "Lecture 1", false, 12, null, null));
        assertThat(units.get(1)).isEqualTo(new QuizQuestionPoolLectureUnitDTO(9L, "Arrays", 6L, "Arrays, continued", "Lecture 1", true, 0, null, null));
    }

    @Test
    void getLectureUnits_countsTheSlidePagesThatTheQuestionsForUseTestOfEveryCountedSlideUnit() {
        stubCompetencyArrays();
        TextUnit slides = unitOfCourse(4L, "Arrays in Java", 5L);
        TextUnit text = unitOfCourse(6L, "Arrays, continued", 5L);
        TextUnit slidesWithoutQuestions = unitOfCourse(8L, "Arrays, revisited", 5L);
        TextUnit notBuilt = unitOfCourse(10L, "Arrays, at last", 5L);
        when(materialService.findGroundableUnits(List.of(9L))).thenReturn(Map.of(9L, List.of(slides, text, slidesWithoutQuestions, notBuilt)));
        List<QuizQuestionPoolLectureUnit> records = List.of(countedRecord(4L, List.of(1, 2, 3, 5, 6)), countedRecord(6L, null), countedRecord(8L, List.of(1, 2, 3)));
        when(lectureUnitRepository.findAllByCourseId(5L)).thenReturn(records);
        // page 4 of unit 4 holds nothing to test, so a question naming a line on it does not count; one naming the description of the figure on
        // page 5 tests page 5
        when(itemRepository.findTestedLinesOfItemsForUseByCourseId(5L))
                .thenReturn(List.of(new QuizQuestionPoolTestedLinesDTO(4L, List.of("p1.2", "p3.1")), new QuizQuestionPoolTestedLinesDTO(4L, List.of("p3.4", "p4.1")),
                        new QuizQuestionPoolTestedLinesDTO(4L, List.of()), new QuizQuestionPoolTestedLinesDTO(4L, List.of("p5.i1")),
                        new QuizQuestionPoolTestedLinesDTO(6L, List.of("l2")), new QuizQuestionPoolTestedLinesDTO(10L, List.of("p2.1"))));

        List<QuizQuestionPoolLectureUnitDTO> units = service.getLectureUnits(5L);

        assertThat(units)
                .extracting(QuizQuestionPoolLectureUnitDTO::lectureUnitId, QuizQuestionPoolLectureUnitDTO::slidesWithQuestions, QuizQuestionPoolLectureUnitDTO::testableSlides)
                .containsExactly(tuple(4L, 3, 5), tuple(6L, null, null), tuple(8L, 0, 3), tuple(10L, null, null));
    }

    /** The record of a lecture unit whose material a build counted: the given testable slide pages, {@code null} for a text. */
    private static QuizQuestionPoolLectureUnit countedRecord(long lectureUnitId, @Nullable List<Integer> testablePages) {
        QuizQuestionPoolLectureUnit record = mock(QuizQuestionPoolLectureUnit.class);
        when(record.getLectureUnitId()).thenReturn(lectureUnitId);
        when(record.getTestablePages()).thenReturn(testablePages);
        return record;
    }

    @Test
    void updateLectureUnitRelevance_excludesTheUnitAndDropsItsItems() {
        stubUnit4OfCourse(5L);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);
        when(buildService.tryStart(5L)).thenReturn("lease");

        service.updateLectureUnitRelevance(5L, 4L, true);

        verify(lectureUnitRepository).save(any(QuizQuestionPoolLectureUnit.class));
        verify(itemRepository).deleteAllByLectureUnit(5L, 4L);
        verify(buildService).release(5L, "lease");
    }

    @Test
    void updateLectureUnitRelevance_refusesToExcludeOrIncludeWhileABuildRuns() {
        stubUnit4OfCourse(5L);
        when(buildService.tryStart(5L)).thenReturn(null);
        when(courseRepository.findByIdElseThrow(5L)).thenReturn(course);

        assertThatThrownBy(() -> service.updateLectureUnitRelevance(5L, 4L, true)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.updateLectureUnitRelevance(5L, 4L, false)).isInstanceOf(ConflictException.class);

        verify(itemRepository, never()).deleteAllByLectureUnit(anyLong(), anyLong());
        verify(lectureUnitRepository, never()).updateExcluded(anyLong(), anyLong(), anyBoolean(), any(ZonedDateTime.class));
        verify(lectureUnitRepository, never()).save(any(QuizQuestionPoolLectureUnit.class));
    }

    @Test
    void updateLectureUnitRelevance_includesTheUnitAgainWhileHoldingTheBuildLease() {
        stubUnit4OfCourse(5L);
        when(buildService.tryStart(5L)).thenReturn("lease");

        service.updateLectureUnitRelevance(5L, 4L, false);

        verify(lectureUnitRepository).updateExcluded(eq(5L), eq(4L), eq(false), any(ZonedDateTime.class));
        verify(lectureUnitRepository, never()).save(any(QuizQuestionPoolLectureUnit.class));
        verify(itemRepository, never()).deleteAllByLectureUnit(anyLong(), anyLong());
        verify(buildService).release(5L, "lease");
    }

    @Test
    void updateLectureUnitRelevance_changesOnlyTheExclusionOfAnExistingRecord() {
        TextUnit unit = unitOfCourse(4L, "Arrays in Java", 5L);
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(lectureUnitRepository.updateExcluded(eq(5L), eq(4L), eq(true), any(ZonedDateTime.class))).thenReturn(1);

        service.updateLectureUnitRelevance(5L, 4L, true);

        verify(lectureUnitRepository, never()).save(any(QuizQuestionPoolLectureUnit.class));
        verify(itemRepository).deleteAllByLectureUnit(5L, 4L);
    }

    @Test
    void updateLectureUnitRelevance_rejectsAUnitOfAnotherCourse() {
        TextUnit unit = unitOfCourse(4L, "Arrays in Java", 6L);
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unit));

        assertThatThrownBy(() -> service.updateLectureUnitRelevance(5L, 4L, true)).isInstanceOf(EntityNotFoundException.class);

        verify(lectureUnitRepository, never()).save(any(QuizQuestionPoolLectureUnit.class));
    }

    private static TextUnit unitOfCourse(long unitId, String name, long courseId) {
        Course owner = new Course();
        owner.setId(courseId);
        Lecture lecture = new Lecture();
        lecture.setTitle("Lecture 1");
        lecture.setCourse(owner);
        TextUnit unit = new TextUnit();
        unit.setId(unitId);
        unit.setName(name);
        unit.setContent("content");
        unit.setLecture(lecture);
        return unit;
    }

    @Test
    void getItems_mapsItemsWithTheirCompetencyTitlesAndLectureUnitNames() {
        Competency competency = new Competency();
        competency.setId(9L);
        competency.setTitle("Arrays");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency));
        TextUnit unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Arrays in Java");
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of(unit));
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(1L);
        item.setCourse(course);
        item.setLectureUnitId(4L);
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(QuizQuestionGenerationType.SINGLE_CHOICE);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setUpdatedAt(ZonedDateTime.now());
        when(itemRepository.findPoolPageForCourse(5L, List.of(9L, 11L), List.of(4L), PageRequest.of(0, 100))).thenReturn(new PageImpl<>(List.of(item), PageRequest.of(0, 100), 1));
        when(itemRepository.findCompetencyIdsPerItem(List.of(1L))).thenReturn(Map.of(1L, Set.of(9L, 10L)));
        when(itemRepository.findPoolCompetencyIdsForCourse(5L)).thenReturn(List.of(9L, 10L));

        QuizQuestionPoolPageDTO page = service.getItems(5L, List.of(9L, 11L), List.of(4L), 0, 100);

        assertThat(page.totalCount()).isEqualTo(1);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().getFirst().competencies()).containsExactlyInAnyOrder(new QuizQuestionPoolCompetencyDTO(9L, "Arrays"), new QuizQuestionPoolCompetencyDTO(10L, null));
        assertThat(page.items().getFirst().lectureUnitId()).isEqualTo(4L);
        assertThat(page.items().getFirst().lectureUnitName()).isEqualTo("Arrays in Java");
        assertThat(page.items().getFirst().reviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
        assertThat(page.competencies()).containsExactly(new QuizQuestionPoolCompetencyDTO(9L, "Arrays"), new QuizQuestionPoolCompetencyDTO(10L, null));
    }

    @Test
    void getItems_marksTheQuestionsThatTestTheDescriptionOfAFigure() {
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(itemRepository.findPoolCompetencyIdsForCourse(5L)).thenReturn(List.of());
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of());
        List<QuizQuestionPoolItem> items = new ArrayList<>();
        for (List<String> testedLines : Arrays.asList(List.of("p3.1", "p11.i1"), List.of("p3.1", "p3.t1"), null)) {
            QuizQuestionPoolItem item = item(items.size() + 1L);
            item.setTestedLines(testedLines);
            items.add(item);
        }
        when(itemRepository.findPoolPageForCourse(5L, List.of(), List.of(), PageRequest.of(0, 100))).thenReturn(new PageImpl<>(items, PageRequest.of(0, 100), 3));

        QuizQuestionPoolPageDTO page = service.getItems(5L, List.of(), List.of(), 0, 100);

        assertThat(page.items()).extracting(QuizQuestionPoolItemDTO::onFigureDescription).containsExactly(true, false, false);
    }

    @Test
    void getItems_namesThePagesOfTheUnitsPdfThatAQuestionTestsAndWhereToLoadIt() {
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(itemRepository.findPoolCompetencyIdsForCourse(5L)).thenReturn(List.of());
        AttachmentVideoUnit slideUnit = new AttachmentVideoUnit();
        slideUnit.setId(4L);
        slideUnit.setName("Loops");
        Lecture lecture = new Lecture();
        lecture.setId(3L);
        lecture.setTitle("Lecture 3");
        slideUnit.setLecture(lecture);
        Attachment slides = new Attachment();
        slides.setAttachmentType(AttachmentType.FILE);
        slides.setLink("attachments/attachment-video-units/4/Loops.pdf");
        slides.setVersion(2);
        slides.setAttachmentVideoUnit(slideUnit);
        slideUnit.setAttachment(slides);
        AttachmentVideoUnit videoOnly = new AttachmentVideoUnit();
        videoOnly.setId(6L);
        videoOnly.setLecture(lecture);
        TextUnit text = unitOfCourse(8L, "Notes", 5L);
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of(slideUnit, videoOnly, text));
        QuizQuestionPoolItem onSlides = judgedItem(1L, true);
        onSlides.setTestedLines(List.of("p53.2", "p50.5", "p53.i1", "p50.t2"));
        QuizQuestionPoolItem withoutPdf = judgedItem(2L, true);
        withoutPdf.setLectureUnitId(6L);
        withoutPdf.setTestedLines(List.of("p1.1"));
        QuizQuestionPoolItem onText = judgedItem(3L, true);
        onText.setLectureUnitId(8L);
        onText.setTestedLines(List.of("l3"));
        when(itemRepository.findPoolPageForCourse(5L, List.of(), List.of(), PageRequest.of(0, 100)))
                .thenReturn(new PageImpl<>(List.of(onSlides, withoutPdf, onText), PageRequest.of(0, 100), 3));

        List<QuizQuestionPoolItemDTO> items = service.getItems(5L, List.of(), List.of(), 0, 100).items();

        assertThat(items.getFirst()).satisfies(item -> {
            assertThat(item.testedPages()).containsExactly(50, 53);
            assertThat(item.slidesLink()).isEqualTo("attachments/attachment-video-units/4/Loops.pdf");
            assertThat(item.slidesVersion()).isEqualTo(2);
            assertThat(item.lectureId()).isEqualTo(3L);
            assertThat(item.lectureTitle()).isEqualTo("Lecture 3");
            assertThat(item.lectureUnitName()).isEqualTo("Loops");
        });
        assertThat(items.subList(1, 3)).as("a unit without a stored PDF and a text unit have no pages to show").allSatisfy(item -> {
            assertThat(item.testedPages()).isEmpty();
            assertThat(item.slidesLink()).isNull();
            assertThat(item.slidesVersion()).isNull();
        });
    }

    @Test
    void getItems_pagesThePool() {
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(itemRepository.findPoolCompetencyIdsForCourse(5L)).thenReturn(List.of());
        QuizQuestionPoolItem item = judgedItem(2L, true);
        when(itemRepository.findPoolPageForCourse(5L, List.of(), List.of(), PageRequest.of(1, 50))).thenReturn(new PageImpl<>(List.of(item), PageRequest.of(1, 50), 51));
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of());

        QuizQuestionPoolPageDTO page = service.getItems(5L, List.of(), List.of(), 1, 50);

        assertThat(page.totalCount()).isEqualTo(51);
        assertThat(page.items()).extracting(QuizQuestionPoolItemDTO::id).containsExactly(2L);
    }

    @Test
    void updateReviewState_excludesAnAcceptedQuestionAndUsesItAgain() {
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of());
        QuizQuestionPoolItem item = judgedItem(2L, true);
        item.setReviewerId(7L);
        item.setReviewedAt(ZonedDateTime.now());
        when(itemRepository.findByIdElseThrow(2L)).thenReturn(item);

        QuizQuestionPoolItemDTO excluded = service.updateReviewState(5L, 2L, QuizQuestionReviewState.EXCLUDED);
        assertThat(excluded.reviewState()).isEqualTo(QuizQuestionReviewState.EXCLUDED);
        assertThat(excluded.reviewedAt()).as("excluding removes the review").isNull();
        assertThat(item.getReviewerId()).isNull();
        verify(itemRepository).exclude(eq(2L), any(ZonedDateTime.class));

        QuizQuestionPoolItemDTO included = service.updateReviewState(5L, 2L, QuizQuestionReviewState.PENDING);
        assertThat(included.reviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
        assertThat(included.reviewedAt()).as("using the question again needs a new review").isNull();
        verify(itemRepository).includeAgain(eq(2L), any(ZonedDateTime.class));
    }

    @Test
    void updateReviewed_marksTheQuestionOnTheVersionTheInstructorSawAndRemovesTheMark() {
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of());
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of());
        QuizQuestionPoolItem item = judgedItem(2L, true);
        item.setVersion(3L);
        when(itemRepository.findByIdElseThrow(2L)).thenReturn(item);
        when(itemRepository.markReviewed(eq(2L), eq(3L), eq(7L), any(ZonedDateTime.class))).thenReturn(1);
        when(itemRepository.findReviewerNamesPerItem(List.of(2L))).thenReturn(Map.of(2L, "Ada Lovelace"));

        QuizQuestionPoolItemDTO reviewed = service.updateReviewed(5L, 2L, true, 3L, 7L);

        assertThat(reviewed.reviewedAt()).isNotNull();
        assertThat(reviewed.reviewerName()).isEqualTo("Ada Lovelace");
        assertThat(reviewed.version()).as("a review does not change the version").isEqualTo(3L);
        assertThat(item.getReviewerId()).isEqualTo(7L);

        QuizQuestionPoolItemDTO unmarked = service.updateReviewed(5L, 2L, false, 3L, 7L);

        assertThat(unmarked.reviewedAt()).isNull();
        assertThat(unmarked.reviewerName()).isNull();
        verify(itemRepository).clearReview(eq(2L), any(ZonedDateTime.class));
    }

    @Test
    void updateReviewed_refusesAnExcludedARejectedOrAChangedQuestion() {
        QuizQuestionPoolItem excluded = judgedItem(2L, true);
        excluded.setReviewState(QuizQuestionReviewState.EXCLUDED);
        excluded.setVersion(1L);
        QuizQuestionPoolItem rejected = judgedItem(3L, false);
        rejected.setVersion(1L);
        QuizQuestionPoolItem changed = judgedItem(4L, true);
        changed.setVersion(2L);
        QuizQuestionPoolItem changedWhileMarked = judgedItem(6L, true);
        changedWhileMarked.setVersion(1L);
        when(itemRepository.findByIdElseThrow(2L)).thenReturn(excluded);
        when(itemRepository.findByIdElseThrow(3L)).thenReturn(rejected);
        when(itemRepository.findByIdElseThrow(4L)).thenReturn(changed);
        when(itemRepository.findByIdElseThrow(6L)).thenReturn(changedWhileMarked);
        when(itemRepository.markReviewed(eq(6L), eq(1L), eq(7L), any(ZonedDateTime.class))).thenReturn(0);

        assertThatThrownBy(() -> service.updateReviewed(5L, 2L, true, 1L, 7L)).isInstanceOfSatisfying(BadRequestAlertException.class,
                error -> assertThat(error.getErrorKey()).isEqualTo("excluded"));
        assertThatThrownBy(() -> service.updateReviewed(5L, 3L, true, 1L, 7L)).isInstanceOfSatisfying(BadRequestAlertException.class,
                error -> assertThat(error.getErrorKey()).isEqualTo("notAccepted"));
        assertThatThrownBy(() -> service.updateReviewed(5L, 4L, true, 1L, 7L)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.updateReviewed(5L, 6L, true, 1L, 7L)).isInstanceOf(ConflictException.class);
        verify(itemRepository, never()).markReviewed(eq(2L), anyLong(), anyLong(), any());
        verify(itemRepository, never()).markReviewed(eq(3L), anyLong(), anyLong(), any());
        verify(itemRepository, never()).markReviewed(eq(4L), anyLong(), anyLong(), any());
    }

    @Test
    void updateSettings_storesWhetherOnlyReviewedQuestionsAreUsedOnlyWhenTheRequestChangesIt() {
        HyperionCourseSettings settings = HyperionCourseSettings.defaultSettings();
        when(settingsService.getSettings(5L)).thenReturn(settings);
        when(settingsService.updateSettings(eq(5L), any())).thenReturn(HyperionCourseSettingsDTO.of(settings, true, false, false));
        when(settingsService.usesOnlyReviewedQuestions(5L)).thenReturn(false, true);

        service.updateSettings(5L, settingsRequest(true));
        service.updateSettings(5L, settingsRequest(true));
        service.updateSettings(5L, settingsRequest(null));

        verify(settingsService, times(1)).setOnlyReviewedQuestions(5L, true);
        verify(settingsService, times(2)).usesOnlyReviewedQuestions(5L);
    }

    /** A request with the default generation settings that sets whether only reviewed questions are used, or keeps it for {@code null}. */
    private static HyperionCourseSettingsDTO settingsRequest(@Nullable Boolean onlyReviewedQuestions) {
        return new HyperionCourseSettingsDTO(null, 10, false, 10, 1, 4, 20, 50, 30, null, null, null, onlyReviewedQuestions, null, null);
    }

    @Test
    void updateReviewState_refusesAQuestionTheFilterRejectedOrHasNotJudged() {
        QuizQuestionPoolItem rejected = judgedItem(2L, false);
        QuizQuestionPoolItem generated = judgedItem(3L, true);
        generated.setState(QuizQuestionPoolItemState.GENERATED);
        generated.setAccepted(null);
        when(itemRepository.findByIdElseThrow(2L)).thenReturn(rejected);
        when(itemRepository.findByIdElseThrow(3L)).thenReturn(generated);

        assertThatThrownBy(() -> service.updateReviewState(5L, 2L, QuizQuestionReviewState.EXCLUDED)).isInstanceOf(BadRequestAlertException.class);
        assertThatThrownBy(() -> service.updateReviewState(5L, 3L, QuizQuestionReviewState.EXCLUDED)).isInstanceOf(BadRequestAlertException.class);
        verify(itemRepository, never()).exclude(anyLong(), any());
    }

    /** A pending medium single-choice item of the course's unit 4. */
    private QuizQuestionPoolItem item(long id) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(id);
        item.setCourse(course);
        item.setLectureUnitId(4L);
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(QuizQuestionGenerationType.SINGLE_CHOICE);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setUpdatedAt(ZonedDateTime.now());
        return item;
    }

    /** A judged single-choice item of the course's unit 4 that the filter accepted or rejected. */
    private QuizQuestionPoolItem judgedItem(long id, boolean accepted) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(id);
        item.setCourse(course);
        item.setLectureUnitId(4L);
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(QuizQuestionGenerationType.SINGLE_CHOICE);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setAccepted(accepted);
        item.setUpdatedAt(ZonedDateTime.now());
        return item;
    }

    private void stubCompetencyArrays() {
        Competency competency = new Competency();
        competency.setId(9L);
        competency.setTitle("Arrays");
        when(courseCompetencyApi.findAllForCourse(5L)).thenReturn(Set.of(competency));
    }

    /** Lets the material service find unit 4 as a unit of the given course. */
    private void stubUnit4OfCourse(long courseId) {
        when(materialService.findUnits(List.of(4L))).thenReturn(Map.of(4L, unitOfCourse(4L, "Arrays in Java", courseId)));
    }

    @Test
    void deleteItem_removesAnItemOfTheCourseWhileNoBuildRuns() {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(3L);
        item.setCourse(course);
        when(itemRepository.findByIdElseThrow(3L)).thenReturn(item);
        when(buildService.tryStart(5L)).thenReturn("lease");

        service.deleteItem(5L, 3L);

        InOrder order = inOrder(buildService, itemRepository);
        order.verify(buildService).tryStart(5L);
        order.verify(itemRepository).deleteById(3L);
        order.verify(buildService).release(5L, "lease");
    }

    @Test
    void deleteItem_refusesAnItemOfAnotherCourseAndADeletionDuringABuild() {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setId(3L);
        item.setCourse(course);
        when(itemRepository.findByIdElseThrow(3L)).thenReturn(item);

        assertThatThrownBy(() -> service.deleteItem(6L, 3L)).isInstanceOf(EntityNotFoundException.class);
        when(buildService.tryStart(5L)).thenReturn(null);
        assertThatThrownBy(() -> service.deleteItem(5L, 3L)).isInstanceOf(ConflictException.class);
        verify(itemRepository, never()).deleteById(anyLong());
        verify(buildService, never()).release(anyLong(), any());
    }

    @Test
    void deleteItems_clearsTheCompetencyWithTheFailedItemsOfItsUnitsOrThePoolUnderTheBuildLeaseAndCountsTheQuestions() {
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(itemRepository.findIdsForCourse(5L, List.of(9L, 10L), List.of())).thenReturn(List.of(1L, 2L, 3L, 4L));
        // the items without a competency, failed or pending, go with the competencies their unit is linked to
        when(materialService.findLinkedUnitIds(List.of(9L, 10L))).thenReturn(Map.of(9L, Set.of(4L), 10L, Set.of(4L, 7L)));
        when(itemRepository.findIdsWithoutCompetenciesOfLectureUnits(5L, Set.of(4L, 7L))).thenReturn(List.of(5L, 4L));
        when(itemRepository.countPoolQuestionsAmong(Set.of(1L, 2L, 3L, 4L, 5L))).thenReturn(3L);
        when(itemRepository.deleteAllByIdIn(Set.of(1L, 2L, 3L, 4L, 5L))).thenReturn(5);
        when(itemRepository.findIdsForCourse(5L, List.of(11L), List.of())).thenReturn(List.of());
        when(materialService.findLinkedUnitIds(List.of(11L))).thenReturn(Map.of());
        when(itemRepository.countPoolQuestionsForCourse(5L)).thenReturn(9L);
        when(itemRepository.deleteAllForCourse(5L)).thenReturn(12);

        assertThat(service.deleteItems(5L, List.of(9L, 10L), List.of()).deleted()).as("the questions only, not the items that went with them").isEqualTo(3);
        verify(itemRepository).deleteAllByIdIn(Set.of(1L, 2L, 3L, 4L, 5L));
        assertThat(service.deleteItems(5L, List.of(11L), List.of()).deleted()).isZero();
        assertThat(service.deleteItems(5L, List.of(), List.of()).deleted()).isEqualTo(9);
        verify(itemRepository).deleteAllForCourse(5L);
        verify(buildService, times(3)).release(5L, "lease");
        verify(itemRepository, never()).deleteAllByIdIn(Set.of());
        verify(itemRepository, never()).findIdsWithoutCompetenciesOfLectureUnits(anyLong(), eq(Set.of()));

        when(buildService.tryStart(5L)).thenReturn(null);
        assertThatThrownBy(() -> service.deleteItems(5L, List.of(10L), List.of())).isInstanceOf(ConflictException.class);
        verify(itemRepository, never()).findIdsForCourse(5L, List.of(10L), List.of());
    }

    @Test
    void deleteItems_clearsTheLectureUnitsOfTheCourseWithoutACompetency() {
        when(materialService.findUnits(List.of(4L, 7L))).thenReturn(Map.of(4L, unitOfCourse(4L, "Arrays in Java", 5L), 7L, unitOfCourse(7L, "Loops in Java", 5L)));
        when(buildService.tryStart(5L)).thenReturn("lease");
        // the lecture units hold their items in every state, the failed ones included
        when(itemRepository.findIdsForCourse(5L, List.of(), List.of(4L, 7L))).thenReturn(List.of(1L, 2L, 3L));
        when(itemRepository.countPoolQuestionsAmong(Set.of(1L, 2L, 3L))).thenReturn(2L);
        when(itemRepository.deleteAllByIdIn(Set.of(1L, 2L, 3L))).thenReturn(3);

        assertThat(service.deleteItems(5L, List.of(), List.of(4L, 7L)).deleted()).isEqualTo(2);

        verify(materialService, never()).findLinkedUnitIds(any());
        verify(itemRepository, never()).deleteAllForCourse(anyLong());
        verify(buildService).release(5L, "lease");
    }

    @Test
    void deleteItems_clearsTheCompetenciesWithinLectureUnitsOfTheCourse() {
        when(materialService.findUnits(List.of(4L, 7L))).thenReturn(Map.of(4L, unitOfCourse(4L, "Arrays in Java", 5L), 7L, unitOfCourse(7L, "Loops in Java", 5L)));
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(itemRepository.findIdsForCourse(5L, List.of(9L, 10L), List.of(4L, 7L))).thenReturn(List.of(1L, 2L));
        // unit 8 is linked to a competency too, but lies outside the selected lecture units
        when(materialService.findLinkedUnitIds(List.of(9L, 10L))).thenReturn(Map.of(9L, Set.of(4L, 8L), 10L, Set.of(7L)));
        when(itemRepository.findIdsWithoutCompetenciesOfLectureUnits(5L, Set.of(4L, 7L))).thenReturn(List.of(6L));
        when(itemRepository.countPoolQuestionsAmong(Set.of(1L, 2L, 6L))).thenReturn(2L);
        when(itemRepository.deleteAllByIdIn(Set.of(1L, 2L, 6L))).thenReturn(3);

        assertThat(service.deleteItems(5L, List.of(9L, 10L), List.of(4L, 7L)).deleted()).isEqualTo(2);

        verify(itemRepository).findIdsWithoutCompetenciesOfLectureUnits(5L, Set.of(4L, 7L));
        verify(itemRepository, never()).findIdsForCourse(5L, List.of(9L, 10L), List.of());
        verify(itemRepository, never()).deleteAllForCourse(anyLong());
        verify(buildService).release(5L, "lease");
    }

    @Test
    void deleteItems_refusesALectureUnitOfAnotherCourseAndWhileABuildRuns() {
        when(materialService.findUnits(List.of(4L, 7L))).thenReturn(Map.of(4L, unitOfCourse(4L, "Arrays in Java", 5L), 7L, unitOfCourse(7L, "Loops in Java", 6L)));
        assertThatThrownBy(() -> service.deleteItems(5L, List.of(9L), List.of(4L, 7L))).isInstanceOf(EntityNotFoundException.class);
        when(materialService.findUnits(List.of(8L))).thenReturn(Map.of());
        assertThatThrownBy(() -> service.deleteItems(5L, List.of(9L), List.of(8L))).isInstanceOf(EntityNotFoundException.class);
        verify(buildService, never()).tryStart(anyLong());

        stubUnit4OfCourse(5L);
        when(buildService.tryStart(5L)).thenReturn(null);
        assertThatThrownBy(() -> service.deleteItems(5L, List.of(9L), List.of(4L))).isInstanceOf(ConflictException.class);

        verify(itemRepository, never()).findIdsForCourse(anyLong(), any(), any());
        verify(itemRepository, never()).deleteAllByIdIn(any());
        verify(itemRepository, never()).deleteAllForCourse(anyLong());
    }

    @Test
    void deleteItems_releasesTheBuildLeaseWhenTheDeletionFails() {
        when(buildService.tryStart(5L)).thenReturn("lease");
        when(itemRepository.deleteAllForCourse(5L)).thenThrow(new IllegalStateException("database down"));

        assertThatThrownBy(() -> service.deleteItems(5L, List.of(), List.of())).isInstanceOf(IllegalStateException.class);

        verify(buildService).release(5L, "lease");
    }

    @Test
    void getItems_rejectsAPageOutOfRange() {
        assertThatThrownBy(() -> service.getItems(5L, List.of(), List.of(), -1, 100)).isInstanceOf(BadRequestAlertException.class);
        assertThatThrownBy(() -> service.getItems(5L, List.of(), List.of(), 0, 501)).isInstanceOf(BadRequestAlertException.class);
        assertThatThrownBy(() -> service.getItems(5L, List.of(), List.of(), 0, 0)).isInstanceOf(BadRequestAlertException.class);
    }
}

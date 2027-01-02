package de.tum.cit.aet.artemis.hyperion.service;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolBuildDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolBuildStartDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCompetencyDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolDeletionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemRowDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitSummaryDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolProgressDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolStateCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolTestedLinesDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Starts pool builds and answers what the pool page shows: progress with the last build and the course's place in the overnight run, the
 * questions of the pool with their exclusion and lecture units, the lecture units themselves with their counts and exclusion, and the course's
 * settings.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolService.class);

    /** The largest page the question list serves. */
    public static final int MAX_PAGE_SIZE = 500;

    private final HyperionQuizQuestionPoolBuildService buildService;

    private final HyperionQuizQuestionPoolTaskService taskService;

    private final HyperionQuizQuestionPoolSelectionService selectionService;

    private final QuizQuestionPoolItemRepository itemRepository;

    private final HyperionCourseSettingsService settingsService;

    private final Optional<CourseCompetencyApi> courseCompetencyApi;

    private final Optional<LectureUnitApi> lectureUnitApi;

    private final QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    private final QuizQuestionPoolBuildRepository buildRepository;

    private final HyperionQuizQuestionPoolMaterialService materialService;

    private final CourseRepository courseRepository;

    private final HyperionQuizQuestionPoolModelService modelService;

    /** The courses waiting in the running overnight run, as the schedule service publishes them. */
    private final DistributedMap<String, List<Long>> overnightQueue;

    /** When overnight runs start, or {@code null} when the schedule is disabled. */
    private final @Nullable CronExpression overnightSchedule;

    public HyperionQuizQuestionPoolService(HyperionQuizQuestionPoolBuildService buildService, HyperionQuizQuestionPoolTaskService taskService,
            QuizQuestionPoolItemRepository itemRepository, HyperionCourseSettingsService settingsService, Optional<CourseCompetencyApi> courseCompetencyApi,
            Optional<LectureUnitApi> lectureUnitApi, QuizQuestionPoolLectureUnitRepository lectureUnitRepository, QuizQuestionPoolBuildRepository buildRepository,
            HyperionQuizQuestionPoolMaterialService materialService, CourseRepository courseRepository, HyperionQuizQuestionPoolModelService modelService,
            HyperionQuizQuestionPoolSelectionService selectionService, DistributedDataProvider distributedDataProvider,
            @Value(HyperionQuizQuestionPoolScheduleService.SCHEDULE_CRON) String scheduleCron) {
        this.buildService = buildService;
        this.taskService = taskService;
        this.selectionService = selectionService;
        this.itemRepository = itemRepository;
        this.settingsService = settingsService;
        this.courseCompetencyApi = courseCompetencyApi;
        this.lectureUnitApi = lectureUnitApi;
        this.lectureUnitRepository = lectureUnitRepository;
        this.buildRepository = buildRepository;
        this.materialService = materialService;
        this.courseRepository = courseRepository;
        this.modelService = modelService;
        // The schedule service stores the entry with the lifetime of a run; this service only reads it.
        this.overnightQueue = distributedDataProvider.getExpiringMap(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE, Duration.ofDays(1));
        this.overnightSchedule = Scheduled.CRON_DISABLED.equals(scheduleCron) ? null : CronExpression.parse(scheduleCron);
    }

    /**
     * Tops the course's pool up to its target and starts a build in the background, unless one is already running anywhere in the cluster.
     *
     * @param course the course
     * @param userId the user the token usage is attributed to; may be {@code null}
     * @return whether a build was started, and how many items were added
     * @throws de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException if the pool has no model endpoint configured
     */
    public QuizQuestionPoolBuildStartDTO startBuild(Course course, @Nullable Long userId) {
        long courseId = course.getId();
        if (!modelService.isConfigured()) {
            log.info("Quiz question pool build of course [{}] requested by {} is refused: no model is configured for the pool", courseId, currentUser());
            throw HyperionQuizQuestionPoolModelService.notConfigured();
        }
        String leaseToken = buildService.tryStart(courseId);
        if (leaseToken == null) {
            log.info("Quiz question pool build of course [{}] requested by {} is not started: a build of the course is already running", courseId, currentUser());
            return new QuizQuestionPoolBuildStartDTO(false, 0);
        }
        int enqueued;
        long buildId;
        try {
            enqueued = buildService.enqueue(course, leaseToken);
            buildId = buildService.recordStart(course, QuizQuestionPoolBuildTrigger.MANUAL, enqueued).getId();
        }
        catch (RuntimeException e) {
            buildService.release(courseId, leaseToken);
            throw e;
        }
        try {
            taskService.runBuildAsync(courseId, userId, buildId, leaseToken);
        }
        catch (RuntimeException e) {
            try {
                buildService.recordDispatchFailure(buildId);
            }
            catch (RuntimeException recordFailure) {
                e.addSuppressed(recordFailure);
            }
            finally {
                buildService.release(courseId, leaseToken);
            }
            throw e;
        }
        HyperionCourseSettings settings = buildService.settingsOfRunningBuild(courseId);
        log.info("Quiz question pool build of course [{}] started by {}: {} new items, {}, generator {}, judge {}", courseId, currentUser(), enqueued,
                settings == null ? "settings unknown" : HyperionQuizQuestionPoolBuildService.describe(settings), modelService.generatorModel(), modelService.judgeModel());
        return new QuizQuestionPoolBuildStartDTO(true, enqueued);
    }

    private static String currentUser() {
        return SecurityUtils.getCurrentUserLogin().orElse("an unknown user");
    }

    /**
     * Asks the course's running build to stop after its current step; the build then drops the items it has not generated yet.
     *
     * @param courseId the course
     * @throws ConflictException if no build of the course is running
     */
    public void cancelBuild(long courseId) {
        if (!buildService.requestCancel(courseId)) {
            throw new ConflictException("No build of this quiz question pool is running", "QuizQuestionPool", "notRunning");
        }
        log.info("Quiz question pool build of course [{}]: {} asked the build to stop", courseId, currentUser());
    }

    /**
     * Computes the pool a build would plan with the course's stored settings.
     *
     * @param course the course
     * @return the planned questions and how many of them the next build would add
     */
    public QuizQuestionPoolPlanDTO getPlan(Course course) {
        return buildService.plan(course);
    }

    /**
     * Summarises the state of the course's pool, names its last build and tells how many courses are ahead of it in the running overnight run
     * and when the next overnight run starts.
     *
     * @param courseId the course
     * @return the progress
     */
    public QuizQuestionPoolProgressDTO getProgress(long courseId) {
        Map<QuizQuestionPoolItemState, Integer> counts = new EnumMap<>(QuizQuestionPoolItemState.class);
        int accepted = 0;
        int rejected = 0;
        for (QuizQuestionPoolStateCountDTO stateCount : itemRepository.countByStateForCourse(courseId)) {
            counts.merge(stateCount.state(), (int) stateCount.count(), Integer::sum);
            if (stateCount.state() != QuizQuestionPoolItemState.FILTERED) {
                // a given-up item keeps the verdict of its last question, but it is neither accepted nor rejected any more
                continue;
            }
            if (Boolean.TRUE.equals(stateCount.accepted())) {
                accepted += (int) stateCount.count();
            }
            else if (Boolean.FALSE.equals(stateCount.accepted())) {
                rejected += (int) stateCount.count();
            }
        }
        int givenUp = counts.getOrDefault(QuizQuestionPoolItemState.ABANDONED, 0);
        // Given-up items keep their places but are not planned, so a pool whose other items are all accepted is complete.
        int total = counts.values().stream().mapToInt(Integer::intValue).sum() - givenUp;
        int toGenerate = counts.getOrDefault(QuizQuestionPoolItemState.PENDING, 0) + counts.getOrDefault(QuizQuestionPoolItemState.GENERATING, 0);
        int toJudge = counts.getOrDefault(QuizQuestionPoolItemState.GENERATED, 0) + counts.getOrDefault(QuizQuestionPoolItemState.FILTERING, 0);
        int judged = counts.getOrDefault(QuizQuestionPoolItemState.FILTERED, 0);
        int failed = counts.getOrDefault(QuizQuestionPoolItemState.FAILED_GENERATION, 0) + counts.getOrDefault(QuizQuestionPoolItemState.FAILED_FILTER, 0);
        QuizQuestionPoolBuildDTO lastBuild = buildRepository.findAllByCourseIdNewestFirst(courseId, PageRequest.of(0, 1)).stream().findFirst().orElse(null);
        // Every planned item that is not accepted is worked on by the next build: generated, judged, or retried after a failure or a rejection.
        int toRetry = total - accepted;
        return new QuizQuestionPoolProgressDTO(buildService.isRunning(courseId), total, toGenerate, toJudge, judged, accepted, rejected, failed, toRetry, givenUp, lastBuild,
                modelService.isConfigured(), overnightCoursesAhead(courseId), overnightSchedule == null ? null : overnightSchedule.next(ZonedDateTime.now(ZoneId.systemDefault())));
    }

    /**
     * How many courses wait before the course in the running overnight run.
     *
     * @return the courses ahead, or {@code null} when no overnight run lasts or the course does not wait in it
     */
    private @Nullable Integer overnightCoursesAhead(long courseId) {
        List<Long> queue = overnightQueue.get(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY);
        int position = queue == null ? -1 : queue.indexOf(courseId);
        return position < 0 ? null : position;
    }

    /**
     * Lists the lecture units the pool can generate from, per competency they are linked to, with their question counts and exclusion. A slide unit
     * that a build counted also gets how many of its slide pages hold something to test and on how many of those pages the questions the pool
     * holds for use test a line.
     *
     * @param courseId the course
     * @return the units in competency order, each with the competency it is listed under
     */
    public List<QuizQuestionPoolLectureUnitDTO> getLectureUnits(long courseId) {
        if (courseCompetencyApi.isEmpty()) {
            return List.of();
        }
        Map<Long, String> titles = new HashMap<>();
        List<Long> competencyIds = new ArrayList<>();
        courseCompetencyApi.get().findAllForCourse(courseId).stream().sorted((first, second) -> Long.compare(first.getId(), second.getId())).forEach(competency -> {
            competencyIds.add(competency.getId());
            titles.put(competency.getId(), competency.getTitle());
        });
        Map<Long, QuizQuestionPoolLectureUnitSummaryDTO> summaries = lectureUnitRepository.findSummariesByCourseId(courseId).stream()
                .collect(Collectors.toMap(QuizQuestionPoolLectureUnitSummaryDTO::lectureUnitId, summary -> summary, (first, second) -> first));
        Map<Long, QuizQuestionPoolLectureUnitCountDTO> counts = itemRepository.countByLectureUnitForCourse(courseId).stream()
                .collect(Collectors.toMap(QuizQuestionPoolLectureUnitCountDTO::lectureUnitId, count -> count, (first, second) -> first));
        Map<Long, Set<Integer>> pagesWithQuestions = slidePagesWithQuestions(courseId);
        List<QuizQuestionPoolLectureUnitDTO> units = new ArrayList<>();
        materialService.findGroundableUnits(competencyIds).forEach((competencyId, lectureUnits) -> {
            for (LectureUnit unit : lectureUnits) {
                QuizQuestionPoolLectureUnitSummaryDTO summary = summaries.get(unit.getId());
                QuizQuestionPoolLectureUnitCountDTO count = counts.get(unit.getId());
                List<Integer> testablePages = summary == null ? null : summary.testablePages();
                Integer testableSlides = testablePages == null ? null : testablePages.size();
                Integer slidesWithQuestions = testablePages == null ? null
                        : (int) testablePages.stream().filter(pagesWithQuestions.getOrDefault(unit.getId(), Set.of())::contains).count();
                units.add(new QuizQuestionPoolLectureUnitDTO(competencyId, titles.get(competencyId), unit.getId(), unit.getName(),
                        unit.getLecture() != null ? unit.getLecture().getTitle() : null, summary != null && summary.excluded(), count == null ? 0 : count.total().intValue(),
                        slidesWithQuestions, testableSlides));
            }
        });
        return units;
    }

    /**
     * The slide pages that the questions the pool holds for use test, by lecture unit: the pages of the lines each question names. Lines of a
     * text name no page, so text units are absent.
     */
    private Map<Long, Set<Integer>> slidePagesWithQuestions(long courseId) {
        Map<Long, Set<Integer>> pages = new HashMap<>();
        for (QuizQuestionPoolTestedLinesDTO tested : itemRepository.findTestedLinesOfItemsForUseByCourseId(courseId)) {
            for (String lineId : tested.testedLines()) {
                Integer page = HyperionQuizQuestionPoolMaterial.slidePageOf(lineId);
                if (page != null) {
                    pages.computeIfAbsent(tested.lectureUnitId(), unitId -> new HashSet<>()).add(page);
                }
            }
        }
        return pages;
    }

    /**
     * Records whether a lecture unit is excluded from generation. Excluding a unit removes its questions at once; including it again lets the
     * next build fill its cells.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit, which must belong to a lecture of the course
     * @param excluded      whether the unit is excluded
     * @throws EntityNotFoundException if the unit does not exist in the course
     * @throws ConflictException       if a build of the course is running; the change holds the course's build lease, so no build starts while
     *                                     the unit's questions are deleted or while the unit returns to the pool
     */
    public void updateLectureUnitRelevance(long courseId, long lectureUnitId, boolean excluded) {
        requireLectureUnitOfCourse(courseId, lectureUnitId);
        whileHoldingTheBuildLease(courseId, () -> storeRelevance(courseId, lectureUnitId, excluded));
        log.info("Quiz question pool of course [{}]: {} {} lecture unit [{}]", courseId, currentUser(), excluded ? "excluded" : "included", lectureUnitId);
    }

    /**
     * Checks that a lecture unit belongs to a lecture of the course.
     *
     * @throws EntityNotFoundException if the unit does not exist in the course
     */
    private void requireLectureUnitOfCourse(long courseId, long lectureUnitId) {
        requireLectureUnitsOfCourse(courseId, List.of(lectureUnitId));
    }

    /**
     * Checks that every lecture unit belongs to a lecture of the course.
     *
     * @throws EntityNotFoundException if a unit does not exist in the course
     */
    private void requireLectureUnitsOfCourse(long courseId, Collection<Long> lectureUnitIds) {
        Map<Long, LectureUnit> units = materialService.findUnits(List.copyOf(lectureUnitIds));
        for (long lectureUnitId : lectureUnitIds) {
            LectureUnit unit = units.get(lectureUnitId);
            if (unit == null || unit.getLecture() == null || unit.getLecture().getCourse() == null || !Objects.equals(unit.getLecture().getCourse().getId(), courseId)) {
                throw new EntityNotFoundException("LectureUnit", lectureUnitId);
            }
        }
    }

    /**
     * Deletes the questions of a lecture unit that is excluded and stores whether the unit is excluded. An existing record is updated in its exclusion
     * only, so a build reconciling the unit at the same time keeps what it records. A unit without a record counts as included, so
     * including it creates none.
     */
    private void storeRelevance(long courseId, long lectureUnitId, boolean excluded) {
        ZonedDateTime now = ZonedDateTime.now();
        if (excluded) {
            // The questions go first: should storing the exclusion fail, the unit stays included and the next build fills its cells again,
            // whereas an exclusion stored without the deletion would leave its questions in use.
            itemRepository.deleteAllByLectureUnit(courseId, lectureUnitId);
        }
        if (lectureUnitRepository.updateExcluded(courseId, lectureUnitId, excluded, now) == 0 && excluded) {
            QuizQuestionPoolLectureUnit created = new QuizQuestionPoolLectureUnit();
            created.setCourse(courseRepository.findByIdElseThrow(courseId));
            created.setLectureUnitId(lectureUnitId);
            created.setExcluded(true);
            created.setUpdatedAt(now);
            lectureUnitRepository.save(created);
        }
    }

    /**
     * Returns one page of the questions of the course's pool, those the filter accepted, in use or excluded, with their competency titles and
     * lecture unit names. Questions the filter rejected and questions still being generated or judged are left out. A question matches when it
     * assesses at least one of the given competencies and belongs to one of the given lecture units; no competency or no lecture unit means no
     * restriction. The competencies the page names are those of the whole pool, whatever the filters.
     *
     * @param courseId       the course
     * @param competencyIds  the competencies of which a question assesses at least one, or none for every competency
     * @param lectureUnitIds the lecture units to one of which a question belongs, or none for every lecture unit
     * @param page           the zero-based page
     * @param size           the page size, at most {@link #MAX_PAGE_SIZE}
     * @return the page
     * @throws BadRequestAlertException if the page or the size is out of range
     */
    public QuizQuestionPoolPageDTO getItems(long courseId, Collection<Long> competencyIds, Collection<Long> lectureUnitIds, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestAlertException("The page must be at least 0 and the size between 1 and " + MAX_PAGE_SIZE, "QuizQuestionPool", "pageOutOfRange");
        }
        Page<QuizQuestionPoolItemRowDTO> items = itemRepository.findPoolPageForCourse(courseId, competencyIds, lectureUnitIds, PageRequest.of(page, size));
        Map<Long, String> titles = competencyTitles(courseId);
        List<QuizQuestionPoolItemDTO> dtos = toDTOs(items.getContent(), titles);
        List<QuizQuestionPoolCompetencyDTO> competencies = itemRepository.findPoolCompetencyIdsForCourse(courseId).stream()
                .map(id -> new QuizQuestionPoolCompetencyDTO(id, titles.get(id))).toList();
        return new QuizQuestionPoolPageDTO(dtos, items.getTotalElements(), competencies);
    }

    /**
     * Draws questions in use from the pool for a new quiz and records the draw.
     *
     * @param courseId the course
     * @param request  the competencies, lecture units, count, question types and difficulties to draw
     * @return the drawn questions with their competency and lecture unit names, and the competencies that yielded nothing
     */
    public QuizQuestionPoolSelectionDTO selectQuestions(long courseId, QuizQuestionPoolSelectionRequestDTO request) {
        HyperionQuizQuestionPoolSelectionService.Selection selection = selectionService.select(courseId, request);
        List<QuizQuestionPoolItemDTO> questions = toDTOs(selection.items().stream().map(QuizQuestionPoolItemRowDTO::of).toList(), competencyTitles(courseId));
        return new QuizQuestionPoolSelectionDTO(questions, request.count(), selection.competencyIdsWithoutQuestions());
    }

    /**
     * Lists the questions a draw may take, once per competency they count for, see {@link HyperionQuizQuestionPoolSelectionService#candidates}.
     *
     * @param courseId the course
     * @return one candidate per such question and competency
     */
    public List<QuizQuestionPoolSelectionCandidateDTO> getSelectionCandidates(long courseId) {
        return selectionService.candidates(courseId);
    }

    private Map<Long, String> unitNamesOf(List<QuizQuestionPoolItemRowDTO> items) {
        Set<Long> unitIds = items.stream().map(QuizQuestionPoolItemRowDTO::lectureUnitId).collect(Collectors.toSet());
        if (unitIds.isEmpty() || lectureUnitApi.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (LectureUnit unit : lectureUnitApi.get().findAllByIds(unitIds)) {
            if (unit.getName() != null) {
                names.put(unit.getId(), unit.getName());
            }
        }
        return names;
    }

    /**
     * Returns the course's Hyperion settings.
     *
     * @param courseId the course
     * @return the settings
     */
    public HyperionCourseSettingsDTO getSettings(long courseId) {
        return settingsService.getManagementSettings(courseId);
    }

    /**
     * Replaces the course's Hyperion settings.
     *
     * @param courseId the course
     * @param settings the settings to store
     * @return the stored settings
     */
    public HyperionCourseSettingsDTO updateSettings(long courseId, HyperionCourseSettingsDTO settings) {
        HyperionCourseSettings previous = settingsService.getSettings(courseId);
        HyperionCourseSettingsDTO updated = settingsService.updateSettings(courseId, settings::toSettings);
        HyperionCourseSettings stored = updated.toSettings(previous);
        if (!previous.equals(stored)) {
            log.info("Quiz question pool settings of course [{}] changed by {}: {} -> {}", courseId, currentUser(), HyperionQuizQuestionPoolBuildService.describe(previous),
                    HyperionQuizQuestionPoolBuildService.describe(stored));
        }
        return updated;
    }

    /**
     * @param courseId the course
     * @param enabled  whether students may practice using the course's pool
     */
    public void updateStudentPracticeAccess(long courseId, boolean enabled) {
        settingsService.setStudentPracticeEnabled(courseId, enabled);
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} set student practice access to {}", courseId, currentUser(), enabled);
        }
    }

    /**
     * @param courseId the course
     * @param enabled  whether to generate the pool on the overnight schedule
     */
    public void updateOvernightGeneration(long courseId, boolean enabled) {
        settingsService.updateSettings(courseId, settings -> settings.withPoolGenerationEnabled(enabled));
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} set overnight generation to {}", courseId, currentUser(), enabled);
        }
    }

    /**
     * Excludes one pool question from practice and quizzes, or uses it again. Only a question the filter accepted can be excluded: a question
     * it rejected is never used.
     *
     * @param courseId    the course the question must belong to
     * @param questionId  the pool item
     * @param reviewState {@link QuizQuestionReviewState#EXCLUDED} to exclude the question, {@link QuizQuestionReviewState#PENDING} to use it again
     * @return the updated item
     * @throws EntityNotFoundException  if no such item exists in the course
     * @throws BadRequestAlertException if the state is {@link QuizQuestionReviewState#APPROVED}, which instructors can no longer set, or the
     *                                      filter has not judged the item yet or rejected it
     */
    public QuizQuestionPoolItemDTO updateReviewState(long courseId, long questionId, QuizQuestionReviewState reviewState) {
        if (reviewState == QuizQuestionReviewState.APPROVED) {
            throw new BadRequestAlertException("A question can only be excluded or used again", "QuizQuestionPool", "reviewStateNotAllowed");
        }
        QuizQuestionPoolItem item = findItemOfCourse(courseId, questionId);
        if (item.getState() != QuizQuestionPoolItemState.FILTERED || !Boolean.TRUE.equals(item.getAccepted())) {
            throw new BadRequestAlertException("Only questions the filter accepted can be excluded", "QuizQuestionPool", "notAccepted");
        }
        ZonedDateTime now = ZonedDateTime.now();
        itemRepository.updateReviewState(questionId, reviewState, now);
        item.setReviewState(reviewState);
        item.setUpdatedAt(now);
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} {} question [{}]", courseId, currentUser(), reviewState == QuizQuestionReviewState.EXCLUDED ? "excluded" : "included",
                    questionId);
        }
        return toDTO(courseId, item);
    }

    /**
     * Loads one item of the course's pool.
     *
     * @throws EntityNotFoundException if no such item exists in the course
     */
    private QuizQuestionPoolItem findItemOfCourse(long courseId, long questionId) {
        QuizQuestionPoolItem item = itemRepository.findByIdElseThrow(questionId);
        if (!Objects.equals(item.getCourse().getId(), courseId)) {
            throw new EntityNotFoundException("QuizQuestionPoolItem", questionId);
        }
        return item;
    }

    /**
     * Deletes one item of the course's pool. The next build generates a new question for its place.
     *
     * @param courseId   the course
     * @param questionId the pool item
     * @throws EntityNotFoundException if no such item exists in the course
     * @throws ConflictException       if a build of the course is running; the deletion holds the course's build lease, so no build starts
     *                                     while it runs
     */
    public void deleteItem(long courseId, long questionId) {
        if (!itemRepository.existsByIdAndCourseId(questionId, courseId)) {
            throw new EntityNotFoundException("QuizQuestionPoolItem", questionId);
        }
        whileHoldingTheBuildLease(courseId, () -> itemRepository.deleteAllByIdIn(List.of(questionId)));
        log.info("Quiz question pool of course [{}]: {} deleted question [{}]", courseId, currentUser(), questionId);
    }

    /**
     * Deletes the items of the course's pool, in every state, that assess at least one of the given competencies, including items that also
     * assess others, and belong to one of the given lecture units; no competency and no lecture unit means every item. The next build generates
     * them anew.
     *
     * @param courseId       the course
     * @param competencyIds  the competencies to clear, or none for every competency
     * @param lectureUnitIds the lecture units to clear, or none for every lecture unit
     * @return how many items were deleted
     * @throws EntityNotFoundException if a lecture unit does not exist in the course
     * @throws ConflictException       if a build of the course is running
     */
    public QuizQuestionPoolDeletionDTO deleteItems(long courseId, Collection<Long> competencyIds, Collection<Long> lectureUnitIds) {
        if (!lectureUnitIds.isEmpty()) {
            requireLectureUnitsOfCourse(courseId, lectureUnitIds);
        }
        int[] deleted = new int[1];
        whileHoldingTheBuildLease(courseId, () -> {
            if (competencyIds.isEmpty() && lectureUnitIds.isEmpty()) {
                deleted[0] = itemRepository.deleteAllForCourse(courseId);
            }
            else {
                List<Long> itemIds = itemRepository.findIdsForCourse(courseId, competencyIds, lectureUnitIds);
                deleted[0] = itemIds.isEmpty() ? 0 : itemRepository.deleteAllByIdIn(itemIds);
            }
        });
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} deleted {} questions of {}", courseId, currentUser(), deleted[0], deletionScope(competencyIds, lectureUnitIds));
        }
        return new QuizQuestionPoolDeletionDTO(deleted[0]);
    }

    private static String deletionScope(Collection<Long> competencyIds, Collection<Long> lectureUnitIds) {
        if (competencyIds.isEmpty() && lectureUnitIds.isEmpty()) {
            return "the whole pool";
        }
        return (competencyIds.isEmpty() ? "every competency" : "competencies " + competencyIds) + (lectureUnitIds.isEmpty() ? "" : " in lecture units " + lectureUnitIds);
    }

    /**
     * Runs a change of the pool while holding the course's build lease, so that no build can start, enqueue or work on the pool in the
     * meantime. The lease is released afterwards, whatever the outcome.
     *
     * @throws ConflictException if a build of the course holds the lease
     */
    private void whileHoldingTheBuildLease(long courseId, Runnable change) {
        String leaseToken = buildService.tryStart(courseId);
        if (leaseToken == null) {
            throw new ConflictException("A build of this quiz question pool is running", "QuizQuestionPool", "buildRunning");
        }
        try {
            change.run();
        }
        finally {
            buildService.release(courseId, leaseToken);
        }
    }

    /** The titles of the course's competencies, by id. */
    private Map<Long, String> competencyTitles(long courseId) {
        return courseCompetencyApi.map(api -> api.findAllForCourse(courseId)).orElse(Set.of()).stream()
                .collect(Collectors.toMap(CourseCompetency::getId, CourseCompetency::getTitle, (first, second) -> first));
    }

    /** Maps one item to its DTO with the question it holds. */
    private QuizQuestionPoolItemDTO toDTO(long courseId, QuizQuestionPoolItem item) {
        return toDTOs(List.of(QuizQuestionPoolItemRowDTO.of(item)), competencyTitles(courseId)).getFirst();
    }

    /**
     * Maps items to their DTOs with the competencies each assesses and the name of its lecture unit.
     *
     * @param items  the items
     * @param titles the titles of the course's competencies, by id
     * @return the DTOs in the order of the items
     */
    private List<QuizQuestionPoolItemDTO> toDTOs(List<QuizQuestionPoolItemRowDTO> items, Map<Long, String> titles) {
        Map<Long, Set<Long>> competencyIds = itemRepository.findCompetencyIdsPerItem(items.stream().map(QuizQuestionPoolItemRowDTO::id).toList());
        Map<Long, String> unitNames = unitNamesOf(items);
        return items.stream()
                .map(item -> toDTO(item, competencyIds.getOrDefault(item.id(), Set.of()).stream().map(id -> new QuizQuestionPoolCompetencyDTO(id, titles.get(id))).toList(),
                        unitNames.get(item.lectureUnitId())))
                .toList();
    }

    private static QuizQuestionPoolItemDTO toDTO(QuizQuestionPoolItemRowDTO item, List<QuizQuestionPoolCompetencyDTO> competencies, @Nullable String lectureUnitName) {
        return new QuizQuestionPoolItemDTO(item.id(), competencies, item.lectureUnitId(), lectureUnitName, item.language(), item.questionType(), item.difficulty(),
                shownReviewState(item.reviewState()), isOnFigureDescription(item), item.question(), item.generatorModel(), item.judgeModel(), item.updatedAt());
    }

    /** The state the client sees: a question approved while the pool still asked for approval is used like one no instructor excluded. */
    private static QuizQuestionReviewState shownReviewState(QuizQuestionReviewState reviewState) {
        return reviewState == QuizQuestionReviewState.APPROVED ? QuizQuestionReviewState.PENDING : reviewState;
    }

    /** Whether the question tests a sentence of the description of a figure, such as {@code p11.i1}, which reviewers should check against the slide. */
    private static boolean isOnFigureDescription(QuizQuestionPoolItemRowDTO item) {
        return item.testedLines() != null && item.testedLines().stream().anyMatch(HyperionQuizQuestionPoolMaterial::isFigureLine);
    }
}

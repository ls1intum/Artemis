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
import java.util.function.Function;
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
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolBuildDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolBuildStartDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCompetencyDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolDeletionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolEditDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitSummaryDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolProgressDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSetupMaterialDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolStateCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolTestedLinesDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolUnlinkedUnitDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

/**
 * Starts pool builds and answers what the pool page shows: progress with the last build and the course's place in the overnight run, the
 * questions of the pool with their exclusion, review and lecture units, the lecture units themselves with their counts and exclusion, and the
 * course's settings. It also stores an instructor's edit of a question and reverts it, and marks a question as reviewed.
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
        QuizQuestionPoolBuildDTO lastBuild = buildRepository.findAllByCourseIdNewestFirst(courseId, PageRequest.of(0, 1)).stream().findFirst().map(QuizQuestionPoolBuildDTO::of)
                .orElse(null);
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
     * Tells what the setup of Smart Quizzes finds in the course, so that it can say why the pool has nothing to generate from: how many
     * competencies the course has, how many of its lecture units carry material the pool can read, and which of those no competency links, with
     * whether the Atlas orchestrator could link them.
     *
     * @param courseId the course
     * @return the competencies and the units with material, the unlinked ones in the order of the course
     */
    public QuizQuestionPoolSetupMaterialDTO getSetupMaterial(long courseId) {
        List<Long> competencyIds = courseCompetencyApi.map(api -> api.findAllForCourse(courseId).stream().map(CourseCompetency::getId).toList()).orElse(List.of());
        List<LectureUnit> units = materialService.findGroundableUnitsOfCourse(courseId);
        Set<Long> linkedUnitIds = materialService.findLinkedUnitIds(competencyIds).values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        List<QuizQuestionPoolUnlinkedUnitDTO> unlinked = units.stream().filter(unit -> !linkedUnitIds.contains(unit.getId())).map(
                unit -> new QuizQuestionPoolUnlinkedUnitDTO(unit.getId(), unit.getName(), unit.getLecture() == null ? null : unit.getLecture().getTitle(), isReadableByAtlas(unit)))
                .toList();
        return new QuizQuestionPoolSetupMaterialDTO(competencyIds.size(), units.size(), unlinked);
    }

    /**
     * Whether the Atlas orchestrator can link the unit to competencies, as Atlas decides for its manual runs: it reads the content of a text unit and
     * the description of an attachment video unit, but neither its PDF nor its transcript.
     */
    private static boolean isReadableByAtlas(LectureUnit unit) {
        String text = switch (unit) {
            case TextUnit textUnit -> textUnit.getContent();
            case AttachmentVideoUnit videoUnit -> videoUnit.getDescription();
            default -> null;
        };
        return text != null && !text.isBlank();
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
     * Returns one page of the questions of the course's pool, those the filter accepted, in use or not, so also the excluded ones and, while the
     * course uses only reviewed questions, the unreviewed ones, with their competency titles, lecture unit names and reviewers. Questions the
     * filter rejected and questions still being generated or judged are left out. A question matches when it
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
        Page<QuizQuestionPoolItem> items = itemRepository.findPoolPageForCourse(courseId, competencyIds, lectureUnitIds, PageRequest.of(page, size));
        Map<Long, String> titles = competencyTitles(courseId);
        List<QuizQuestionPoolItemDTO> dtos = toDTOs(items.getContent(), QuizQuestionPoolItem::getQuestion, titles);
        List<QuizQuestionPoolCompetencyDTO> competencies = itemRepository.findPoolCompetencyIdsForCourse(courseId).stream()
                .map(id -> new QuizQuestionPoolCompetencyDTO(id, titles.get(id))).toList();
        return new QuizQuestionPoolPageDTO(dtos, items.getTotalElements(), competencies);
    }

    /**
     * Draws questions in use from the pool for a new quiz and records the draw. The questions keep their explanations only when the course
     * shows them to students, since the quiz editor takes the questions as they are drawn.
     *
     * @param courseId the course
     * @param request  the competencies, lecture units, count, question types and difficulties to draw
     * @return the drawn questions with their competency and lecture unit names, and the competencies that yielded nothing
     */
    public QuizQuestionPoolSelectionDTO selectQuestions(long courseId, QuizQuestionPoolSelectionRequestDTO request) {
        HyperionQuizQuestionPoolSelectionService.Selection selection = selectionService.select(courseId, request);
        boolean explanationsShown = settingsService.getSettings(courseId).explanationsEnabled();
        List<QuizQuestionPoolItemDTO> questions = toDTOs(selection.items(), item -> explanationsShown ? item.getQuestion() : withoutExplanations(item.getQuestion()),
                competencyTitles(courseId));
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

    /**
     * What the page shows of the lecture unit of a question: its name, its lecture and, for a unit whose slides are a stored PDF, the link and
     * version of that PDF, whose pages the line IDs of the pool's material number from 1.
     *
     * @param name          the name of the unit
     * @param lectureId     the lecture of the unit
     * @param lectureTitle  the title of that lecture
     * @param slidesLink    the link of the unit's stored PDF, or {@code null} for a unit without one
     * @param slidesVersion the version of that PDF
     */
    private record UnitInfo(@Nullable String name, @Nullable Long lectureId, @Nullable String lectureTitle, @Nullable String slidesLink, @Nullable Integer slidesVersion) {
    }

    private Map<Long, UnitInfo> unitInfosOf(List<QuizQuestionPoolItem> items) {
        Set<Long> unitIds = items.stream().map(QuizQuestionPoolItem::getLectureUnitId).collect(Collectors.toSet());
        if (unitIds.isEmpty() || lectureUnitApi.isEmpty()) {
            return Map.of();
        }
        Map<Long, UnitInfo> infos = new HashMap<>();
        for (LectureUnit unit : lectureUnitApi.get().findAllByIds(unitIds)) {
            Attachment slides = unit instanceof AttachmentVideoUnit videoUnit && videoUnit.getAttachment() != null && videoUnit.getAttachment().isStoredPdf()
                    ? videoUnit.getAttachment()
                    : null;
            Lecture lecture = unit.getLecture();
            infos.put(unit.getId(), new UnitInfo(unit.getName(), lecture == null ? null : lecture.getId(), lecture == null ? null : lecture.getTitle(),
                    slides == null ? null : slides.getLink(), slides == null ? null : slides.getVersion()));
        }
        return infos;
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
     * Replaces the course's Hyperion settings. Whether the course uses only reviewed questions is stored apart from the generation settings and
     * kept when the request omits it.
     *
     * @param courseId the course
     * @param settings the settings to store
     * @return the stored settings
     */
    public HyperionCourseSettingsDTO updateSettings(long courseId, HyperionCourseSettingsDTO settings) {
        Boolean onlyReviewedQuestions = settings.onlyReviewedQuestions();
        if (onlyReviewedQuestions != null && onlyReviewedQuestions != settingsService.usesOnlyReviewedQuestions(courseId)) {
            settingsService.setOnlyReviewedQuestions(courseId, onlyReviewedQuestions);
            if (log.isInfoEnabled()) {
                log.info("Quiz question pool of course [{}]: {} set using only reviewed questions to {}", courseId, currentUser(), onlyReviewedQuestions);
            }
        }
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
     * Turns student practice on or off. Turning it off also cancels opening it once the first pool is complete. Turning it on opens practice at
     * once when the pool holds a question students can practice; without one, students would find nothing to practice, so practice opens once the
     * first pool is complete instead, as setup asks. Practice that is open already stays open. While the course gives students only reviewed
     * questions, no build opens practice: turning it on by hand opens it at once, also before any question is reviewed, and setup
     * ({@code whenPoolComplete}) only records its request, which applies once the course uses every question again.
     *
     * @param courseId         the course
     * @param enabled          whether students may practice using the course's pool
     * @param whenPoolComplete whether setup asks, which opens practice once the first pool is complete rather than by hand
     * @return the stored settings, with the student access and whether practice waits for the first complete pool
     */
    public HyperionCourseSettingsDTO updateStudentPracticeAccess(long courseId, boolean enabled, boolean whenPoolComplete) {
        HyperionCourseSettingsDTO current = settingsService.getManagementSettings(courseId);
        boolean opening = enabled && !Boolean.TRUE.equals(current.studentPracticeEnabled());
        boolean onlyReviewed = Boolean.TRUE.equals(current.onlyReviewedQuestions());
        boolean waitForPool = opening && (onlyReviewed ? whenPoolComplete : !itemRepository.hasPracticeEligibleQuestions(courseId));
        if (waitForPool) {
            settingsService.setOpenStudentPracticeWhenComplete(courseId, true);
        }
        else {
            settingsService.setStudentPracticeEnabled(courseId, enabled);
        }
        if (log.isInfoEnabled()) {
            String waiting = onlyReviewed ? "; the request to open it once the first pool is complete waits while only reviewed questions are used"
                    : "; it opens once the first pool is complete";
            log.info("Quiz question pool of course [{}]: {} set student practice access to {}{}", courseId, currentUser(), enabled, waitForPool ? waiting : "");
        }
        return settingsService.getManagementSettings(courseId);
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
     * it rejected is never used. Excluding a question removes the mark that it is reviewed, so a question used again needs a new review before
     * a course that uses only reviewed questions uses it.
     *
     * @param courseId    the course the question must belong to
     * @param questionId  the pool item
     * @param reviewState {@link QuizQuestionReviewState#EXCLUDED} to exclude the question, {@link QuizQuestionReviewState#PENDING} to use it again
     * @return the updated item
     * @throws EntityNotFoundException  if no such item exists in the course
     * @throws BadRequestAlertException if the filter has not judged the item yet or rejected it
     */
    public QuizQuestionPoolItemDTO updateReviewState(long courseId, long questionId, QuizQuestionReviewState reviewState) {
        QuizQuestionPoolItem item = findAcceptedItemOfCourse(courseId, questionId, "Only questions the filter accepted can be excluded");
        ZonedDateTime now = ZonedDateTime.now();
        if (reviewState == QuizQuestionReviewState.EXCLUDED) {
            itemRepository.exclude(questionId, now);
            item.setReviewerId(null);
            item.setReviewedAt(null);
        }
        else {
            itemRepository.includeAgain(questionId, now);
        }
        item.setReviewState(reviewState);
        item.setUpdatedAt(now);
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} {} question [{}]", courseId, currentUser(), reviewState == QuizQuestionReviewState.EXCLUDED ? "excluded" : "included",
                    questionId);
        }
        return toDTO(courseId, item);
    }

    /**
     * Marks one pool question as reviewed by the current instructor, or removes the mark. Only a question the filter accepted can be marked, and
     * not while it is excluded. The mark names the version of the question the instructor reviewed and is refused when the question changed
     * since, such as by another instructor's edit, so that it never vouches for a question the instructor did not see. A question written for
     * earlier material of its lecture unit is confirmed for the current material by the mark, which removes that tag and its tested lines; it
     * confirms the original as well while the question is not edited.
     * Removing the mark always succeeds and leaves the tag as it is. Neither changes the version of the question, so an edit opened before still
     * saves, and saving it removes the mark again.
     *
     * @param courseId   the course the question must belong to
     * @param questionId the pool item
     * @param reviewed   whether the question is marked as reviewed
     * @param version    the version of the item the instructor reviewed
     * @param reviewerId the instructor
     * @return the updated item
     * @throws EntityNotFoundException  if no such item exists in the course
     * @throws BadRequestAlertException if the filter has not accepted the question, or the question is excluded
     * @throws ConflictException        if the question changed since that version, also while the mark was stored
     */
    public QuizQuestionPoolItemDTO updateReviewed(long courseId, long questionId, boolean reviewed, long version, long reviewerId) {
        QuizQuestionPoolItem item = findAcceptedItemOfCourse(courseId, questionId, "Only questions the filter accepted can be marked as reviewed");
        ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());
        if (reviewed) {
            if (item.getReviewState() == QuizQuestionReviewState.EXCLUDED) {
                throw new BadRequestAlertException("An excluded question cannot be marked as reviewed", "QuizQuestionPool", "excluded");
            }
            // The version also covers the tag: only a change of the material sets it, which increments the version.
            boolean forCurrentMaterial = item.isMaterialChanged();
            if (!Long.valueOf(version).equals(item.getVersion()) || (forCurrentMaterial ? itemRepository.markReviewedForCurrentMaterial(questionId, version, reviewerId, now)
                    : itemRepository.markReviewed(questionId, version, reviewerId, now)) == 0) {
                throw new ConflictException("The question changed since it was loaded", "QuizQuestionPool", "questionChanged");
            }
            if (forCurrentMaterial) {
                // the review also cleared the marks of the earlier material and its tested lines, which only the repository's queries write
                item = itemRepository.findByIdElseThrow(questionId);
            }
            else {
                item.setReviewerId(reviewerId);
                item.setReviewedAt(now);
            }
        }
        else {
            itemRepository.clearReview(questionId, now);
            item.setReviewerId(null);
            item.setReviewedAt(null);
        }
        item.setUpdatedAt(now);
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} {} question [{}]", courseId, currentUser(), reviewed ? "marked as reviewed" : "removed the review mark of", questionId);
        }
        return toDTO(courseId, item);
    }

    /**
     * Replaces a question the filter accepted, in use or excluded, with an instructor's edit, which practice, quiz draws and quiz creation use
     * from then on. The question keeps its type, its tested lines and its competencies, and must pass the checks of a generated question
     * ({@link HyperionQuizQuestionChecks#defectOf}) with the course's range of correct options for a multiple-choice question; neither the filter
     * nor the check of the option lengths judges an instructor's edit. The edit names the version of the item it was made on, and an edit of an
     * item that changed since, such as by another instructor's edit, is refused, so that it overwrites nothing it did not show. The first edit
     * keeps the question as generated and accepted, so that the edit can be reverted, and every edit records who saved it. An edit is written
     * against the current material, so it clears the mark that the question was
     * written for earlier material. An edit is no review: it also removes the mark that the question is reviewed. An edit that changes nothing
     * leaves the question as it is, reviewed or not. Pool questions carry no hints, and the edit has none.
     *
     * @param courseId   the course the question must belong to
     * @param questionId the pool item
     * @param edit       the edited question
     * @param editorId   the editor or instructor who saves the edit
     * @return the updated item
     * @throws EntityNotFoundException  if no such item exists in the course
     * @throws BadRequestAlertException if the filter has not accepted the question, or the edited question fails a check, which the error names
     *                                      as {@code defect} with the course's range of correct options
     * @throws ConflictException        if the item changed since the version the edit was made on, also while the edit was checked
     */
    public QuizQuestionPoolItemDTO editQuestion(long courseId, long questionId, QuizQuestionPoolEditDTO edit, long editorId) {
        QuizQuestionPoolItem item = findItemOfCourse(courseId, questionId);
        if (!item.getVersion().equals(edit.version())) {
            throw new ConflictException("The question changed since it was loaded", "QuizQuestionPool", "questionChanged");
        }
        GeneratedQuizQuestionDTO current = item.getQuestion();
        if (item.getState() != QuizQuestionPoolItemState.FILTERED || !Boolean.TRUE.equals(item.getAccepted()) || current == null) {
            throw new BadRequestAlertException("Only questions the filter accepted can be edited", "QuizQuestionPool", "notAccepted");
        }
        GeneratedQuizQuestionDTO edited = editedQuestion(current.type(), edit);
        HyperionCourseSettings settings = settingsService.getSettings(courseId);
        int minCorrect = settings.multipleChoiceMinCorrectOptions();
        int maxCorrect = settings.multipleChoiceMaxCorrectOptions();
        Optional<HyperionQuizQuestionChecks.Defect> defect = HyperionQuizQuestionChecks.defectOf(edited, Set.of(current.type()), minCorrect, maxCorrect);
        if (defect.isPresent()) {
            throw new BadRequestAlertException("The edited question fails the check " + defect.get(), "QuizQuestionPool", "invalidQuestion",
                    Map.of("defect", defect.get().name(), "minCorrectOptions", minCorrect, "maxCorrectOptions", maxCorrect));
        }
        if (edited.equals(current)) {
            return toDTO(courseId, item);
        }
        GeneratedQuizQuestionDTO original = item.getOriginalQuestion() != null ? item.getOriginalQuestion() : current;
        // the edit clears the mark of earlier material, so the lines a question of earlier material named, which number that material, go with it
        List<String> testedLines = item.isMaterialChanged() ? null : item.getTestedLines();
        if (itemRepository.updateEditedQuestion(questionId, edit.version(), edited, original, testedLines, editorId, ZonedDateTime.now(ZoneId.systemDefault())) == 0) {
            throw new ConflictException("The question changed while it was edited", "QuizQuestionPool", "questionChanged");
        }
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} edited question [{}]", courseId, currentUser(), questionId);
        }
        return toDTO(courseId, itemRepository.findByIdElseThrow(questionId));
    }

    /**
     * Restores the question as generated and accepted in place of an instructor's edit, which forgets its editor. An original written for
     * earlier material of the lecture unit is marked as such again, also when an edit or a review had confirmed the edited question for the
     * current material. Every revert removes the mark that the question is reviewed: saving the edit removed every earlier mark, so a mark left
     * vouches for the edited question, not for the original that the revert restores.
     *
     * @param courseId   the course the question must belong to
     * @param questionId the pool item
     * @param version    the version of the item the instructor confirmed to revert; an edit saved since then is not discarded
     * @return the updated item
     * @throws EntityNotFoundException  if no such item exists in the course
     * @throws BadRequestAlertException if the question is not edited
     * @throws ConflictException        if the item changed since that version
     */
    public QuizQuestionPoolItemDTO revertQuestion(long courseId, long questionId, long version) {
        QuizQuestionPoolItem item = findItemOfCourse(courseId, questionId);
        if (!Long.valueOf(version).equals(item.getVersion())) {
            throw new ConflictException("The question changed since it was loaded", "QuizQuestionPool", "questionChanged");
        }
        GeneratedQuizQuestionDTO original = item.getOriginalQuestion();
        if (item.getEditedAt() == null || original == null) {
            throw new BadRequestAlertException("The question is not edited", "QuizQuestionPool", "notEdited");
        }
        if (itemRepository.revertEditedQuestion(questionId, version, original, ZonedDateTime.now(ZoneId.systemDefault())) == 0) {
            throw new ConflictException("The question changed while it was reverted", "QuizQuestionPool", "questionChanged");
        }
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} reverted question [{}] to the generated one", courseId, currentUser(), questionId);
        }
        return toDTO(courseId, itemRepository.findByIdElseThrow(questionId));
    }

    /** The question of an instructor's edit, of the type of the question it replaces, with explanations left blank dropped. */
    private static GeneratedQuizQuestionDTO editedQuestion(QuizQuestionGenerationType type, QuizQuestionPoolEditDTO edit) {
        List<GeneratedQuizAnswerOptionDTO> options = edit.options().stream()
                .map(option -> new GeneratedQuizAnswerOptionDTO(option.text().strip(), option.correct(), null, blankToNull(option.explanation()))).toList();
        return new GeneratedQuizQuestionDTO(type, edit.title().strip(), edit.questionText(), options, null, blankToNull(edit.explanation()));
    }

    private static @Nullable String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /**
     * Loads one item of the course's pool that holds a question the filter accepted.
     *
     * @throws EntityNotFoundException  if no such item exists in the course
     * @throws BadRequestAlertException if the filter has not judged the item yet or rejected it, with the given message
     */
    private QuizQuestionPoolItem findAcceptedItemOfCourse(long courseId, long questionId, String refusal) {
        QuizQuestionPoolItem item = findItemOfCourse(courseId, questionId);
        if (item.getState() != QuizQuestionPoolItemState.FILTERED || !Boolean.TRUE.equals(item.getAccepted())) {
            throw new BadRequestAlertException(refusal, "QuizQuestionPool", "notAccepted");
        }
        return item;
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
        findItemOfCourse(courseId, questionId);
        whileHoldingTheBuildLease(courseId, () -> itemRepository.deleteById(questionId));
        log.info("Quiz question pool of course [{}]: {} deleted question [{}]", courseId, currentUser(), questionId);
    }

    /**
     * Deletes the items of the course's pool, in every state, that assess at least one of the given competencies, including items that also
     * assess others, and belong to one of the given lecture units; no competency and no lecture unit means every item. The items that assess no
     * competency, those whose generation failed or was given up after it, and the pending ones, go with the competencies their lecture unit is
     * linked to, so that a deletion leaves no failed item of its competencies behind. The next build generates the deleted items anew.
     * <p>
     * The result counts the questions of the pool that went, those the page lists (see {@link QuizQuestionPoolItemRepository#IN_POOL}): the
     * failed, rejected, given-up and pending items go along without being counted, since the page shows none of them.
     *
     * @param courseId       the course
     * @param competencyIds  the competencies to clear, or none for every competency
     * @param lectureUnitIds the lecture units to clear, or none for every lecture unit
     * @return how many questions of the pool were deleted
     * @throws EntityNotFoundException if a lecture unit does not exist in the course
     * @throws ConflictException       if a build of the course is running
     */
    public QuizQuestionPoolDeletionDTO deleteItems(long courseId, Collection<Long> competencyIds, Collection<Long> lectureUnitIds) {
        if (!lectureUnitIds.isEmpty()) {
            requireLectureUnitsOfCourse(courseId, lectureUnitIds);
        }
        long[] questions = new long[1];
        int[] items = new int[1];
        whileHoldingTheBuildLease(courseId, () -> {
            if (competencyIds.isEmpty() && lectureUnitIds.isEmpty()) {
                questions[0] = itemRepository.countPoolQuestionsForCourse(courseId);
                items[0] = itemRepository.deleteAllForCourse(courseId);
            }
            else {
                Set<Long> itemIds = new HashSet<>(itemRepository.findIdsForCourse(courseId, competencyIds, lectureUnitIds));
                if (!competencyIds.isEmpty()) {
                    itemIds.addAll(findIdsWithoutCompetenciesOfLinkedUnits(courseId, competencyIds, lectureUnitIds));
                }
                questions[0] = itemIds.isEmpty() ? 0 : itemRepository.countPoolQuestionsAmong(itemIds);
                items[0] = itemIds.isEmpty() ? 0 : itemRepository.deleteAllByIdIn(itemIds);
            }
        });
        if (log.isInfoEnabled()) {
            log.info("Quiz question pool of course [{}]: {} deleted {} questions, {} items in all, of {}", courseId, currentUser(), questions[0], items[0],
                    deletionScope(competencyIds, lectureUnitIds));
        }
        return new QuizQuestionPoolDeletionDTO(questions[0]);
    }

    /**
     * The items that assess no competency in the lecture units linked to one of the given competencies, within the given lecture units unless
     * there are none: pending items, which assess none yet, items whose generation failed, and items given up after such failures.
     */
    private List<Long> findIdsWithoutCompetenciesOfLinkedUnits(long courseId, Collection<Long> competencyIds, Collection<Long> lectureUnitIds) {
        Set<Long> unitIds = materialService.findLinkedUnitIds(competencyIds).values().stream().flatMap(Set::stream)
                .filter(unitId -> lectureUnitIds.isEmpty() || lectureUnitIds.contains(unitId)).collect(Collectors.toSet());
        return unitIds.isEmpty() ? List.of() : itemRepository.findIdsWithoutCompetenciesOfLectureUnits(courseId, unitIds);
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

    /**
     * Returns the question without the explanation of the question and of every option, as a quiz of a course that shows students no
     * explanations takes it.
     *
     * @param question the stored question, or {@code null}
     * @return the question without explanations, or {@code null}
     */
    static @Nullable GeneratedQuizQuestionDTO withoutExplanations(@Nullable GeneratedQuizQuestionDTO question) {
        if (question == null) {
            return null;
        }
        List<GeneratedQuizAnswerOptionDTO> options = question.options().stream()
                .map(option -> new GeneratedQuizAnswerOptionDTO(option.text(), option.correct(), option.hint(), null)).toList();
        return new GeneratedQuizQuestionDTO(question.type(), question.title(), question.questionText(), options, question.hint(), null);
    }

    /** The titles of the course's competencies, by id. */
    private Map<Long, String> competencyTitles(long courseId) {
        return courseCompetencyApi.map(api -> api.findAllForCourse(courseId)).orElse(Set.of()).stream()
                .collect(Collectors.toMap(CourseCompetency::getId, CourseCompetency::getTitle, (first, second) -> first));
    }

    /** Maps one item to its DTO with the question it holds. */
    private QuizQuestionPoolItemDTO toDTO(long courseId, QuizQuestionPoolItem item) {
        return toDTOs(List.of(item), QuizQuestionPoolItem::getQuestion, competencyTitles(courseId)).getFirst();
    }

    /**
     * Maps items to their DTOs with the competencies each assesses, the name of its lecture unit, the name of the instructor who reviewed it and
     * that of the editor or instructor who saved its last edit. These DTOs go only to editors and instructors.
     *
     * @param items      the items
     * @param questionOf the question to show of an item
     * @param titles     the titles of the course's competencies, by id
     * @return the DTOs in the order of the items
     */
    private List<QuizQuestionPoolItemDTO> toDTOs(List<QuizQuestionPoolItem> items, Function<QuizQuestionPoolItem, @Nullable GeneratedQuizQuestionDTO> questionOf,
            Map<Long, String> titles) {
        Map<Long, Set<Long>> competencyIds = itemRepository.findCompetencyIdsPerItem(items.stream().map(QuizQuestionPoolItem::getId).toList());
        Map<Long, String> reviewerNames = itemRepository
                .findReviewerNamesPerItem(items.stream().filter(item -> item.getReviewedAt() != null && item.getReviewerId() != null).map(QuizQuestionPoolItem::getId).toList());
        Map<Long, String> editorNames = itemRepository
                .findEditorNamesPerItem(items.stream().filter(item -> item.getEditedAt() != null && item.getEditorId() != null).map(QuizQuestionPoolItem::getId).toList());
        Map<Long, UnitInfo> units = unitInfosOf(items);
        UnitInfo unknown = new UnitInfo(null, null, null, null, null);
        return items.stream()
                .map(item -> toDTO(item, questionOf.apply(item),
                        competencyIds.getOrDefault(item.getId(), Set.of()).stream().map(id -> new QuizQuestionPoolCompetencyDTO(id, titles.get(id))).toList(),
                        units.getOrDefault(item.getLectureUnitId(), unknown), reviewerNames.get(item.getId()), editorNames.get(item.getId())))
                .toList();
    }

    private static QuizQuestionPoolItemDTO toDTO(QuizQuestionPoolItem item, @Nullable GeneratedQuizQuestionDTO question, List<QuizQuestionPoolCompetencyDTO> competencies,
            UnitInfo unit, @Nullable String reviewerName, @Nullable String editorName) {
        // the pages a question of earlier material names number that material, not the stored PDF
        List<Integer> testedPages = unit.slidesLink() == null || item.isMaterialChanged() ? List.of() : testedPagesOf(item);
        return new QuizQuestionPoolItemDTO(item.getId(), competencies, item.getLectureUnitId(), unit.name(), item.getLanguage(), item.getQuestionType(), item.getDifficulty(),
                item.getReviewState(), item.getReviewedAt(), reviewerName, isOnFigureDescription(item), question, item.getGeneratorModel(), item.getJudgeModel(),
                item.getUpdatedAt(), item.getEditedAt(), editorName, item.isMaterialChanged(), unit.lectureId(), unit.lectureTitle(), testedPages,
                testedPages.isEmpty() ? null : unit.slidesLink(), testedPages.isEmpty() ? null : unit.slidesVersion(), item.getVersion());
    }

    /**
     * The pages of the unit's PDF the question tests, ascending and each once: the page of every line it names, such as 14 for {@code p14.3},
     * the figure description {@code p14.i1} or the speech {@code p14.t2}.
     */
    private static List<Integer> testedPagesOf(QuizQuestionPoolItem item) {
        if (item.getTestedLines() == null) {
            return List.of();
        }
        return item.getTestedLines().stream().map(HyperionQuizQuestionPoolMaterial::slidePageOf).filter(Objects::nonNull).distinct().sorted().toList();
    }

    /** Whether the question tests a sentence of the description of a figure, such as {@code p11.i1}, which reviewers should check against the slide. */
    private static boolean isOnFigureDescription(QuizQuestionPoolItem item) {
        return item.getTestedLines() != null && item.getTestedLines().stream().anyMatch(HyperionQuizQuestionPoolMaterial::isFigureLine);
    }
}

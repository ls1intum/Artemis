package de.tum.cit.aet.artemis.globalsearch.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import org.awaitility.core.ConditionTimeoutException;
import org.awaitility.core.ThrowingRunnable;
import org.awaitility.pollinterval.PollInterval;
import org.testcontainers.DockerClientFactory;

import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateUuidUtil;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import io.weaviate.client6.v1.api.collections.query.Filter;
import io.weaviate.client6.v1.internal.Timeout;

/**
 * Utility class for Weaviate-related assertions in integration tests.
 * Provides helper methods to query Weaviate and verify that exercise metadata
 * was correctly stored, updated, or deleted.
 */
public final class WeaviateTestUtil {

    private WeaviateTestUtil() {
        // Utility class
    }

    /**
     * The response timeout of one Weaviate REST call. The outbox dispatcher writes every row through the REST data API
     * ({@code exists}, then {@code insert} or {@code replace}), and the production client in
     * {@code WeaviateClientConfiguration} does not override the Weaviate client's default, whose query timeout is 60 s
     * (client6 6.3.1, {@code Timeout()} = 30 s init, 60 s query, 120 s insert; the 120 s insert timeout only governs
     * gRPC batch inserts, which the dispatcher does not use). A write that hangs therefore blocks the single dispatcher
     * thread for up to this long before it fails.
     */
    static final Duration WEAVIATE_REST_TIMEOUT = Duration.ofSeconds(60);

    /**
     * Reads the response timeout that the Weaviate client applies to a REST call when nothing overrides it, so that a
     * test can check {@link #WEAVIATE_REST_TIMEOUT} against it.
     *
     * @return the default query timeout of the client in seconds
     */
    static Duration weaviateClientDefaultRestTimeout() {
        return Duration.ofSeconds(new Timeout().querySeconds());
    }

    /**
     * Delay before the first retry of a failed outbox write ({@code WeaviateOutboxProperties#baseBackoffSeconds}
     * default; the tests do not override it).
     */
    static final Duration OUTBOX_BASE_BACKOFF = Duration.ofSeconds(10);

    /**
     * Cadence of the safety-net drain tick ({@code WeaviateOutboxProperties#drainIntervalSeconds} default). A retry that
     * has become due is picked up by the next tick, because only the enqueue nudge starts a drain outside the schedule.
     */
    static final Duration OUTBOX_DRAIN_TICK = Duration.ofSeconds(5);

    /**
     * Slack for the successful write itself, the database round trips around it and a loaded machine.
     */
    private static final Duration INDEXING_MARGIN = Duration.ofSeconds(15);

    /**
     * How long a test waits for the outbox dispatcher to apply a write to Weaviate and for the result to become
     * visible, which is 150 seconds.
     * <p>
     * It is the worst case of the dispatcher's own recovery, not a guess: the dispatcher is a single sequential
     * writer, so the awaited row can sit behind one write that hangs for a full {@link #WEAVIATE_REST_TIMEOUT}, then
     * its own first attempt can hang for the same time and fail, after which it is retried after
     * {@link #OUTBOX_BASE_BACKOFF} at the next {@link #OUTBOX_DRAIN_TICK}, and the retry needs the
     * {@link #INDEXING_MARGIN}. The 30 s that every await used before is below that, and a CI run showed the
     * dispatcher applying nothing for 35 s on a loaded machine and then everything within a second. A longer ceiling
     * costs nothing when the write arrives early, because the await returns as soon as the condition holds.
     */
    public static final Duration INDEXING_TIMEOUT = WEAVIATE_REST_TIMEOUT.multipliedBy(2).plus(OUTBOX_BASE_BACKOFF).plus(OUTBOX_DRAIN_TICK).plus(INDEXING_MARGIN);

    /**
     * Polls quickly at first and backs off, but never waits longer than this between two checks, so a condition that
     * becomes true late in the {@link #INDEXING_TIMEOUT} is still seen close to the moment it does. Most writes arrive
     * within a fraction of a second, so the first checks follow each other closely.
     */
    static final Duration MAX_POLL_INTERVAL = Duration.ofSeconds(2);

    static final PollInterval BOUNDED_BACKOFF_POLL_INTERVAL = (pollCount, previousInterval) -> {
        if (pollCount == 1) {
            return Duration.ofMillis(20);
        }
        Duration nextInterval = previousInterval.multipliedBy(3).dividedBy(2);
        return nextInterval.compareTo(MAX_POLL_INTERVAL) > 0 ? MAX_POLL_INTERVAL : nextInterval;
    };

    /**
     * Marks the Awaitility poll thread that is currently evaluating an {@link #awaitIndexing} assertion. Awaitility
     * runs the assertion on its own thread, so the flag is set on that thread, around the assertion, and not on the
     * thread that called {@link #awaitIndexing}.
     */
    private static final ThreadLocal<Boolean> INSIDE_INDEXING_WAIT = new ThreadLocal<>();

    /**
     * Waits until the given assertion holds, for at most {@link #INDEXING_TIMEOUT}. Use it for everything that depends
     * on the outbox dispatcher having applied a write to Weaviate.
     * <p>
     * The wait is reentrant: the {@code assert...InWeaviate} helpers of this class await on their own, so a call made
     * from inside the assertion of an outer wait (for example a lambda that calls several of them next to an independent check)
     * runs its assertion directly. All nested checks then share the one deadline of the outer wait, and the failure of
     * a nested check is reported through the outer timeout message instead of after a second full wait.
     * <p>
     * When the wait times out the failure says what the dispatcher was doing at that moment (see
     * {@link #describeOutboxDispatcher()}), so a slow Weaviate write can be told apart from a write that was never
     * enqueued.
     *
     * @param assertion the assertion that holds once the write is visible; it may throw any exception
     */
    public static void awaitIndexing(ThrowingRunnable assertion) {
        awaitIndexing(INDEXING_TIMEOUT, assertion);
    }

    /**
     * Same as {@link #awaitIndexing(ThrowingRunnable)} with an explicit ceiling, so that the behavior of the wait itself
     * can be tested without waiting for {@link #INDEXING_TIMEOUT}.
     *
     * @param timeout   the longest time to wait for the assertion to hold
     * @param assertion the assertion that holds once the write is visible; it may throw any exception
     */
    static void awaitIndexing(Duration timeout, ThrowingRunnable assertion) {
        if (isInsideIndexingWait()) {
            // already inside the assertion of an outer wait: do not start a second wait with its own full ceiling
            try {
                assertion.run();
            }
            catch (Error | RuntimeException e) {
                throw e;
            }
            catch (Throwable e) {
                throw new AssertionError(e.getMessage(), e);
            }
            return;
        }
        try {
            await().atMost(timeout).pollInterval(BOUNDED_BACKOFF_POLL_INTERVAL).untilAsserted(() -> runMarked(assertion));
        }
        catch (ConditionTimeoutException timedOut) {
            throw new AssertionError(timedOut.getMessage() + System.lineSeparator() + describeOutboxDispatcher(), timedOut);
        }
    }

    /**
     * Runs the assertion of a top-level wait with the nested-wait marker set on the current thread and removes the
     * marker afterwards, whether the assertion passes or fails. Awaitility calls it on its poll thread. It is a
     * separate method so that the cleanup can be tested on the test thread, where a leaked marker is observable.
     *
     * @param assertion the assertion of the top-level wait
     * @throws Throwable whatever the assertion throws
     */
    static void runMarked(ThrowingRunnable assertion) throws Throwable {
        INSIDE_INDEXING_WAIT.set(Boolean.TRUE);
        try {
            assertion.run();
        }
        finally {
            INSIDE_INDEXING_WAIT.remove();
        }
    }

    /**
     * Tells whether the current thread is evaluating the assertion of a top-level {@link #awaitIndexing} wait.
     *
     * @return {@code true} while {@link #runMarked} is on the stack of this thread
     */
    static boolean isInsideIndexingWait() {
        return INSIDE_INDEXING_WAIT.get() != null;
    }

    /**
     * Describes what the outbox dispatcher is doing right now by looking for threads that are executing inside it. A
     * thread parked in a Weaviate call means one write is slow or hung and everything queued behind it waits; no
     * such thread means the dispatcher is idle, so the awaited row was never enqueued, is deferred by retry backoff
     * after a failed write, or no drain was triggered.
     */
    private static String describeOutboxDispatcher() {
        return describeDispatcherThreads("WeaviateOutboxDispatcher");
    }

    /**
     * Implementation of {@link #describeOutboxDispatcher()} with the class name fragment that identifies the dispatcher
     * on a stack, so the idle and the busy description can be tested without depending on the real dispatcher of
     * other tests that share the JVM.
     *
     * @param dispatcher the fragment of the dispatcher's class name to look for in the stack frames of all threads
     * @return the description of what the dispatcher is doing
     */
    static String describeDispatcherThreads(String dispatcher) {
        String busyThreads = Thread.getAllStackTraces().entrySet().stream()
                .filter(entry -> Arrays.stream(entry.getValue()).anyMatch(frame -> frame.getClassName().contains(dispatcher)))
                .map(entry -> "Thread \"" + entry.getKey().getName() + "\" (" + entry.getKey().getState() + ") is inside the dispatcher:" + System.lineSeparator()
                        + Arrays.stream(entry.getValue()).limit(15).map(frame -> "    at " + frame).collect(Collectors.joining(System.lineSeparator())))
                .collect(Collectors.joining(System.lineSeparator()));
        if (busyThreads.isEmpty()) {
            return "Outbox dispatcher state at timeout: no thread is executing it, so it is idle (the awaited row was not enqueued, is deferred by retry backoff after a failed write, "
                    + "or no drain was triggered).";
        }
        return "Outbox dispatcher state at timeout: busy, a slow Weaviate write holds the single dispatcher thread and every later row waits behind it." + System.lineSeparator()
                + busyThreads;
    }

    /**
     * Returns {@code true} when Weaviate assertions should be skipped because
     * Docker is not available on the current machine.
     * If Docker IS available but the service is {@code null}, this method fails
     * the test with a descriptive error instead of silently skipping.
     */
    public static boolean shouldSkipWeaviateAssertions(WeaviateService weaviateService) {
        if (weaviateService != null) {
            return false;
        }
        if (!DockerClientFactory.instance().isDockerAvailable()) {
            return true;
        }
        throw new AssertionError("WeaviateService is null even though Docker is available — the Weaviate Testcontainer should be running. "
                + "Check that the Weaviate container started successfully and that artemis.weaviate.enabled is set to true.");
    }

    /**
     * Directly inserts (or replaces) a row in the {@code SearchableEntities} collection, bypassing the outbox and its
     * dispatch-time re-derivation. Use this to set up Weaviate rows for tests of the bulk-delete filters, which operate
     * purely on Weaviate state and must not depend on a backing database entity existing for a synthetic id.
     *
     * @param weaviateService the Weaviate service
     * @param type            the {@code SearchableEntitySchema.TypeValues} discriminator
     * @param entityId        the entity id (used to derive the deterministic object UUID)
     * @param properties      the property map to store
     */
    public static void seedRow(WeaviateService weaviateService, String type, long entityId, Map<String, Object> properties) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        String uuid = WeaviateUuidUtil.deterministicUuid(type, entityId);
        if (collection.data.exists(uuid)) {
            collection.data.replace(uuid, r -> r.properties(properties));
        }
        else {
            collection.data.insert(properties, obj -> obj.uuid(uuid));
        }
    }

    /**
     * Queries Weaviate for the exercise with the given ID and returns its properties,
     * or {@code null} if no exercise was found.
     * Returns {@code null} without querying if Docker is not available.
     * Fails the test if Docker is available but WeaviateService is null.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param exerciseId      the ID of the exercise to look up
     * @return the exercise properties map, or {@code null} if not found or Docker unavailable
     */
    public static Map<String, Object> queryExerciseProperties(WeaviateService weaviateService, long exerciseId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.EXERCISE),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(exerciseId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Waits until the exercise is present in Weaviate, without asserting on any of its properties.
     * <p>
     * Indexing runs asynchronously, so a test that indexes an exercise and then deletes its course needs this barrier:
     * without it the upsert can land after the deletion has already swept the collection, leaving behind a row that
     * the deletion can no longer remove and that the test then reports as a cleanup failure.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param exerciseId      the ID of the exercise that should be indexed
     */
    public static void awaitExerciseInWeaviate(WeaviateService weaviateService, long exerciseId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, exerciseId);
            assertThat(properties).as("Exercise %d should be indexed in Weaviate before its course is deleted", exerciseId).isNotNull();
        });
    }

    /**
     * Asserts that the exercise exists in Weaviate and its core properties match the given exercise.
     * Skips if Docker is not available. Fails if Docker is available but WeaviateService is null.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param exercise        the exercise whose metadata should be verified in Weaviate
     */
    public static void assertExerciseExistsInWeaviate(WeaviateService weaviateService, Exercise exercise) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, exercise.getId());
            assertThat(properties).as("Exercise %d should exist in Weaviate", exercise.getId()).isNotNull();

            assertThat(properties.get(SearchableEntitySchema.Properties.TITLE)).isEqualTo(exercise.getTitle());
            assertThat(properties.get(SearchableEntitySchema.Properties.EXERCISE_TYPE)).isEqualTo(exercise.getExerciseType().getValue());
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.ENTITY_ID)).longValue()).isEqualTo(exercise.getId());

            Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.COURSE_ID)).longValue()).isEqualTo(course.getId());

            assertDateProperty(properties, SearchableEntitySchema.Properties.RELEASE_DATE, exercise.getReleaseDate());
            assertDateProperty(properties, SearchableEntitySchema.Properties.START_DATE, exercise.getStartDate());
            assertDateProperty(properties, SearchableEntitySchema.Properties.DUE_DATE, exercise.getDueDate());
        });
    }

    /**
     * Asserts that the exercise exists in Weaviate and verifies programming-specific properties.
     *
     * @param weaviateService     the Weaviate service to query
     * @param programmingExercise the programming exercise whose metadata should be verified in Weaviate
     */
    public static void assertProgrammingExerciseExistsInWeaviate(WeaviateService weaviateService, ProgrammingExercise programmingExercise) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        assertExerciseExistsInWeaviate(weaviateService, programmingExercise);

        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, programmingExercise.getId());
            assertThat(properties).isNotNull();
            if (programmingExercise.getProgrammingLanguage() != null) {
                assertThat(properties.get(SearchableEntitySchema.Properties.PROGRAMMING_LANGUAGE)).isEqualTo(programmingExercise.getProgrammingLanguage().name());
            }
            if (programmingExercise.getProjectType() != null) {
                assertThat(properties.get(SearchableEntitySchema.Properties.PROJECT_TYPE)).isEqualTo(programmingExercise.getProjectType().name());
            }
        });
    }

    /**
     * Asserts that the exercise exists in Weaviate and verifies modeling-specific properties.
     *
     * @param weaviateService  the Weaviate service to query
     * @param modelingExercise the modeling exercise whose metadata should be verified in Weaviate
     */
    public static void assertModelingExerciseExistsInWeaviate(WeaviateService weaviateService, ModelingExercise modelingExercise) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        assertExerciseExistsInWeaviate(weaviateService, modelingExercise);

        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, modelingExercise.getId());
            assertThat(properties).isNotNull();
            if (modelingExercise.getDiagramType() != null) {
                assertThat(properties.get(SearchableEntitySchema.Properties.DIAGRAM_TYPE)).isEqualTo(modelingExercise.getDiagramType().name());
            }
        });
    }

    /**
     * Asserts that the exercise exists in Weaviate and verifies quiz-specific properties.
     *
     * @param weaviateService the Weaviate service to query
     * @param quizExercise    the quiz exercise whose metadata should be verified in Weaviate
     */
    public static void assertQuizExerciseExistsInWeaviate(WeaviateService weaviateService, QuizExercise quizExercise) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        assertExerciseExistsInWeaviate(weaviateService, quizExercise);

        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, quizExercise.getId());
            assertThat(properties).isNotNull();
            if (quizExercise.getQuizMode() != null) {
                assertThat(properties.get(SearchableEntitySchema.Properties.QUIZ_MODE)).isEqualTo(quizExercise.getQuizMode().name());
            }
            if (quizExercise.getDuration() != null) {
                assertThat(((Number) properties.get(SearchableEntitySchema.Properties.QUIZ_DURATION)).intValue()).isEqualTo(quizExercise.getDuration());
            }
        });
    }

    /**
     * Asserts that the exercise exists in Weaviate and verifies file-upload-specific properties.
     *
     * @param weaviateService    the Weaviate service to query
     * @param fileUploadExercise the file upload exercise whose metadata should be verified in Weaviate
     */
    public static void assertFileUploadExerciseExistsInWeaviate(WeaviateService weaviateService, FileUploadExercise fileUploadExercise) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        assertExerciseExistsInWeaviate(weaviateService, fileUploadExercise);

        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, fileUploadExercise.getId());
            assertThat(properties).isNotNull();
            if (fileUploadExercise.getFilePattern() != null) {
                assertThat(properties.get(SearchableEntitySchema.Properties.FILE_PATTERN)).isEqualTo(fileUploadExercise.getFilePattern());
            }
        });
    }

    /**
     * Asserts that the exercise exists in Weaviate and its exam date properties match the given exam.
     * Skips if Docker is not available. Fails if Docker is available but WeaviateService is null.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param exerciseId      the ID of the exercise to verify
     * @param exam            the exam whose dates should be reflected in Weaviate
     */
    public static void assertExerciseExamDatesInWeaviate(WeaviateService weaviateService, long exerciseId, Exam exam) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, exerciseId);
            assertThat(properties).as("Exercise %d should exist in Weaviate", exerciseId).isNotNull();

            assertThat(properties.get(SearchableEntitySchema.Properties.IS_EXAM_EXERCISE)).isEqualTo(true);
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.EXAM_ID)).longValue()).isEqualTo(exam.getId());

            assertDateProperty(properties, SearchableEntitySchema.Properties.EXAM_VISIBLE_DATE, exam.getVisibleDate());
            assertDateProperty(properties, SearchableEntitySchema.Properties.EXAM_START_DATE, exam.getStartDate());
            assertDateProperty(properties, SearchableEntitySchema.Properties.EXAM_END_DATE, exam.getEndDate());
        });
    }

    /**
     * Asserts that a Weaviate date property matches the expected ZonedDateTime value.
     * Both values are reduced to an instant, so the stored offset does not matter.
     */
    private static void assertDateProperty(Map<String, Object> properties, String propertyName, ZonedDateTime expected) {
        if (expected == null) {
            return;
        }
        // Weaviate may return DATE properties as OffsetDateTime, ZonedDateTime, or String depending on the client version.
        Object actualValue = properties.get(propertyName);
        Instant actual = switch (actualValue) {
            case OffsetDateTime offsetDateTime -> offsetDateTime.toInstant();
            case ZonedDateTime zonedDateTime -> zonedDateTime.toInstant();
            case String actualString -> OffsetDateTime.parse(actualString, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant();
            case null -> throw new AssertionError("Property " + propertyName + " is missing");
            default -> throw new AssertionError("Property " + propertyName + " has unexpected type: " + actualValue.getClass());
        };

        // The value read back from Weaviate can differ from the in-memory value by sub-second rounding, e.g. 12:00:09.992 comes back as 12:00:10.
        // Allow one second of tolerance. Comparing second-truncated string prefixes instead would fail whenever the rounding crosses a second boundary.
        assertThat(actual).as("Property %s should match expected date", propertyName).isCloseTo(expected.toInstant(), within(1, ChronoUnit.SECONDS));
    }

    // -- Lecture utilities --

    /**
     * Queries Weaviate for the lecture with the given ID and returns its properties,
     * or {@code null} if no lecture was found.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param lectureId       the ID of the lecture to look up
     * @return the lecture properties map, or {@code null} if not found or Docker unavailable
     */
    public static Map<String, Object> queryLectureProperties(WeaviateService weaviateService, long lectureId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.LECTURE),
                        Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.LECTURE_UNIT).not(),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(lectureId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the lecture exists in Weaviate and its core properties match the given lecture.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param lecture         the lecture whose metadata should be verified in Weaviate
     */
    public static void assertLectureExistsInWeaviate(WeaviateService weaviateService, Lecture lecture) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryLectureProperties(weaviateService, lecture.getId());
            assertThat(properties).as("Lecture %d should exist in Weaviate", lecture.getId()).isNotNull();

            assertThat(properties.get(SearchableEntitySchema.Properties.TITLE)).isEqualTo(lecture.getTitle());
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.ENTITY_ID)).longValue()).isEqualTo(lecture.getId());

            Course course = lecture.getCourse();
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.COURSE_ID)).longValue()).isEqualTo(course.getId());
        });
    }

    /**
     * Asserts that no lecture with the given ID exists in Weaviate.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param lectureId       the ID of the lecture that should not exist
     */
    public static void assertLectureNotInWeaviate(WeaviateService weaviateService, long lectureId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryLectureProperties(weaviateService, lectureId);
            assertThat(properties).as("Lecture %d should not exist in Weaviate", lectureId).isNull();
        });
    }

    /**
     * Asserts that no exercise with the given ID exists in Weaviate.
     * Skips if Docker is not available. Fails if Docker is available but WeaviateService is null.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param exerciseId      the ID of the exercise that should not exist
     */
    public static void assertExerciseNotInWeaviate(WeaviateService weaviateService, long exerciseId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryExerciseProperties(weaviateService, exerciseId);
            assertThat(properties).as("Exercise %d should not exist in Weaviate", exerciseId).isNull();
        });
    }

    /**
     * Counts how many rows exist in Weaviate for the given {@code (type, entityId)} pair.
     * Useful for detecting duplicate rows caused by race conditions.
     *
     * @param weaviateService the Weaviate service to query
     * @param type            the entity type (use constants from {@link SearchableEntitySchema.TypeValues})
     * @param entityId        the entity id
     * @return the number of matching rows
     */
    public static int countRowsForEntity(WeaviateService weaviateService, String type, long entityId) throws Exception {
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query.fetchObjects(query -> query
                .filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(type), Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(entityId)))
                .limit(100));
        return response.objects().size();
    }

    // -- Exam utilities --

    /**
     * Queries Weaviate for the exam with the given ID and returns its properties,
     * or {@code null} if no exam was found.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param examId          the ID of the exam to look up
     * @return the exam properties map, or {@code null} if not found or Docker unavailable
     */
    public static Map<String, Object> queryExamProperties(WeaviateService weaviateService, long examId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.EXAM),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(examId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the exam exists in Weaviate.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param examId          the ID of the exam that should exist
     */
    public static void assertExamExistsInWeaviate(WeaviateService weaviateService, long examId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryExamProperties(weaviateService, examId);
            assertThat(properties).as("Exam %d should exist in Weaviate", examId).isNotNull();
        });
    }

    /**
     * Asserts that no exam with the given ID exists in Weaviate.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param examId          the ID of the exam that should not exist
     */
    public static void assertExamNotInWeaviate(WeaviateService weaviateService, long examId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryExamProperties(weaviateService, examId);
            assertThat(properties).as("Exam %d should not exist in Weaviate", examId).isNull();
        });
    }

    // -- Lecture unit utilities --

    /**
     * Queries Weaviate for the lecture unit with the given ID and returns its properties,
     * or {@code null} if no lecture unit was found.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param lectureUnitId   the ID of the lecture unit to look up
     * @return the lecture unit properties map, or {@code null} if not found or Docker unavailable
     */
    public static Map<String, Object> queryLectureUnitProperties(WeaviateService weaviateService, long lectureUnitId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.LECTURE_UNIT),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(lectureUnitId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the lecture unit exists in Weaviate.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param lectureUnitId   the ID of the lecture unit that should exist
     */
    public static void assertLectureUnitExistsInWeaviate(WeaviateService weaviateService, long lectureUnitId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryLectureUnitProperties(weaviateService, lectureUnitId);
            assertThat(properties).as("Lecture unit %d should exist in Weaviate", lectureUnitId).isNotNull();
        });
    }

    /**
     * Asserts that no lecture unit with the given ID exists in Weaviate.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param lectureUnitId   the ID of the lecture unit that should not exist
     */
    public static void assertLectureUnitNotInWeaviate(WeaviateService weaviateService, long lectureUnitId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryLectureUnitProperties(weaviateService, lectureUnitId);
            assertThat(properties).as("Lecture unit %d should not exist in Weaviate", lectureUnitId).isNull();
        });
    }

    // -- FAQ utilities --

    /**
     * Queries Weaviate for the FAQ with the given ID and returns its properties,
     * or {@code null} if no FAQ was found.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param faqId           the ID of the FAQ to look up
     * @return the FAQ properties map, or {@code null} if not found or Docker unavailable
     */
    public static Map<String, Object> queryFaqProperties(WeaviateService weaviateService, long faqId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.FAQ),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(faqId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the FAQ exists in Weaviate and its core properties match the given FAQ.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param faqId           the ID of the FAQ that should exist
     */
    public static void assertFaqExistsInWeaviate(WeaviateService weaviateService, long faqId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryFaqProperties(weaviateService, faqId);
            assertThat(properties).as("FAQ %d should exist in Weaviate", faqId).isNotNull();
        });
    }

    /**
     * Asserts that no FAQ with the given ID exists in Weaviate.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param faqId           the ID of the FAQ that should not exist
     */
    public static void assertFaqNotInWeaviate(WeaviateService weaviateService, long faqId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryFaqProperties(weaviateService, faqId);
            assertThat(properties).as("FAQ %d should not exist in Weaviate", faqId).isNull();
        });
    }

    // -- Channel utilities --

    /**
     * Queries Weaviate for the channel with the given ID and returns its properties,
     * or {@code null} if no channel was found.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param channelId       the ID of the channel to look up
     * @return the channel properties map, or {@code null} if not found or Docker unavailable
     */
    public static Map<String, Object> queryChannelProperties(WeaviateService weaviateService, long channelId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.CHANNEL),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(channelId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the channel exists in Weaviate and its core properties match the given channel.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param channel         the channel whose metadata should be verified in Weaviate
     */
    public static void assertChannelExistsInWeaviate(WeaviateService weaviateService, Channel channel) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryChannelProperties(weaviateService, channel.getId());
            assertThat(properties).as("Channel %d should exist in Weaviate", channel.getId()).isNotNull();

            assertThat(properties.get(SearchableEntitySchema.Properties.TITLE)).isEqualTo(channel.getName());
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.ENTITY_ID)).longValue()).isEqualTo(channel.getId());

            Course course = channel.getCourse();
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.COURSE_ID)).longValue()).isEqualTo(course.getId());

            assertThat(properties.get(SearchableEntitySchema.Properties.CHANNEL_IS_COURSE_WIDE)).isEqualTo(channel.getIsCourseWide());
            assertThat(properties.get(SearchableEntitySchema.Properties.CHANNEL_IS_PUBLIC)).isEqualTo(channel.getIsPublic());
        });
    }

    /**
     * Asserts that no channel with the given ID exists in Weaviate.
     *
     * @param weaviateService the Weaviate service to query (may be {@code null} if Docker is unavailable)
     * @param channelId       the ID of the channel that should not exist
     */
    public static void assertChannelNotInWeaviate(WeaviateService weaviateService, long channelId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryChannelProperties(weaviateService, channelId);
            assertThat(properties).as("Channel %d should not exist in Weaviate", channelId).isNull();
        });
    }

    // -- Course utilities --

    /**
     * Queries Weaviate for the course with the given ID and returns its properties,
     * or {@code null} if no course was found.
     */
    public static Map<String, Object> queryCourseProperties(WeaviateService weaviateService, long courseId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.COURSE),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(courseId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the course exists in Weaviate and its core properties match.
     */
    public static void assertCourseExistsInWeaviate(WeaviateService weaviateService, Course course) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryCourseProperties(weaviateService, course.getId());
            assertThat(properties).as("Course %d should exist in Weaviate", course.getId()).isNotNull();

            assertThat(properties.get(SearchableEntitySchema.Properties.TITLE)).isEqualTo(course.getTitle());
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.ENTITY_ID)).longValue()).isEqualTo(course.getId());
            assertThat(((Number) properties.get(SearchableEntitySchema.Properties.COURSE_ID)).longValue()).isEqualTo(course.getId());
        });
    }

    /**
     * Asserts that no course with the given ID exists in Weaviate.
     */
    public static void assertCourseNotInWeaviate(WeaviateService weaviateService, long courseId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryCourseProperties(weaviateService, courseId);
            assertThat(properties).as("Course %d should not exist in Weaviate", courseId).isNull();
        });
    }

    // -- Post utilities --

    /**
     * Queries Weaviate for the post with the given ID and returns its properties,
     * or {@code null} if no post was found.
     */
    public static Map<String, Object> queryPostProperties(WeaviateService weaviateService, long postId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        // `type` uses Weaviate's default WORD tokenization, so "answer_post" carries the token "post" and a bare
        // type == "post" filter also matches answer posts. Without the NotEqual guard this helper reports an unrelated
        // answer post that happens to share the numeric id, which is a false failure that depends on id allocation.
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.POST),
                        Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.ANSWER_POST).not(),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(postId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the post exists in Weaviate.
     */
    public static void assertPostExistsInWeaviate(WeaviateService weaviateService, long postId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryPostProperties(weaviateService, postId);
            assertThat(properties).as("Post %d should exist in Weaviate", postId).isNotNull();
        });
    }

    /**
     * Asserts that no post with the given ID exists in Weaviate.
     */
    public static void assertPostNotInWeaviate(WeaviateService weaviateService, long postId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryPostProperties(weaviateService, postId);
            assertThat(properties).as("Post %d should not exist in Weaviate", postId).isNull();
        });
    }

    // -- Answer Post utilities --

    /**
     * Queries Weaviate for the answer post with the given ID and returns its properties,
     * or {@code null} if no answer post was found.
     */
    public static Map<String, Object> queryAnswerPostProperties(WeaviateService weaviateService, long answerPostId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return null;
        }
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        var response = collection.query
                .fetchObjects(query -> query.filters(Filter.and(Filter.property(SearchableEntitySchema.Properties.TYPE).eq(SearchableEntitySchema.TypeValues.ANSWER_POST),
                        Filter.property(SearchableEntitySchema.Properties.ENTITY_ID).eq(answerPostId))).limit(1));
        if (response.objects().isEmpty()) {
            return null;
        }
        return response.objects().getFirst().properties();
    }

    /**
     * Asserts that the answer post exists in Weaviate.
     */
    public static void assertAnswerPostExistsInWeaviate(WeaviateService weaviateService, long answerPostId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryAnswerPostProperties(weaviateService, answerPostId);
            assertThat(properties).as("Answer post %d should exist in Weaviate", answerPostId).isNotNull();
        });
    }

    /**
     * Asserts that no answer post with the given ID exists in Weaviate.
     */
    public static void assertAnswerPostNotInWeaviate(WeaviateService weaviateService, long answerPostId) throws Exception {
        if (shouldSkipWeaviateAssertions(weaviateService)) {
            return;
        }
        awaitIndexing(() -> {
            var properties = queryAnswerPostProperties(weaviateService, answerPostId);
            assertThat(properties).as("Answer post %d should not exist in Weaviate", answerPostId).isNull();
        });
    }
}

package de.tum.cit.aet.artemis.globalsearch;

import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertChannelExistsInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertChannelNotInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExamExistsInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExerciseExistsInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertLectureExistsInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.awaitIndexing;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.queryChannelProperties;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.ExerciseGroupRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.GlobalSearchResultDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ChannelSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExamSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExerciseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.LectureSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.repository.WeaviateOutboxRepository;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityIndexRebuildService;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateUuidUtil;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateObject;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTest;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

/**
 * Integration tests for {@link de.tum.cit.aet.artemis.globalsearch.web.ExerciseWeaviateResource}
 * verifying role-based access control for exercise search endpoints.
 * <p>
 * Tests verify:
 * - Students cannot see exam exercises before the exam has started
 * - Students can see exam exercises once the exam has started (ongoing or ended)
 * - Students cannot see unreleased exercises
 * - Tutors cannot see exam exercises before the exam has ended
 * - Tutors can see exam exercises after the exam has ended
 * - Editors and instructors can see all exercises at any time
 * - The {@code isAtLeastTutor} metadata flag is set for staff (TA/editor/instructor) on ended exam exercises
 */
@EnabledIf("isWeaviateEnabled")
class ExerciseWeaviateResourceIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "exweaviateres";

    // Deliberately unique, non-dictionary token so that BM25 tokenization never
    // collides with titles created by other Weaviate test classes (e.g. "weaviate-wt-test").
    // Must NOT contain "weaviate" or any other substring shared with other test data.
    private static final String SEARCH_PREFIX = "Zvk9ExRes";

    @Autowired
    private SearchableEntityWeaviateService searchableEntityWeaviateService;

    @Autowired
    private ChannelService channelService;

    @Autowired
    private SearchableEntityIndexRebuildService rebuildService;

    @Autowired
    private WeaviateService weaviateService;

    @Autowired
    private WeaviateOutboxRepository weaviateOutboxRepository;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private LectureTestRepository lectureTestRepository;

    @Autowired
    private ExamRepository examRepository;

    @Autowired
    private ExerciseGroupRepository exerciseGroupRepository;

    @Autowired
    private ExamUtilService examUtilService;

    private Course course;

    private ProgrammingExercise releasedExercise;

    private ProgrammingExercise unreleasedExercise;

    private TextExercise notStartedExamExercise;

    private TextExercise ongoingExamExercise;

    private TextExercise endedExamExercise;

    private ProgrammingExercise endedExamAutoAssessmentProgrammingExercise;

    private ProgrammingExercise endedExamSemiAutoAssessmentProgrammingExercise;

    private Exam ongoingExam;

    private Exam endedExam;

    private Lecture lecture;

    static boolean isWeaviateEnabled() {
        return weaviateContainer != null && weaviateContainer.isRunning();
    }

    @BeforeEach
    void setUp() throws Exception {
        // Clean up stale entries from previous test runs to prevent duplicates accumulating
        // in the shared Weaviate collection (which persists across @BeforeEach invocations).
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        String titlePrefix = SEARCH_PREFIX.toLowerCase(Locale.ROOT);
        List<String> staleUuids = collection.paginate(1_000, null, List.of(SearchableEntitySchema.Properties.TITLE))
                .filter(object -> object.properties().get(SearchableEntitySchema.Properties.TITLE) instanceof String title && title.toLowerCase(Locale.ROOT).contains(titlePrefix))
                .map(WeaviateObject::uuid).toList();
        for (String uuid : staleUuids) {
            collection.data.deleteById(uuid);
        }

        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);

        // Create course with a released programming exercise
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        releasedExercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        releasedExercise.setTitle(SEARCH_PREFIX + " Released Exercise");
        releasedExercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        exerciseRepository.save(releasedExercise);

        // Create an unreleased exercise in the same course (release date in the future)
        unreleasedExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course, false);
        unreleasedExercise.setTitle(SEARCH_PREFIX + " Unreleased Exercise");
        unreleasedExercise.setReleaseDate(ZonedDateTime.now().plusDays(7));
        exerciseRepository.save(unreleasedExercise);

        // Create an exam exercise where the exam has NOT started yet (start date in the future)
        Exam notStartedExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(3), false);
        var notStartedExerciseGroup = ExamFactory.generateExerciseGroup(true, notStartedExam);
        notStartedExam = examRepository.save(notStartedExam);
        notStartedExamExercise = TextExerciseFactory.generateTextExerciseForExam(notStartedExerciseGroup);
        notStartedExamExercise.setTitle(SEARCH_PREFIX + " NotStarted Exam Exercise");
        notStartedExamExercise = exerciseRepository.save(notStartedExamExercise);

        // Create an exam exercise where the exam is ongoing (started but not ended)
        ongoingExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusHours(2), ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), false);
        var ongoingExerciseGroup = ExamFactory.generateExerciseGroup(true, ongoingExam);
        ongoingExam = examRepository.save(ongoingExam);
        ongoingExamExercise = TextExerciseFactory.generateTextExerciseForExam(ongoingExerciseGroup);
        ongoingExamExercise.setTitle(SEARCH_PREFIX + " Ongoing Exam Exercise");
        ongoingExamExercise = exerciseRepository.save(ongoingExamExercise);

        // Create an exam exercise where the exam has already ended
        endedExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(3), ZonedDateTime.now().minusDays(2), ZonedDateTime.now().minusDays(1), false);
        var endedExerciseGroup = ExamFactory.generateExerciseGroup(true, endedExam);
        var autoAssessmentExerciseGroup = ExamFactory.generateExerciseGroup(true, endedExam);
        var semiAutoAssessmentExerciseGroup = ExamFactory.generateExerciseGroup(true, endedExam);
        endedExam = examRepository.save(endedExam);

        endedExamExercise = TextExerciseFactory.generateTextExerciseForExam(endedExerciseGroup);
        endedExamExercise.setTitle(SEARCH_PREFIX + " Ended Exam Exercise");
        endedExamExercise = exerciseRepository.save(endedExamExercise);

        // Create an exam programming exercise with AUTOMATIC assessment (default) in the ended exam
        endedExamAutoAssessmentProgrammingExercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(autoAssessmentExerciseGroup);
        endedExamAutoAssessmentProgrammingExercise.setTitle(SEARCH_PREFIX + " AutoAssess ExamProg");
        endedExamAutoAssessmentProgrammingExercise.setAssessmentType(AssessmentType.AUTOMATIC);
        endedExamAutoAssessmentProgrammingExercise = exerciseRepository.save(endedExamAutoAssessmentProgrammingExercise);

        // Create an exam programming exercise with SEMI_AUTOMATIC assessment in the ended exam
        endedExamSemiAutoAssessmentProgrammingExercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(semiAutoAssessmentExerciseGroup);
        endedExamSemiAutoAssessmentProgrammingExercise.setTitle(SEARCH_PREFIX + " SemiAutoAssess ExamProg");
        endedExamSemiAutoAssessmentProgrammingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        endedExamSemiAutoAssessmentProgrammingExercise = exerciseRepository.save(endedExamSemiAutoAssessmentProgrammingExercise);

        // Create a lecture in the same course
        lecture = lectureUtilService.createLecture(course);
        lecture.setTitle(SEARCH_PREFIX + " Test Lecture");
        lecture = lectureTestRepository.save(lecture);

        // Register student1 for the ongoing and ended exams (with assigned exercises)
        // so that the student-specific exam registration filter allows visibility.
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        StudentExam ongoingStudentExam = examUtilService.addStudentExamWithUser(ongoingExam, student);
        examUtilService.addExerciseToStudentExam(ongoingStudentExam, ongoingExamExercise);
        StudentExam endedStudentExam = examUtilService.addStudentExamWithUser(endedExam, student);
        examUtilService.addExerciseToStudentExam(endedStudentExam, endedExamExercise);

        // Index all exercises and the lecture in Weaviate
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(releasedExercise));
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(unreleasedExercise));
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(notStartedExamExercise));
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(ongoingExamExercise));
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(endedExamExercise));
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(endedExamAutoAssessmentProgrammingExercise));
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(endedExamSemiAutoAssessmentProgrammingExercise));
        searchableEntityWeaviateService.upsertLectureAsync(LectureSearchableEntityDTO.fromLecture(lecture));

        // Wait for all entities to be indexed AND BM25-searchable.
        // Existence checks (fetchObjects with filter) verify the data is stored,
        // but the BM25 inverted index may lag behind — we must also verify that
        // a keyword search returns the expected items before running test assertions.
        awaitIndexing(() -> {
            assertExerciseExistsInWeaviate(weaviateService, releasedExercise);
            assertExerciseExistsInWeaviate(weaviateService, unreleasedExercise);
            assertExerciseExistsInWeaviate(weaviateService, notStartedExamExercise);
            assertExerciseExistsInWeaviate(weaviateService, ongoingExamExercise);
            assertExerciseExistsInWeaviate(weaviateService, endedExamExercise);
            assertExerciseExistsInWeaviate(weaviateService, endedExamAutoAssessmentProgrammingExercise);
            assertExerciseExistsInWeaviate(weaviateService, endedExamSemiAutoAssessmentProgrammingExercise);
            assertLectureExistsInWeaviate(weaviateService, lecture);

            // Verify BM25 inverted index is ready by checking that a keyword search finds all 8 items
            var bm25Results = collection.query.bm25(SEARCH_PREFIX, b -> b.limit(10).queryProperties(SearchableEntitySchema.Properties.TITLE));
            assertThat(bm25Results).hasSizeGreaterThanOrEqualTo(8);
        });
    }

    private List<String> getResultTitles(List<GlobalSearchResultDTO> results) {
        return results.stream().map(GlobalSearchResultDTO::title).toList();
    }

    /**
     * Waits until a keyword search on the exact title finds the document, which is stricter than its existence: the
     * BM25 inverted index may lag behind the stored object. A "must not be found" check on an exam is only
     * meaningful once this holds, because otherwise a search that returns nothing would pass it for the wrong reason,
     * and the visibility filter would be untested. The match is on the exact title, because the prefix shared by the
     * whole class is also matched by the documents of other tests.
     */
    private void awaitKeywordSearchable(String title) {
        var collection = weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME);
        awaitIndexing(() -> {
            var bm25 = collection.query.bm25(title, b -> b.limit(20).queryProperties(SearchableEntitySchema.Properties.TITLE));
            assertThat(bm25).as("BM25 search should find '%s'", title).anyMatch(object -> title.equals(object.properties().get(SearchableEntitySchema.Properties.TITLE)));
        });
    }

    /**
     * Runs the search and the given assertions until they hold, so that a document that is stored but not yet
     * keyword searchable is waited for instead of failing the test. The calling test's security context is handed to
     * the polling thread.
     */
    private void awaitSearchResults(String searchUrl, Consumer<List<GlobalSearchResultDTO>> assertions) {
        var securityContext = SecurityContextHolder.getContext();
        awaitIndexing(() -> {
            SecurityContextHolder.setContext(securityContext);
            assertions.accept(request.getList(searchUrl, HttpStatus.OK, GlobalSearchResultDTO.class));
        });
    }

    /**
     * Creates a released (non-exam) text exercise in the given course, indexes it in Weaviate, and waits
     * until it is searchable. Returns the exercise title so tests can assert on its presence/absence.
     */
    private String indexReleasedTextExercise(Course targetCourse, String titleSuffix) throws Exception {
        // One reference instant, so release/due/assessment are consistent with each other. The offsets stay
        // relative on purpose: "released" and "not yet due" are defined against the present, and absolute
        // dates would invert this fixture's meaning once they passed.
        ZonedDateTime now = ZonedDateTime.now();
        TextExercise exercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.plusDays(1), now.plusDays(2), targetCourse);
        String title = SEARCH_PREFIX + titleSuffix;
        exercise.setTitle(title);
        TextExercise indexed = exerciseRepository.save(exercise);
        searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(indexed));
        assertExerciseExistsInWeaviate(weaviateService, indexed);
        return title;
    }

    @Nested
    class GlobalSearchEndpointTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCannotSeeNotStartedExamExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).doesNotContain(SEARCH_PREFIX + " NotStarted Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testMultipleCourseIdsReturnResultsFromEachCourse() throws Exception {
            Course secondCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            String secondCourseTitle = indexReleasedTextExercise(secondCourse, " C2 Released Exercise");

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId() + "&courseIds=" + secondCourse.getId(), HttpStatus.OK,
                    GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise", secondCourseTitle);
        }

        /**
         * Clients released before multi-course filtering, such as the iOS app, still send a single {@code courseId}. It has to keep scoping the search, otherwise their course
         * search silently widens to every course the user can access.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testLegacyCourseIdStillScopesTheSearch() throws Exception {
            Course secondCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            String secondCourseTitle = indexReleasedTextExercise(secondCourse, " C2 Legacy Scope Exercise");

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseId=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise");
            assertThat(titles).doesNotContain(secondCourseTitle);
        }

        /**
         * Over-long id lists are refused rather than truncated: a partially applied exclusion would show content the caller asked to hide, without any signal that it did.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testTooManyCourseIdsAreRejected() throws Exception {
            String tooManyIncludes = IntStream.rangeClosed(1, 101).mapToObj(id -> "&courseIds=" + id).collect(Collectors.joining());
            request.getList("/api/search?q=" + SEARCH_PREFIX + tooManyIncludes, HttpStatus.BAD_REQUEST, GlobalSearchResultDTO.class);

            String tooManyExcludes = IntStream.rangeClosed(1, 101).mapToObj(id -> "&excludeCourseIds=" + id).collect(Collectors.joining());
            request.getList("/api/search?q=" + SEARCH_PREFIX + tooManyExcludes, HttpStatus.BAD_REQUEST, GlobalSearchResultDTO.class);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExcludeCourseIdsHidesResultsFromTheExcludedCourse() throws Exception {
            Course secondCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            String secondCourseTitle = indexReleasedTextExercise(secondCourse, " C2 Excluded Exercise");

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&excludeCourseIds=" + secondCourse.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise");
            assertThat(titles).doesNotContain(secondCourseTitle);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExcludeCourseIdsOverridesIncludeForTheSameCourse() throws Exception {
            Course secondCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            String secondCourseTitle = indexReleasedTextExercise(secondCourse, " C2 IncludeExclude Exercise");

            var results = request.getList(
                    "/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId() + "&courseIds=" + secondCourse.getId() + "&excludeCourseIds=" + secondCourse.getId(),
                    HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise");
            assertThat(titles).doesNotContain(secondCourseTitle);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testInaccessibleCourseIdIsDroppedAndReturnsEmptyInsteadOf403() throws Exception {
            // A course the student is not enrolled in, with indexed content that must never leak.
            Course inaccessibleCourse = courseUtilService.createCourse();
            String hiddenTitle = indexReleasedTextExercise(inaccessibleCourse, " Inaccessible Exercise");

            // Scoping to an inaccessible id must not 403; the id is dropped and the response is an empty 200.
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + inaccessibleCourse.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);

            assertThat(getResultTitles(results)).doesNotContain(hiddenTitle);
            assertThat(results).isEmpty();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCanSeeStartedAndEndedExamExercisesButNotNotStartedOnes() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Ongoing Exam Exercise", SEARCH_PREFIX + " Ended Exam Exercise");
            assertThat(titles).doesNotContain(SEARCH_PREFIX + " NotStarted Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCannotSeeUnreleasedExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise");
            assertThat(titles).doesNotContain(SEARCH_PREFIX + " Unreleased Exercise");
        }

        /**
         * An administrator keeps full visibility when the search is scoped to courses. Scoping routes the query through the role-based filters, and the role of an
         * administrator in a course it has no membership in is resolved as at least editor, so the unreleased exercise a student is denied stays visible here.
         */
        @Test
        @WithMockUser(username = "admin", roles = "ADMIN")
        void testAdminSeesUnreleasedExercisesInAScopedSearch() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise");
            assertThat(titles).contains(SEARCH_PREFIX + " Unreleased Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCannotSeeNotEndedExamExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).doesNotContain(SEARCH_PREFIX + " NotStarted Exam Exercise", SEARCH_PREFIX + " Ongoing Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCanSeeEndedExamExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Ended Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCanSeeUnreleasedExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Unreleased Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void testEditorCanSeeAllExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise", SEARCH_PREFIX + " Unreleased Exercise", SEARCH_PREFIX + " NotStarted Exam Exercise",
                    SEARCH_PREFIX + " Ongoing Exam Exercise", SEARCH_PREFIX + " Ended Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testInstructorCanSeeAllExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise", SEARCH_PREFIX + " Unreleased Exercise", SEARCH_PREFIX + " NotStarted Exam Exercise",
                    SEARCH_PREFIX + " Ongoing Exam Exercise", SEARCH_PREFIX + " Ended Exam Exercise");
        }
    }

    @Nested
    class GlobalSearchWithoutCourseIdTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testGlobalSearchStudentFiltersCorrectly() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX, HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise", SEARCH_PREFIX + " Ongoing Exam Exercise");
            assertThat(titles).doesNotContain(SEARCH_PREFIX + " Unreleased Exercise", SEARCH_PREFIX + " NotStarted Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testGlobalSearchInstructorSeesAll() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX, HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise", SEARCH_PREFIX + " NotStarted Exam Exercise", SEARCH_PREFIX + " Ongoing Exam Exercise",
                    SEARCH_PREFIX + " Ended Exam Exercise");

            var unreleasedResults = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Unreleased&types=exercise", HttpStatus.OK, GlobalSearchResultDTO.class);
            assertThat(getResultTitles(unreleasedResults)).contains(SEARCH_PREFIX + " Unreleased Exercise");
        }
    }

    @Nested
    class ExerciseSearchEndpointTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCannotSeeNotStartedExamOrUnreleasedExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).doesNotContain(SEARCH_PREFIX + " NotStarted Exam Exercise", SEARCH_PREFIX + " Unreleased Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCanSeeStartedAndEndedExamExercisesButNotNotStartedOnes() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Ongoing Exam Exercise", SEARCH_PREFIX + " Ended Exam Exercise");
            assertThat(titles).doesNotContain(SEARCH_PREFIX + " NotStarted Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void testEditorCanSeeAllExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise", SEARCH_PREFIX + " Unreleased Exercise", SEARCH_PREFIX + " NotStarted Exam Exercise",
                    SEARCH_PREFIX + " Ongoing Exam Exercise", SEARCH_PREFIX + " Ended Exam Exercise");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testEmptyQueryReturnsOk() throws Exception {
            // The global search endpoint accepts empty queries to browse recent items
            request.getList("/api/search?q=&types=exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
        }
    }

    @Nested
    class AdminTypeFilterTests {

        @Test
        @WithMockUser(username = "admin", roles = "ADMIN")
        void testAdminGlobalSearchWithTypeFilterReturnsOnlyRequestedType() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exercise", HttpStatus.OK, GlobalSearchResultDTO.class);
            var types = results.stream().map(GlobalSearchResultDTO::type).toList();

            assertThat(types).isNotEmpty();
            assertThat(types).allMatch("exercise"::equals);
            assertThat(getResultTitles(results)).doesNotContain(SEARCH_PREFIX + " Test Lecture");
        }

        @Test
        @WithMockUser(username = "admin", roles = "ADMIN")
        void testAdminGlobalSearchWithLectureTypeFilterReturnsOnlyLectures() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=lecture", HttpStatus.OK, GlobalSearchResultDTO.class);
            var types = results.stream().map(GlobalSearchResultDTO::type).toList();

            assertThat(types).isNotEmpty();
            assertThat(types).allMatch("lecture"::equals);
            assertThat(getResultTitles(results)).contains(SEARCH_PREFIX + " Test Lecture");
            assertThat(getResultTitles(results)).doesNotContain(SEARCH_PREFIX + " Released Exercise");
        }

        @Test
        @WithMockUser(username = "admin", roles = "ADMIN")
        void testAdminGlobalSearchWithoutTypeFilterReturnsAllTypes() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX, HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise", SEARCH_PREFIX + " Test Lecture");
        }

        /**
         * Admin global search (no include filter) takes the cheap type-discriminator fast path; an exclude filter
         * is applied there as a single {@code course_id NOT IN (...)} clause. This verifies that clause drops the
         * excluded course's content while leaving other courses visible.
         */
        @Test
        @WithMockUser(username = "admin", roles = "ADMIN")
        void testAdminExcludeCourseIdsHidesResultsFromTheExcludedCourse() throws Exception {
            Course secondCourse = courseUtilService.createCourse();
            String secondCourseTitle = indexReleasedTextExercise(secondCourse, " Admin C2 Excluded Exercise");

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&excludeCourseIds=" + secondCourse.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise");
            assertThat(titles).doesNotContain(secondCourseTitle);
        }

        /**
         * Admin global search scoped to explicit courseIds resolves them via {@code findAllById} (admin can access any
         * course) and must return only the requested course's content, excluding other courses.
         */
        @Test
        @WithMockUser(username = "admin", roles = "ADMIN")
        void testAdminCourseIdsScopesToTheRequestedCourse() throws Exception {
            Course secondCourse = courseUtilService.createCourse();
            String secondCourseTitle = indexReleasedTextExercise(secondCourse, " Admin C2 Scoped Exercise");

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Released Exercise");
            assertThat(titles).doesNotContain(secondCourseTitle);
        }
    }

    @Nested
    class ExamExerciseMetadataFlagTests {

        /**
         * Editors/instructors should see {@code isAtLeastEditor: true} in the metadata
         * of ended exam exercises so the client can route them to the exercise management page.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testInstructorReceivesIsAtLeastEditorFlagOnEndedExamExercise() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Ended%20Exam%20Exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var endedExamResult = results.stream().filter(r -> (SEARCH_PREFIX + " Ended Exam Exercise").equals(r.title())).findFirst();

            assertThat(endedExamResult).isPresent();
            assertThat(endedExamResult.get().metadata()).containsEntry("isAtLeastEditor", true);
            assertThat(endedExamResult.get().metadata()).doesNotContainKey("isAtLeastTutor");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void testEditorReceivesIsAtLeastEditorFlagOnEndedExamExercise() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Ended%20Exam%20Exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var endedExamResult = results.stream().filter(r -> (SEARCH_PREFIX + " Ended Exam Exercise").equals(r.title())).findFirst();

            assertThat(endedExamResult).isPresent();
            assertThat(endedExamResult.get().metadata()).containsEntry("isAtLeastEditor", true);
            assertThat(endedExamResult.get().metadata()).doesNotContainKey("isAtLeastTutor");
        }

        /**
         * Tutors should see {@code isAtLeastTutor: true} (not {@code isAtLeastEditor}) so the
         * client routes them to the assessment dashboard instead of the exercise management page.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorReceivesIsAtLeastTutorFlagOnEndedExamExercise() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Ended%20Exam%20Exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var endedExamResult = results.stream().filter(r -> (SEARCH_PREFIX + " Ended Exam Exercise").equals(r.title())).findFirst();

            assertThat(endedExamResult).isPresent();
            assertThat(endedExamResult.get().metadata()).containsEntry("isAtLeastTutor", true);
            assertThat(endedExamResult.get().metadata()).doesNotContainKey("isAtLeastEditor");
        }

        /**
         * Students should NOT receive the {@code isAtLeastTutor} or {@code isAtLeastEditor} flag.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentDoesNotReceiveStaffFlagsOnEndedExamExercise() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Ended%20Exam%20Exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var endedExamResult = results.stream().filter(r -> (SEARCH_PREFIX + " Ended Exam Exercise").equals(r.title())).findFirst();

            assertThat(endedExamResult).isPresent();
            assertThat(endedExamResult.get().metadata()).doesNotContainKey("isAtLeastTutor");
            assertThat(endedExamResult.get().metadata()).doesNotContainKey("isAtLeastEditor");
        }

        /**
         * Role flags should be present on regular exercises too, since they are used by the
         * client for routing (e.g. tutors to student view, editors to management page).
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testStaffFlagsPresentOnRegularExercise() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Released&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var regularResult = results.stream().filter(r -> (SEARCH_PREFIX + " Released Exercise").equals(r.title())).findFirst();

            assertThat(regularResult).isPresent();
            assertThat(regularResult.get().metadata()).containsEntry("isAtLeastEditor", true);
        }
    }

    @Nested
    class TutorExamProgrammingExerciseAssessmentTypeTests {

        /**
         * Tutors must NOT see exam programming exercises with automatic-only assessment,
         * since there is no assessment dashboard for them to use.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCannotSeeExamProgrammingExerciseWithAutomaticAssessment() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20ExamProg&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).doesNotContain(SEARCH_PREFIX + " AutoAssess ExamProg");
        }

        /**
         * Tutors CAN see exam programming exercises with semi-automatic (manual) assessment.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCanSeeExamProgrammingExerciseWithSemiAutomaticAssessment() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20ExamProg&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " SemiAutoAssess ExamProg");
        }

        /**
         * Editors can see all exam programming exercises regardless of assessment type.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void testEditorCanSeeAllExamProgrammingExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20ExamProg&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " AutoAssess ExamProg", SEARCH_PREFIX + " SemiAutoAssess ExamProg");
        }

        /**
         * Tutors CAN still see non-programming exam exercises (text, modeling, etc.)
         * regardless of their assessment type.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCanSeeNonProgrammingExamExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Ended%20Exam%20Exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).contains(SEARCH_PREFIX + " Ended Exam Exercise");
        }
    }

    @Nested
    class StudentExamRegistrationTests {

        /**
         * A student without a StudentExam registration should not see exercises from that exam,
         * even if the exam has started. The setUp only registers student1 for the ongoing and ended
         * exams but NOT the not-started exam — however, the not-started exam hasn't started yet
         * so it's filtered by date anyway. This test creates a SECOND ongoing exam that student1
         * is NOT registered for, to verify the registration filter works.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCannotSeeExamExercisesWithoutRegistration() throws Exception {
            // Create a second ongoing exam that student1 is NOT registered for
            Exam unregisteredExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusHours(3), ZonedDateTime.now().minusHours(2), ZonedDateTime.now().plusHours(1), false);
            unregisteredExam = examRepository.save(unregisteredExam);
            var exerciseGroup = ExamFactory.generateExerciseGroup(true, unregisteredExam);
            exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
            TextExercise unregisteredExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
            unregisteredExercise.setTitle(SEARCH_PREFIX + " UnregisteredExam Exercise");
            unregisteredExercise = exerciseRepository.save(unregisteredExercise);

            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(unregisteredExercise));
            TextExercise finalExercise = unregisteredExercise;
            assertExerciseExistsInWeaviate(weaviateService, finalExercise);

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            // Student is registered for ongoing and ended exams but NOT this one
            assertThat(titles).doesNotContain(SEARCH_PREFIX + " UnregisteredExam Exercise");
            // But can still see exercises from registered exams
            assertThat(titles).contains(SEARCH_PREFIX + " Ongoing Exam Exercise");
        }

        /**
         * A student should only see exercises that were assigned to their individual StudentExam,
         * not ALL exercises in the exam. The setUp only assigns specific exercises to the student's
         * StudentExam.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCanOnlySeeAssignedExamExercises() throws Exception {
            // Create an additional exercise in the ended exam that is NOT assigned to student1's StudentExam
            var extraExerciseGroup = ExamFactory.generateExerciseGroup(true, endedExam);
            extraExerciseGroup = exerciseGroupRepository.save(extraExerciseGroup);
            TextExercise unassignedExercise = TextExerciseFactory.generateTextExerciseForExam(extraExerciseGroup);
            unassignedExercise.setTitle(SEARCH_PREFIX + " Unassigned EndedExam Exercise");
            unassignedExercise = exerciseRepository.save(unassignedExercise);

            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(unassignedExercise));
            TextExercise finalExercise = unassignedExercise;
            assertExerciseExistsInWeaviate(weaviateService, finalExercise);

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            // Student can see the assigned exercise but not the unassigned one
            assertThat(titles).contains(SEARCH_PREFIX + " Ended Exam Exercise");
            assertThat(titles).doesNotContain(SEARCH_PREFIX + " Unassigned EndedExam Exercise");
        }

        /**
         * Editors should still see all exam exercises regardless of StudentExam registration.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void testEditorSeesAllExamExercisesRegardlessOfRegistration() throws Exception {
            // Create an exam that no one is registered for
            Exam noRegExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusHours(3), ZonedDateTime.now().minusHours(2), ZonedDateTime.now().plusHours(1), false);
            noRegExam = examRepository.save(noRegExam);
            var exerciseGroup = ExamFactory.generateExerciseGroup(true, noRegExam);
            exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
            TextExercise noRegExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
            noRegExercise.setTitle(SEARCH_PREFIX + " NoReg ExamExercise");
            noRegExercise = exerciseRepository.save(noRegExercise);

            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(noRegExercise));
            TextExercise finalExercise = noRegExercise;
            assertExerciseExistsInWeaviate(weaviateService, finalExercise);

            // Object persistence does not imply that the asynchronous BM25 index can already find the exercise.
            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20NoReg&types=exercise&courseIds=" + course.getId(),
                    results -> assertThat(getResultTitles(results)).contains(SEARCH_PREFIX + " NoReg ExamExercise"));
        }
    }

    @Nested
    class StudentExamVisibilityTests {

        /**
         * A student should not see a regular exam they are not registered for.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCannotSeeUnregisteredRegularExam() throws Exception {
            Exam unregisteredExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), false);
            unregisteredExam.setTitle(SEARCH_PREFIX + " UnregisteredExam");
            unregisteredExam = examRepository.save(unregisteredExam);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(unregisteredExam));
            assertExamExistsInWeaviate(weaviateService, unregisteredExam.getId());
            // positive control: the exam is keyword searchable, so its absence below is the registration filter's doing
            awaitKeywordSearchable(SEARCH_PREFIX + " UnregisteredExam");

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20UnregisteredExam&types=exam&courseIds=" + course.getId(), HttpStatus.OK,
                    GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).doesNotContain(SEARCH_PREFIX + " UnregisteredExam");
        }

        /**
         * A student should see a regular exam they ARE registered for (visible_date in the past).
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCanSeeRegisteredRegularExam() throws Exception {
            Exam registeredExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), false);
            registeredExam.setTitle(SEARCH_PREFIX + " RegisteredExam");
            registeredExam = examRepository.save(registeredExam);

            // Register the student
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
            examUtilService.addStudentExamWithUser(registeredExam, student);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(registeredExam));
            assertExamExistsInWeaviate(weaviateService, registeredExam.getId());

            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20RegisteredExam&types=exam&courseIds=" + course.getId(),
                    results -> assertThat(getResultTitles(results)).contains(SEARCH_PREFIX + " RegisteredExam"));
        }

        /**
         * A student should see test exams without any registration (test exams are open to all).
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentCanSeePracticeExamWithoutRegistration() throws Exception {
            Exam practiceExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), true);
            practiceExam.setTitle(SEARCH_PREFIX + " PracticeExamVisible");
            practiceExam = examRepository.save(practiceExam);

            // No StudentExam registration for student1

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(practiceExam));
            assertExamExistsInWeaviate(weaviateService, practiceExam.getId());

            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20PracticeExamVisible&types=exam&courseIds=" + course.getId(),
                    results -> assertThat(getResultTitles(results)).contains(SEARCH_PREFIX + " PracticeExamVisible"));
        }

        /**
         * Editors should see all exams regardless of registration.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void testEditorCanSeeAllExamsRegardlessOfRegistration() throws Exception {
            Exam noRegExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), false);
            noRegExam.setTitle(SEARCH_PREFIX + " NoRegEditorExam");
            noRegExam = examRepository.save(noRegExam);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(noRegExam));
            assertExamExistsInWeaviate(weaviateService, noRegExam.getId());

            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20NoRegEditorExam&types=exam&courseIds=" + course.getId(),
                    results -> assertThat(getResultTitles(results)).contains(SEARCH_PREFIX + " NoRegEditorExam"));
        }
    }

    @Nested
    class ExamMetadataFlagTests {

        /**
         * Asking for exams expands to the exercises inside them, which is what makes the Exams filter useful.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void practiceExamTypeAlsoReturnsItsExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Ongoing%20Exam%20Exercise&types=exam&courseIds=" + course.getId(), HttpStatus.OK,
                    GlobalSearchResultDTO.class);

            assertThat(results.stream().map(GlobalSearchResultDTO::title)).contains(SEARCH_PREFIX + " Ongoing Exam Exercise");
        }

        /**
         * Hiding exercises must hide exam exercises too: they are exercises.
         * <p>
         * The expansion above keys on exams being requested while exercises are not, and a client that folded an
         * exclusion into a complement produced exactly that shape, so excluding exercises used to return them. The
         * exclusion is carried under its own name precisely so the two cases stay distinguishable here.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testExcludingExercisesAlsoHidesExamExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20Ongoing%20Exam%20Exercise&excludeTypes=exercise&courseIds=" + course.getId(), HttpStatus.OK,
                    GlobalSearchResultDTO.class);

            assertThat(results.stream().map(GlobalSearchResultDTO::title)).doesNotContain(SEARCH_PREFIX + " Ongoing Exam Exercise");
        }

        /**
         * Editors/instructors should see {@code isAtLeastEditor: true} in the metadata of exam results
         * so the client can route them to the exam management page.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testInstructorReceivesIsAtLeastEditorFlagOnExam() throws Exception {
            Exam visibleExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), false);
            visibleExam.setTitle(SEARCH_PREFIX + " InstrEditorExam");
            visibleExam = examRepository.save(visibleExam);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(visibleExam));
            assertExamExistsInWeaviate(weaviateService, visibleExam.getId());

            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20InstrEditorExam&types=exam&courseIds=" + course.getId(), results -> {
                var examResult = results.stream().filter(r -> (SEARCH_PREFIX + " InstrEditorExam").equals(r.title())).findFirst();

                assertThat(examResult).isPresent();
                assertThat(examResult.get().metadata()).containsEntry("isAtLeastEditor", true);
                assertThat(examResult.get().metadata()).doesNotContainKey("isAtLeastTutor");
            });
        }

        /**
         * Tutors should see {@code isAtLeastTutor: true} (not {@code isAtLeastEditor}) in the metadata of exam results
         * so the client routes them to the exam assessment dashboard.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorReceivesIsAtLeastTutorFlagOnExam() throws Exception {
            Exam visibleExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), false);
            visibleExam.setTitle(SEARCH_PREFIX + " TutorExamMeta");
            visibleExam = examRepository.save(visibleExam);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(visibleExam));
            assertExamExistsInWeaviate(weaviateService, visibleExam.getId());

            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20TutorExamMeta&types=exam&courseIds=" + course.getId(), results -> {
                var examResult = results.stream().filter(r -> (SEARCH_PREFIX + " TutorExamMeta").equals(r.title())).findFirst();

                assertThat(examResult).isPresent();
                assertThat(examResult.get().metadata()).containsEntry("isAtLeastTutor", true);
                assertThat(examResult.get().metadata()).doesNotContainKey("isAtLeastEditor");
            });
        }

        /**
         * Students should NOT receive staff flags on exam results.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentDoesNotReceiveStaffFlagsOnExam() throws Exception {
            Exam visibleExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), false);
            visibleExam.setTitle(SEARCH_PREFIX + " StudentExamMeta");
            visibleExam = examRepository.save(visibleExam);

            // Register the student so they can see the exam
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
            examUtilService.addStudentExamWithUser(visibleExam, student);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(visibleExam));
            assertExamExistsInWeaviate(weaviateService, visibleExam.getId());

            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20StudentExamMeta&types=exam&courseIds=" + course.getId(), results -> {
                var examResult = results.stream().filter(r -> (SEARCH_PREFIX + " StudentExamMeta").equals(r.title())).findFirst();

                assertThat(examResult).isPresent();
                assertThat(examResult.get().metadata()).doesNotContainKey("isAtLeastTutor");
                assertThat(examResult.get().metadata()).doesNotContainKey("isAtLeastEditor");
            });
        }
    }

    @Nested
    class ExamFilterIncludesExamExercisesTests {

        /**
         * When types=exam is requested (without types=exercise), the results should also include
         * exam exercises so that searching for exam content returns both the exam and its exercises.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void practiceExamTypeFilterIncludesExamExercises() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exam&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);
            var types = results.stream().map(GlobalSearchResultDTO::type).toList();

            // Should include exam exercises
            assertThat(titles).contains(SEARCH_PREFIX + " Ended Exam Exercise");
            // Should include both exercise and exam types in the response
            assertThat(types).contains(SearchableEntitySchema.TypeValues.EXERCISE);
        }

        /**
         * When both types=exam,exercise are requested, exam exercises should NOT be double-counted
         * (the buildExamExerciseDisjunct is skipped when exercise type is already requested).
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void practiceExamAndExerciseTypeFiltersDoNotDuplicateResults() throws Exception {
            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exam,exercise&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var exerciseTitles = results.stream().filter(r -> SearchableEntitySchema.TypeValues.EXERCISE.equals(r.type())).map(GlobalSearchResultDTO::title).toList();

            // Each exercise title should appear at most once
            assertThat(exerciseTitles).doesNotHaveDuplicates();
        }

        /**
         * Students should only see exam exercises they are assigned to, even when filtering by exam type.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void practiceExamModeFilterRespectsStudentExerciseAssignment() throws Exception {
            // Create an unassigned exercise in the ended exam
            var extraExerciseGroup = ExamFactory.generateExerciseGroup(true, endedExam);
            extraExerciseGroup = exerciseGroupRepository.save(extraExerciseGroup);
            TextExercise unassignedExercise = TextExerciseFactory.generateTextExerciseForExam(extraExerciseGroup);
            unassignedExercise.setTitle(SEARCH_PREFIX + " ExamFilterUnassigned");
            unassignedExercise = exerciseRepository.save(unassignedExercise);

            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(unassignedExercise));
            TextExercise finalExercise = unassignedExercise;
            assertExerciseExistsInWeaviate(weaviateService, finalExercise);

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "&types=exam&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            // Student should see their assigned exercise but not the unassigned one
            assertThat(titles).contains(SEARCH_PREFIX + " Ended Exam Exercise");
            assertThat(titles).doesNotContain(SEARCH_PREFIX + " ExamFilterUnassigned");
        }
    }

    @Nested
    class TutorExamVisibilityTests {

        /**
         * Tutors should see exams whose visible date has passed.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCanSeeVisibleExam() throws Exception {
            Exam visibleExam = ExamFactory.generateExam(course, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), ZonedDateTime.now().minusDays(3), false);
            visibleExam.setTitle(SEARCH_PREFIX + " TutorVisibleExam");
            visibleExam = examRepository.save(visibleExam);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(visibleExam));
            assertExamExistsInWeaviate(weaviateService, visibleExam.getId());

            awaitSearchResults("/api/search?q=" + SEARCH_PREFIX + "%20TutorVisibleExam&types=exam&courseIds=" + course.getId(),
                    results -> assertThat(getResultTitles(results)).contains(SEARCH_PREFIX + " TutorVisibleExam"));
        }

        /**
         * Tutors should NOT see exams whose visible date has not yet passed.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void testTutorCannotSeeNotYetVisibleExam() throws Exception {
            Exam futureExam = ExamFactory.generateExam(course, ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2), ZonedDateTime.now().plusDays(3), false);
            futureExam.setTitle(SEARCH_PREFIX + " TutorFutureExam");
            futureExam = examRepository.save(futureExam);

            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(futureExam));
            assertExamExistsInWeaviate(weaviateService, futureExam.getId());
            // positive control: the exam is keyword searchable, so its absence below is the visibility filter's doing
            awaitKeywordSearchable(SEARCH_PREFIX + " TutorFutureExam");

            var results = request.getList("/api/search?q=" + SEARCH_PREFIX + "%20TutorFutureExam&types=exam&courseIds=" + course.getId(), HttpStatus.OK,
                    GlobalSearchResultDTO.class);
            var titles = getResultTitles(results);

            assertThat(titles).doesNotContain(SEARCH_PREFIX + " TutorFutureExam");
        }
    }

    @Nested
    class ArchivedChannelSearchTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testArchivedChannelIsExcludedFromSearch() throws Exception {
            User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");

            Channel channel = new Channel();
            channel.setName("weaviate-archive-search");
            channel.setIsPublic(true);
            channel.setIsCourseWide(true);
            channel.setIsAnnouncementChannel(false);
            course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
            courseRepository.save(course);
            Channel createdChannel = channelService.createChannel(course, channel, Optional.of(instructor));

            // Wait for channel to be indexed — capture security context for awaitility thread
            var securityContext = SecurityContextHolder.getContext();
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                var results = request.getList("/api/search?q=weaviate-archive-search&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
                var titles = getResultTitles(results);
                assertThat(titles).contains("weaviate-archive-search");
            });

            // Archive the channel
            channelService.archiveChannel(createdChannel.getId());

            // The archive removes the channel's document: wait for that, so the search below is checked against the
            // state the archive causes and not against a dispatcher that has not applied it yet.
            assertChannelNotInWeaviate(weaviateService, createdChannel.getId());

            // Verify the archived channel no longer appears in search
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                var results = request.getList("/api/search?q=weaviate-archive-search&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
                var titles = getResultTitles(results);
                assertThat(titles).doesNotContain("weaviate-archive-search");
            });
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testChannelIsFoundByItsNameButNotByItsDescription() throws Exception {
            User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");

            Channel channel = new Channel();
            channel.setName("weaviate-name-search");
            channel.setDescription("Zvk9ChannelTopic");
            channel.setIsPublic(true);
            channel.setIsCourseWide(true);
            channel.setIsAnnouncementChannel(false);
            course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
            courseRepository.save(course);
            channelService.createChannel(course, channel, Optional.of(instructor));

            var securityContext = SecurityContextHolder.getContext();
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                var results = request.getList("/api/search?q=name-search&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
                assertThat(getResultTitles(results)).contains("weaviate-name-search");
            });

            // The row is indexed with its description, which a keyword search matches; the name does not hold the word.
            var results = request.getList("/api/search?q=Zvk9ChannelTopic&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
            assertThat(getResultTitles(results)).doesNotContain("weaviate-name-search");
        }
    }

    /**
     * The communication page shows students the channel of an exercise only once the exercise is released; its name repeats
     * the exercise title, so the search must not show it earlier either.
     */
    @Nested
    class UnreleasedItemChannelTests {

        private TextExercise exercise;

        private Exam exam;

        private Channel indexChannelOfExercise(ZonedDateTime releaseDate, String channelName) throws Exception {
            course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
            courseRepository.save(course);
            ZonedDateTime now = ZonedDateTime.now();
            exercise = TextExerciseFactory.generateTextExercise(releaseDate, now.plusDays(3), now.plusDays(4), course);
            exercise.setTitle(SEARCH_PREFIX + " " + channelName);
            exercise = exerciseRepository.save(exercise);
            Channel channel = channelService.createExerciseChannel(exercise, Optional.of(channelName));
            assertChannelExistsInWeaviate(weaviateService, channel);
            return channel;
        }

        private List<String> searchChannelTitles(String channelName) throws Exception {
            return getResultTitles(request.getList("/api/search?q=" + channelName + "&types=channel&courseIds=" + course.getId(), HttpStatus.OK, GlobalSearchResultDTO.class));
        }

        private void indexChannelOfExam(ZonedDateTime visibleDate, String channelName) throws Exception {
            course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
            courseRepository.save(course);
            exam = examUtilService.addExam(course, visibleDate, visibleDate.plusDays(2), visibleDate.plusDays(3));
            Channel channel = examUtilService.addExamChannel(exam, channelName);
            searchableEntityWeaviateService.upsertChannelAsync(ChannelSearchableEntityDTO.fromChannel(channel));
            assertChannelExistsInWeaviate(weaviateService, channel);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentDoesNotSeeExamChannelBeforeVisibleDate() throws Exception {
            indexChannelOfExam(ZonedDateTime.now().plusDays(1), "hidden-exam-channel");
            awaitKeywordSearchable("hidden-exam-channel");

            assertThat(searchChannelTitles("hidden-exam-channel")).doesNotContain("hidden-exam-channel");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testInstructorSeesExamChannelBeforeVisibleDate() throws Exception {
            indexChannelOfExam(ZonedDateTime.now().plusDays(1), "staff-sees-exam-channel");

            var securityContext = SecurityContextHolder.getContext();
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                assertThat(searchChannelTitles("staff-sees-exam-channel")).contains("staff-sees-exam-channel");
            });
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void practiceExamVisibilityChangesRewriteChannelSearchVisibility() throws Exception {
            String channelName = "exam-date-change-channel";
            indexChannelOfExam(ZonedDateTime.now().plusDays(1), channelName);
            exam.setVisibleDate(ZonedDateTime.now().minusHours(1));
            exam = examRepository.save(exam);
            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(exam));

            var securityContext = SecurityContextHolder.getContext();
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                assertThat(searchChannelTitles(channelName)).contains(channelName);
            });

            exam.setVisibleDate(ZonedDateTime.now().plusDays(1));
            exam = examRepository.save(exam);
            searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(exam));

            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                assertThat(searchChannelTitles(channelName)).doesNotContain(channelName);
            });
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentDoesNotSeeTheChannelOfAnUnreleasedExercise() throws Exception {
            indexChannelOfExercise(ZonedDateTime.now().plusDays(2), "unreleased-exercise-channel");

            assertThat(searchChannelTitles("unreleased-exercise-channel")).doesNotContain("unreleased-exercise-channel");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testInstructorSeesTheChannelOfAnUnreleasedExercise() throws Exception {
            indexChannelOfExercise(ZonedDateTime.now().plusDays(2), "staff-sees-exercise-channel");

            // The stored row can reach the keyword index a moment later, so the positive check waits for it.
            var securityContext = SecurityContextHolder.getContext();
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                assertThat(searchChannelTitles("staff-sees-exercise-channel")).contains("staff-sees-exercise-channel");
            });
        }

        /**
         * A channel row written before channel rows carried the visibility date stays hidden from students, and the
         * startup check of the index queues it for a rewrite that adds the date.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testChannelRowWithoutTheVisibilityDateIsHiddenAndRewrittenAtStartup() throws Exception {
            Channel channel = indexChannelOfExercise(ZonedDateTime.now().minusDays(1), "old-format-channel");
            // Creation and the explicit test upsert both queue writes. Finish them before replacing the row with the old format.
            awaitIndexing(() -> assertThat(weaviateOutboxRepository.existsByEntityTypeAndEntityId(SearchableEntitySchema.TypeValues.CHANNEL, channel.getId())).isFalse());
            Map<String, Object> oldFormat = new HashMap<>(queryChannelProperties(weaviateService, channel.getId()));
            oldFormat.remove(SearchableEntitySchema.Properties.RELEASE_DATE);
            weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME).data
                    .replace(WeaviateUuidUtil.deterministicUuid(SearchableEntitySchema.TypeValues.CHANNEL, channel.getId()), oldFormat, null);
            assertThat(queryChannelProperties(weaviateService, channel.getId()).get(SearchableEntitySchema.Properties.RELEASE_DATE)).isNull();

            assertThat(searchChannelTitles("old-format-channel")).doesNotContain("old-format-channel");

            assertThat(rebuildService.ensureIndexMatchesConfiguration()).isFalse();

            var securityContext = SecurityContextHolder.getContext();
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                assertThat(queryChannelProperties(weaviateService, channel.getId()).get(SearchableEntitySchema.Properties.RELEASE_DATE)).isNotNull();
                assertThat(searchChannelTitles("old-format-channel")).contains("old-format-channel");
            });
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStudentSeesTheChannelOnceTheExerciseIsReleased() throws Exception {
            indexChannelOfExercise(ZonedDateTime.now().plusDays(2), "released-later-channel");
            assertThat(searchChannelTitles("released-later-channel")).doesNotContain("released-later-channel");

            exercise.setReleaseDate(ZonedDateTime.now().minusHours(1));
            exercise = exerciseRepository.save(exercise);
            // An exercise update rewrites its channel row too, which carries the release date.
            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(exercise));

            var securityContext = SecurityContextHolder.getContext();
            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);
                assertThat(searchChannelTitles("released-later-channel")).contains("released-later-channel");
            });
        }
    }

    @Nested
    class CommunicationFilteringTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testCommunicationChannelsFilteredByCourseConfig() throws Exception {
            User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");

            // 1. Course with enabled communication
            Course courseWithComm = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
            courseWithComm.setShortName("commOn");
            courseWithComm.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
            courseRepository.save(courseWithComm);

            // 2. Course with disabled communication
            Course courseWithoutComm = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
            courseWithoutComm.setShortName("commOff");
            courseWithoutComm.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);
            courseRepository.save(courseWithoutComm);

            // Create exercises
            var ex1 = programmingExerciseUtilService.addProgrammingExerciseToCourse(courseWithComm, true);
            ex1.setTitle(SEARCH_PREFIX + " CommEnabled Exercise");
            exerciseRepository.save(ex1);
            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(ex1));

            var ex2 = programmingExerciseUtilService.addProgrammingExerciseToCourse(courseWithoutComm, true);
            ex2.setTitle(SEARCH_PREFIX + " CommDisabled Exercise");
            exerciseRepository.save(ex2);
            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(ex2));

            // Create channels
            Channel channel1 = new Channel();
            channel1.setName(SEARCH_PREFIX + " search-comm-on");
            channel1.setIsPublic(true);
            var createdChannel1 = channelService.createChannel(courseWithComm, channel1, Optional.of(instructor));
            searchableEntityWeaviateService.upsertChannelAsync(ChannelSearchableEntityDTO.fromChannel(createdChannel1));

            Channel channel2 = new Channel();
            channel2.setName(SEARCH_PREFIX + " search-comm-off");
            channel2.setIsPublic(true);
            var createdChannel2 = channelService.createChannel(courseWithoutComm, channel2, Optional.of(instructor));
            searchableEntityWeaviateService.upsertChannelAsync(ChannelSearchableEntityDTO.fromChannel(createdChannel2));

            // Wait for every document the assertions below reason about, the ones expected to be hidden included: a
            // "none match" check proves nothing while the document it is about has not been indexed yet, and a write
            // that lands after this test would leak into the next test's cleaned collection.
            assertExerciseExistsInWeaviate(weaviateService, ex1);
            assertExerciseExistsInWeaviate(weaviateService, ex2);
            awaitIndexing(() -> {
                assertThat(queryChannelProperties(weaviateService, createdChannel1.getId())).as("Channel %d should exist in Weaviate", createdChannel1.getId()).isNotNull();
                assertThat(queryChannelProperties(weaviateService, createdChannel2.getId())).as("Channel %d should exist in Weaviate", createdChannel2.getId()).isNotNull();
            });

            // The channel of the course without communication is stored with its title and course, so its absence from
            // the search below is the course configuration's doing and not a missing or mis-scoped document.
            var hiddenChannelProperties = queryChannelProperties(weaviateService, createdChannel2.getId());
            assertThat(createdChannel2.getName()).as("the token the none-match check below looks for").contains("search-comm-off");
            assertThat(hiddenChannelProperties).containsEntry(SearchableEntitySchema.Properties.TITLE, createdChannel2.getName());
            assertThat(((Number) hiddenChannelProperties.get(SearchableEntitySchema.Properties.COURSE_ID)).longValue()).isEqualTo(courseWithoutComm.getId());

            var securityContext = SecurityContextHolder.getContext();

            awaitIndexing(() -> {
                SecurityContextHolder.setContext(securityContext);

                var results1 = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + courseWithComm.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
                var titles1 = getResultTitles(results1);
                assertThat(titles1).contains(SEARCH_PREFIX + " CommEnabled Exercise");
                assertThat(titles1).anyMatch(t -> t.contains("search-comm-on"));

                var results2 = request.getList("/api/search?q=" + SEARCH_PREFIX + "&courseIds=" + courseWithoutComm.getId(), HttpStatus.OK, GlobalSearchResultDTO.class);
                var titles2 = getResultTitles(results2);
                assertThat(titles2).contains(SEARCH_PREFIX + " CommDisabled Exercise");
                assertThat(titles2).noneMatch(t -> t.contains("search-comm-off"));
            });
        }
    }
}

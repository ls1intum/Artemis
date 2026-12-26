package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseRelation;
import de.tum.cit.aet.artemis.course.dto.CourseForImportDTO;
import de.tum.cit.aet.artemis.course.dto.CourseLinksDTO;
import de.tum.cit.aet.artemis.course.dto.SetPreviousCourseDTO;
import de.tum.cit.aet.artemis.course.repository.CourseLinkRepository;
import de.tum.cit.aet.artemis.course.service.CourseArchiveService;
import de.tum.cit.aet.artemis.course.service.CourseLinkService;
import de.tum.cit.aet.artemis.course.service.CourseOperationProgressService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class CourseLinkIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courselinkrest";

    private static final ZonedDateTime FIXED_START = ZonedDateTime.parse("2026-01-01T00:00:00Z");

    @Autowired
    private RequestUtilService request;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private CourseLinkRepository courseLinkRepository;

    @Autowired
    private CourseLinkService courseLinkService;

    @Autowired
    private PageableSearchUtilService pageableSearchUtilService;

    private Course previous;

    private Course course;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        previous = createCourse(FIXED_START.minusYears(1), false);
        course = createCourse(FIXED_START, false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void setPreviousCourse_asInstructor_returnsLinks() throws Exception {
        CourseLinksDTO links = request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.OK);

        assertThat(links.previousCourseId()).isEqualTo(previous.getId());
        assertThat(links.seriesId()).isNotNull();
        assertThat(courseRepository.findByIdElseThrow(previous.getId()).getSeriesId()).isEqualTo(links.seriesId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void setPreviousCourse_asTutor_isForbidden() throws Exception {
        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.FORBIDDEN);

        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void setPreviousCourse_withTestCourse_isRejected() throws Exception {
        Course testCourse = createCourse(FIXED_START, true);

        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(testCourse.getId()), CourseLinksDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void setPreviousCourse_withNull_removesTheLink() throws Exception {
        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.OK);

        CourseLinksDTO links = request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(null), CourseLinksDTO.class, HttpStatus.OK);

        assertThat(links.seriesId()).isNull();
        assertThat(links.previousCourseId()).isNull();
        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getLinks_asInstructor_returnsTheLinks() throws Exception {
        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.OK);

        CourseLinksDTO links = request.get("/api/course/courses/" + course.getId() + "/links", HttpStatus.OK, CourseLinksDTO.class);

        assertThat(links.previousCourseId()).isEqualTo(previous.getId());
        assertThat(links.mainCourseId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getLinks_asStudent_isForbidden() throws Exception {
        request.get("/api/course/courses/" + course.getId() + "/links", HttpStatus.FORBIDDEN, CourseLinksDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursesForImport_withCourseId_ranksPreviousInstanceFirst() throws Exception {
        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.OK);
        Course other = createCourse(FIXED_START, false);
        Course anotherOther = createCourse(FIXED_START, false);

        List<CourseForImportDTO> courses = searchCoursesForImport(course.getId());

        assertThat(idsOf(courses, previous, other, anotherOther)).first().isEqualTo(previous.getId());
        assertThat(courses).filteredOn(candidate -> candidate.id() == previous.getId()).extracting(CourseForImportDTO::relation).containsExactly(CourseRelation.PREVIOUS_INSTANCE);
        assertThat(courses).filteredOn(candidate -> candidate.id() == other.getId()).extracting(CourseForImportDTO::relation).containsExactly(CourseRelation.OTHER);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursesForImport_withCourseId_ranksOlderMembersOfTheSeriesAfterThePreviousInstance() throws Exception {
        Course oldest = createCourse(FIXED_START.minusYears(2), false);
        courseLinkService.setPreviousCourse(courseRepository.findByIdElseThrow(previous.getId()), courseRepository.findByIdElseThrow(oldest.getId()), instructor());
        courseLinkService.setPreviousCourse(courseRepository.findByIdElseThrow(course.getId()), courseRepository.findByIdElseThrow(previous.getId()), instructor());
        Course other = createCourse(FIXED_START, false);

        List<CourseForImportDTO> courses = searchCoursesForImport(course.getId());

        assertThat(idsOf(courses, oldest, previous, other)).containsExactly(previous.getId(), oldest.getId(), other.getId());
        assertThat(courses).filteredOn(candidate -> candidate.id() == oldest.getId()).extracting(CourseForImportDTO::relation).containsExactly(CourseRelation.SAME_SERIES);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursesForImport_withCourseId_ranksTestCourseBeforeUnrelatedCourses() throws Exception {
        Course testCourse = createCourse(FIXED_START, true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), course.getId());
        Course other = createCourse(FIXED_START, false);

        List<CourseForImportDTO> courses = searchCoursesForImport(course.getId());

        assertThat(idsOf(courses, testCourse, other)).containsExactly(testCourse.getId(), other.getId());
        assertThat(courses).filteredOn(candidate -> candidate.id() == testCourse.getId()).extracting(CourseForImportDTO::relation).containsExactly(CourseRelation.TEST_COURSE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursesForImport_forTestCourse_marksItsMainCourse() throws Exception {
        Course testCourse = createCourse(FIXED_START, true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), course.getId());

        List<CourseForImportDTO> courses = searchCoursesForImport(testCourse.getId());

        assertThat(courses).filteredOn(candidate -> candidate.id() == course.getId()).extracting(CourseForImportDTO::relation).containsExactly(CourseRelation.MAIN_COURSE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursesForImport_marksTestCourses() throws Exception {
        Course testCourse = createCourse(FIXED_START, true);

        List<CourseForImportDTO> courses = searchCoursesForImport(null);

        assertThat(courses).filteredOn(candidate -> candidate.id() == testCourse.getId()).extracting(CourseForImportDTO::testCourse).containsExactly(true);
        assertThat(courses).filteredOn(candidate -> candidate.id() == course.getId()).extracting(CourseForImportDTO::testCourse).containsExactly(false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursesForImport_withoutCourseId_marksEveryCourseAsOther() throws Exception {
        List<CourseForImportDTO> courses = searchCoursesForImport(null);

        assertThat(courses).isNotEmpty().extracting(CourseForImportDTO::relation).containsOnly(CourseRelation.OTHER);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursesForImport_withCourseIdOfForeignCourse_isForbidden() throws Exception {
        Course foreignCourse = courseUtilService.createCourse();
        var search = pageableSearchUtilService.searchMapping(pageableSearchUtilService.configureSearch("Course"));
        search.add("courseId", String.valueOf(foreignCourse.getId()));

        request.getSearchResult("/api/course/courses/for-import", HttpStatus.FORBIDDEN, CourseForImportDTO.class, search);
    }

    /** The competency imports are open to editors, and they pass the course too. */
    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getCoursesForImport_withCourseId_asEditorOfTheCourse_ranksTheCourses() throws Exception {
        List<CourseForImportDTO> courses = searchCoursesForImport(course.getId());

        assertThat(courses).extracting(CourseForImportDTO::id).contains(previous.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getCoursesForImport_withCourseId_asTutorOfTheCourse_isForbidden() throws Exception {
        var search = pageableSearchUtilService.searchMapping(pageableSearchUtilService.configureSearch("Course"));
        search.add("courseId", String.valueOf(course.getId()));

        request.getSearchResult("/api/course/courses/for-import", HttpStatus.FORBIDDEN, CourseForImportDTO.class, search);
    }

    private List<CourseForImportDTO> searchCoursesForImport(Long targetCourseId) throws Exception {
        var search = pageableSearchUtilService.searchMapping(pageableSearchUtilService.configureSearch("Course"));
        if (targetCourseId != null) {
            search.add("courseId", String.valueOf(targetCourseId));
        }
        return request.getSearchResult("/api/course/courses/for-import", HttpStatus.OK, CourseForImportDTO.class, search).getResultsOnPage();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void archiveCompletionAndDetachedSavesPreserveLaterLinkChanges(@TempDir Path directory) throws Exception {
        Course beforeLink = courseRepository.findByIdElseThrow(course.getId());
        courseLinkService.setPreviousCourse(course, previous, instructor());
        Long seriesId = courseRepository.findByIdElseThrow(course.getId()).getSeriesId();
        assertThat(seriesId).isNotNull();

        courseLinkRepository.updateSeriesId(course.getId(), null);
        var exporter = mock(CourseExamExportService.class);
        when(exporter.exportCourseForArchive(eq(beforeLink), eq(directory), any(), any(), isNull())).thenAnswer(_ -> {
            courseLinkRepository.updateSeriesId(course.getId(), seriesId);
            return Optional.of(directory.resolve("archive.zip"));
        });
        doAnswer(invocation -> {
            invocation.<Runnable>getArgument(1).run();
            return null;
        }).when(exporter).publishArchive(any(), any(), any());
        var archive = new CourseArchiveService(courseRepository, exporter, null, null, null, Optional.empty(), Optional.empty(), null, mock(CourseOperationProgressService.class));
        ReflectionTestUtils.setField(archive, "courseArchivesDirPath", directory);
        beforeLink.setEndDate(FIXED_START.minusYears(1));
        assertThat(archive.archiveCourseSynchronously(beforeLink)).isTrue();
        Course archived = courseRepository.findByIdElseThrow(course.getId());
        assertThat(archived.getCourseArchivePath()).isEqualTo("archive.zip");
        assertThat(archived.getSeriesId()).isEqualTo(seriesId);

        courseLinkRepository.updateSeriesId(course.getId(), null);
        archived.setTitle("Edited after archive");
        courseRepository.saveAndFlush(archived);
        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();

        Course testCourse = createCourse(FIXED_START, true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), previous.getId());
        testCourse.setTitle("Edited after linking");
        courseRepository.saveAndFlush(testCourse);
        assertThat(courseRepository.findByIdElseThrow(testCourse.getId()).getMainCourseId()).isEqualTo(previous.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void saveKeepingSeries_afterTheCourseJoinedASeries_keepsTheSeries() {
        // the settings form reads the course while it is in no series, a link is made, and then the settings are stored
        Course read = courseRepository.findByIdForUpdateElseThrow(course.getId());
        courseLinkService.setPreviousCourse(courseRepository.findByIdElseThrow(course.getId()), courseRepository.findByIdElseThrow(previous.getId()), instructor());
        Long seriesId = courseRepository.findByIdElseThrow(course.getId()).getSeriesId();
        assertThat(seriesId).isNotNull();
        assertThat(read.getSeriesId()).isNull();

        read.setTitle("New title");
        courseLinkRepository.saveKeepingSeries(read, false);

        Course stored = courseRepository.findByIdElseThrow(course.getId());
        assertThat(stored.getTitle()).isEqualTo("New title");
        assertThat(stored.getSeriesId()).isEqualTo(seriesId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void saveKeepingSeries_testCourseThatJoinedASeriesMeanwhile_isRefusedAndNotStored() {
        Course read = courseRepository.findByIdForUpdateElseThrow(course.getId());
        courseLinkService.setPreviousCourse(courseRepository.findByIdElseThrow(course.getId()), courseRepository.findByIdElseThrow(previous.getId()), instructor());

        read.setTestCourse(true);

        assertThatThrownBy(() -> courseLinkRepository.saveKeepingSeries(read, false)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("series");
        Course stored = courseRepository.findByIdElseThrow(course.getId());
        assertThat(stored.isTestCourse()).isFalse();
        assertThat(stored.getSeriesId()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void saveKeepingSeries_courseThatGotATestCourseMeanwhile_isNotTurnedIntoATestCourse() {
        // the settings form reads the course, then the acceptance of a request links a test course to it, and then the form turns it into a test course
        Course read = courseRepository.findByIdForUpdateElseThrow(course.getId());
        Course testCourse = createCourse(FIXED_START, true);
        courseLinkService.setMainCourse(testCourse, courseRepository.findByIdElseThrow(course.getId()));

        read.setTestCourse(true);

        assertThatThrownBy(() -> courseLinkRepository.saveKeepingSeries(read, false)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("test courses");
        assertThat(courseRepository.findByIdElseThrow(course.getId()).isTestCourse()).isFalse();
        assertThat(courseRepository.findByIdElseThrow(testCourse.getId()).getMainCourseId()).isEqualTo(course.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void setMainCourse_toACourseThatBecameATestCourseMeanwhile_isRefused() {
        // the acceptance of a request read the main course before a settings save turned it into a test course
        Course readMainCourse = courseRepository.findByIdElseThrow(course.getId());
        Course stored = courseRepository.findByIdForUpdateElseThrow(course.getId());
        stored.setTestCourse(true);
        courseLinkRepository.saveKeepingSeries(stored, false);
        Course testCourse = createCourse(FIXED_START, true);

        assertThatThrownBy(() -> courseLinkService.setMainCourse(testCourse, readMainCourse)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("main course of another test course");
        assertThat(courseRepository.findByIdElseThrow(testCourse.getId()).getMainCourseId()).isNull();
    }

    /** The ids of the given courses in the order the search returned them, other courses of the database are left out. */
    private static List<Long> idsOf(List<CourseForImportDTO> courses, Course... expected) {
        Set<Long> wanted = Arrays.stream(expected).map(Course::getId).collect(Collectors.toSet());
        return courses.stream().map(CourseForImportDTO::id).filter(wanted::contains).toList();
    }

    private User instructor() {
        return userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
    }

    private String previousCourseUrl() {
        return "/api/course/courses/" + course.getId() + "/previous-course";
    }

    private Course createCourse(ZonedDateTime startDate, boolean testCourse) {
        Course newCourse = courseUtilService.createCourse();
        newCourse.setStartDate(startDate);
        newCourse.setTestCourse(testCourse);
        newCourse = courseRepository.save(newCourse);
        // The roles are written last: saving a course that was read before would remove them again.
        userUtilService.enrollPrefixedUsersInCourse(newCourse, TEST_PREFIX);
        return newCourse;
    }
}

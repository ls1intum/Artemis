package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseSeries;
import de.tum.cit.aet.artemis.course.repository.CourseLinkRepository;
import de.tum.cit.aet.artemis.course.repository.CourseSeriesRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class CourseLinkSchemaIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courselinkschema";

    private static final ZonedDateTime FIXED_START = ZonedDateTime.parse("2026-01-01T00:00:00Z");

    /**
     * The check constraint exists on PostgreSQL only, because MySQL refuses it. {@code CourseLinkService} enforces the same rules for every database.
     */
    @Value("${zonky.test.database.type:POSTGRES}")
    private String databaseType;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private CourseLinkRepository courseLinkRepository;

    @Autowired
    private CourseSeriesRepository courseSeriesRepository;

    @Test
    void saveCourse_withMainCourseAndNotTestCourse_isRejectedByDatabase() {
        assumeCheckConstraintExists();
        Course mainCourse = createCourse("a", false);
        Course course = createCourse("b", false);

        assertThatThrownBy(() -> courseLinkRepository.updateMainCourseId(course.getId(), mainCourse.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void saveCourse_withMainCourseAndSeries_isRejectedByDatabase() {
        assumeCheckConstraintExists();
        Course mainCourse = createCourse("c", false);
        CourseSeries series = courseSeriesRepository.save(new CourseSeries("Series"));
        Course testCourse = createCourse("d", true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), mainCourse.getId());

        assertThatThrownBy(() -> courseLinkRepository.updateSeriesId(testCourse.getId(), series.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void saveCourse_withMainCourseEqualToItself_isRejectedByDatabase() {
        assumeCheckConstraintExists();
        Course testCourse = createCourse("e", true);

        assertThatThrownBy(() -> courseLinkRepository.updateMainCourseId(testCourse.getId(), testCourse.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deleteMainCourse_setsMainCourseIdOfTestCoursesToNull() {
        Course mainCourse = createCourse("f", false);
        Course testCourse = createCourse("g", true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), mainCourse.getId());

        courseRepository.deleteById(mainCourse.getId());

        assertThat(courseRepository.findById(testCourse.getId()).orElseThrow().getMainCourseId()).isNull();
    }

    @Test
    void deleteSeries_setsSeriesIdOfCoursesToNull() {
        CourseSeries series = courseSeriesRepository.save(new CourseSeries("Series"));
        Course course = createCourse("h", false);
        courseLinkRepository.updateSeriesId(course.getId(), series.getId());

        courseSeriesRepository.deleteById(series.getId());

        assertThat(courseRepository.findById(course.getId()).orElseThrow().getSeriesId()).isNull();
    }

    @Test
    void findPreviousInstance_returnsLatestEarlierCourseOfTheSeries() {
        CourseSeries series = courseSeriesRepository.save(new CourseSeries("Series"));
        Course oldest = createCourseInSeries("i", series, FIXED_START.minusYears(2));
        Course previous = createCourseInSeries("j", series, FIXED_START.minusYears(1));
        Course current = createCourseInSeries("k", series, FIXED_START);
        createCourseInSeries("l", series, FIXED_START.plusYears(1));
        Course unrelated = createCourse("m", false);
        unrelated.setStartDate(FIXED_START.minusMonths(1));
        courseRepository.save(unrelated);

        assertThat(courseLinkRepository.findPreviousInstance(series.getId(), current.getStartDate(), current.getId())).map(Course::getId).contains(previous.getId());
        assertThat(courseLinkRepository.findPreviousInstance(series.getId(), oldest.getStartDate(), oldest.getId())).isEmpty();
    }

    private void assumeCheckConstraintExists() {
        assumeThat(databaseType).as("the check constraint exists on PostgreSQL only").isEqualToIgnoringCase("POSTGRES");
    }

    private Course createCourseInSeries(String suffix, CourseSeries series, ZonedDateTime startDate) {
        Course course = createCourse(suffix, false);
        courseLinkRepository.updateSeriesId(course.getId(), series.getId());
        course.setStartDate(startDate);
        return courseRepository.save(course);
    }

    private Course createCourse(String suffix, boolean testCourse) {
        Course course = courseUtilService.createCourseWithShortName(TEST_PREFIX + suffix);
        course.setTestCourse(testCourse);
        return courseRepository.save(course);
    }
}

package de.tum.cit.aet.artemis.atlas.api;

import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyTitleDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;

@Controller
@Conditional(AtlasEnabled.class)
@Lazy
public class CourseCompetencyApi extends AbstractAtlasApi {

    private final CourseCompetencyRepository courseCompetencyRepository;

    public CourseCompetencyApi(CourseCompetencyRepository courseCompetencyRepository) {
        this.courseCompetencyRepository = courseCompetencyRepository;
    }

    public void save(CourseCompetency courseCompetency) {
        courseCompetencyRepository.save(courseCompetency);
    }

    /**
     * Finds all course competencies linked to the given exercise.
     *
     * @param exerciseId the ID of the exercise
     * @return list of course competencies linked to the exercise
     */
    public List<CourseCompetency> findAllByExerciseId(long exerciseId) {
        return courseCompetencyRepository.findAllByExerciseId(exerciseId);
    }

    /**
     * Finds all course competencies for a given course.
     *
     * @param courseId the ID of the course
     * @return set of course competencies belonging to the course
     */
    public Set<CourseCompetency> findAllForCourse(long courseId) {
        return courseCompetencyRepository.findAllForCourse(courseId);
    }

    /**
     * Returns whether the given course has any competencies.
     *
     * @param courseId the ID of the course
     * @return true if the course has at least one competency
     */
    public boolean courseHasCompetencies(long courseId) {
        return courseCompetencyRepository.existsByCourseId(courseId);
    }

    /**
     * @param courseId the course to list competencies for
     * @return the competency ids and titles of the course, ordered by id
     */
    public List<CompetencyTitleDTO> findTitlesByCourseId(long courseId) {
        return courseCompetencyRepository.findTitlesByCourseId(courseId);
    }
}

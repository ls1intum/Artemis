package de.tum.cit.aet.artemis.atlas.service.competency;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportOptionsDTO;
import de.tum.cit.aet.artemis.atlas.dto.ExerciseCompetencySummaryDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyExerciseLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRelationRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.StandardizedCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.LearningObjectImportService;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;

/**
 * Service for managing competencies.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class CompetencyService extends CourseCompetencyService {

    private final CompetencyExerciseLinkRepository competencyExerciseLinkRepository;

    public CompetencyService(CompetencyRelationRepository competencyRelationRepository, LearningPathService learningPathService,
            CompetencyProgressService competencyProgressService, StandardizedCompetencyRepository standardizedCompetencyRepository,
            CourseCompetencyRepository courseCompetencyRepository, ExerciseService exerciseService, LearningObjectImportService learningObjectImportService,
            CompetencyLectureUnitLinkRepository competencyLectureUnitLinkRepository, CourseRepository courseRepository,
            CompetencyExerciseLinkRepository competencyExerciseLinkRepository) {
        super(courseCompetencyRepository, competencyRelationRepository, competencyProgressService, exerciseService, learningPathService, standardizedCompetencyRepository,
                learningObjectImportService, courseRepository, competencyLectureUnitLinkRepository);
        this.competencyExerciseLinkRepository = competencyExerciseLinkRepository;
    }

    /**
     * Imports the given competencies and relations into a course
     *
     * @param course        the course to import into
     * @param competencies  the competencies to import
     * @param importOptions the options for importing the competencies
     * @return The set of imported competencies, each also containing the relations it is the tail competency for.
     */
    public Set<CompetencyWithTailRelation> importCompetencies(Course course, Collection<? extends CourseCompetency> competencies, CompetencyImportOptionsDTO importOptions) {
        return importCourseCompetencies(course, competencies, importOptions, Competency::new);
    }

    /**
     * Imports the standardized competencies with the given ids as competencies into a course
     *
     * @param competencyIdsToImport the ids of the standardized competencies to import
     * @param course                the course to import into
     * @return the list of imported competencies
     */
    public List<CourseCompetency> importStandardizedCompetencies(List<Long> competencyIdsToImport, Course course) {
        return super.importStandardizedCompetencies(competencyIdsToImport, course, Competency::new);
    }

    /**
     * Creates a list of new competencies and links them to a course and lecture units.
     *
     * @param competencies the competencies to create
     * @param course       the course to link the competencies to
     * @return the persisted competencies
     */
    public List<Competency> createCompetencies(List<Competency> competencies, Course course) {
        return createCourseCompetencies(competencies, course, Competency::new);
    }

    /**
     * @param exerciseIds the visible exercises on the lecture page
     * @return the competency links for display, without loading the exercise or its course
     */
    public List<ExerciseCompetencySummaryDTO> getExerciseCompetencySummaries(Set<Long> exerciseIds) {
        return competencyExerciseLinkRepository.findSummariesByExerciseIds(exerciseIds);
    }
}

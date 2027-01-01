package de.tum.cit.aet.artemis.atlas.service.competency;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRelation;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.domain.competency.StandardizedCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyContributionDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportOptionsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.UpdateCourseCompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRelationRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository.ExerciseLink;
import de.tum.cit.aet.artemis.atlas.repository.StandardizedCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.LearningObjectImportService;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;

/**
 * Service for managing competencies.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class CourseCompetencyService {

    private static final String ENTITY_NAME = "courseCompetency";

    protected final CourseCompetencyRepository courseCompetencyRepository;

    protected final CompetencyRelationRepository competencyRelationRepository;

    protected final CompetencyProgressService competencyProgressService;

    protected final ExerciseService exerciseService;

    protected final LearningPathService learningPathService;

    protected final StandardizedCompetencyRepository standardizedCompetencyRepository;

    private final LearningObjectImportService learningObjectImportService;

    private final CourseRepository courseRepository;

    private final CompetencyLectureUnitLinkRepository lectureUnitLinkRepository;

    public CourseCompetencyService(CourseCompetencyRepository courseCompetencyRepository, CompetencyRelationRepository competencyRelationRepository,
            CompetencyProgressService competencyProgressService, ExerciseService exerciseService, LearningPathService learningPathService,
            StandardizedCompetencyRepository standardizedCompetencyRepository, LearningObjectImportService learningObjectImportService, CourseRepository courseRepository,
            CompetencyLectureUnitLinkRepository lectureUnitLinkRepository) {
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.competencyRelationRepository = competencyRelationRepository;
        this.competencyProgressService = competencyProgressService;
        this.exerciseService = exerciseService;
        this.learningPathService = learningPathService;
        this.standardizedCompetencyRepository = standardizedCompetencyRepository;
        this.learningObjectImportService = learningObjectImportService;
        this.courseRepository = courseRepository;
        this.lectureUnitLinkRepository = lectureUnitLinkRepository;
    }

    /**
     * Updates the type of a course competency relation.
     *
     * @param courseId                          The id of the course for which to fetch the competencies
     * @param courseCompetencyRelationId        The id of the course competency relation to update
     * @param updateCourseCompetencyRelationDTO The DTO containing the new relation type
     *
     */
    public void updateCourseCompetencyRelation(long courseId, long courseCompetencyRelationId, UpdateCourseCompetencyRelationDTO updateCourseCompetencyRelationDTO) {
        var relation = competencyRelationRepository.findByIdElseThrow(courseCompetencyRelationId);
        var course = courseRepository.findByIdElseThrow(courseId);
        var headCompetency = relation.getHeadCompetency();
        var tailCompetency = relation.getTailCompetency();

        if (!course.getId().equals(headCompetency.getCourse().getId()) || !course.getId().equals(tailCompetency.getCourse().getId())) {
            throw new BadRequestAlertException("The relation does not belong to the course", ENTITY_NAME, "relationWrongCourse");
        }

        relation.setType(updateCourseCompetencyRelationDTO.newRelationType());
        competencyRelationRepository.save(relation);
    }

    /**
     * Imports the given course competencies and relations into a course
     *
     * @param course             the course to import into
     * @param courseCompetencies the course competencies to import
     * @param importOptions      the import options
     * @return The set of imported course competencies, each also containing the relations it is the tail competency for.
     */
    public Set<CompetencyWithTailRelation> importCourseCompetencies(Course course, Collection<CourseCompetency> courseCompetencies, CompetencyImportOptionsDTO importOptions) {
        Function<CourseCompetency, CourseCompetency> createNewCourseCompetency = courseCompetency -> switch (courseCompetency) {
            case Competency competency -> new Competency(competency);
            case Prerequisite prerequisite -> new Prerequisite(prerequisite);
            default -> throw new IllegalStateException("Unexpected value: " + courseCompetency);
        };

        return importCourseCompetencies(course, courseCompetencies, importOptions, createNewCourseCompetency);
    }

    /**
     * Imports the given competencies and relations into a course
     *
     * @param course                    the course to import into
     * @param competenciesToImport      the source competencies that were imported
     * @param importOptions             the import options
     * @param createNewCourseCompetency the function that creates new course competencies
     * @return The set of imported competencies, each also containing the relations it is the tail competency for.
     */
    public Set<CompetencyWithTailRelation> importCourseCompetencies(Course course, Collection<? extends CourseCompetency> competenciesToImport,
            CompetencyImportOptionsDTO importOptions, Function<CourseCompetency, CourseCompetency> createNewCourseCompetency) {
        var idToImportedCompetency = new HashMap<Long, CompetencyWithTailRelation>();

        Set<CourseCompetency> competenciesInCourse = courseCompetencyRepository.findAllForCourse(course.getId());

        for (var courseCompetency : competenciesToImport) {
            Optional<CourseCompetency> existingCompetency = competenciesInCourse.stream().filter(competency -> competency.getTitle().equals(courseCompetency.getTitle()))
                    .filter(competency -> competency.getType().equals(courseCompetency.getType())).findFirst();
            CourseCompetency importedCompetency = existingCompetency.orElse(createNewCourseCompetency.apply(courseCompetency));
            importedCompetency.setCourse(course);
            idToImportedCompetency.put(courseCompetency.getId(), new CompetencyWithTailRelation(importedCompetency, new ArrayList<>()));
        }
        courseCompetencyRepository.saveAll(idToImportedCompetency.values().stream().map(CompetencyWithTailRelation::competency).toList());

        if (importOptions.importRelations()) {
            var originalCompetencyIds = idToImportedCompetency.keySet();
            var relations = competencyRelationRepository.findAllByHeadCompetencyIdInAndTailCompetencyIdIn(originalCompetencyIds, originalCompetencyIds);

            for (var relation : relations) {
                var tailCompetencyDTO = idToImportedCompetency.get(relation.getTailCompetency().getId());
                var headCompetencyDTO = idToImportedCompetency.get(relation.getHeadCompetency().getId());

                CompetencyRelation relationToImport = new CompetencyRelation();
                relationToImport.setType(relation.getType());
                relationToImport.setTailCompetency(tailCompetencyDTO.competency());
                relationToImport.setHeadCompetency(headCompetencyDTO.competency());

                relationToImport = competencyRelationRepository.save(relationToImport);
                tailCompetencyDTO.tailRelations().add(CompetencyRelationDTO.of(relationToImport));
            }
        }

        learningObjectImportService.importRelatedLearningObjects(competenciesToImport, idToImportedCompetency, course, importOptions);

        return new HashSet<>(idToImportedCompetency.values());
    }

    /**
     * Imports the standardized competencies with the given ids as course competencies into a course
     *
     * @param competencyIdsToImport    the ids of the standardized competencies to import
     * @param course                   the course to import into
     * @param courseCompetencySupplier the supplier for creating new course competencies
     * @return the list of imported competencies
     */
    public List<CourseCompetency> importStandardizedCompetencies(List<Long> competencyIdsToImport, Course course, Supplier<CourseCompetency> courseCompetencySupplier) {
        List<StandardizedCompetency> standardizedCompetencies = standardizedCompetencyRepository.findAllById(competencyIdsToImport);

        if (standardizedCompetencies.size() != competencyIdsToImport.size()) {
            throw new EntityNotFoundException("Could not find all standardized competencies to import in the database!");
        }

        List<CourseCompetency> competenciesToCreate = new ArrayList<>();

        for (var standardizedCompetency : standardizedCompetencies) {
            var competency = courseCompetencySupplier.get();
            competency.setTitle(standardizedCompetency.getTitle());
            competency.setDescription(standardizedCompetency.getDescription());
            competency.setTaxonomy(standardizedCompetency.getTaxonomy());
            competency.setMasteryThreshold(Competency.DEFAULT_MASTERY_THRESHOLD);
            competency.setLinkedStandardizedCompetency(standardizedCompetency);
            competency.setCourse(course);

            competenciesToCreate.add(competency);
        }

        List<CourseCompetency> importedCompetencies = courseCompetencyRepository.saveAll(competenciesToCreate);

        return importedCompetencies;
    }

    /**
     * Creates a new competency and links it to a course and lecture units.
     *
     * @param competencyToCreate the competency to create
     * @param course             the course to link the competency to
     * @param <C>                the type of the CourseCompetency
     * @return the persisted competency
     */
    public <C extends CourseCompetency> C createCourseCompetency(C competencyToCreate, Course course) {
        competencyToCreate.setCourse(course);
        var persistedCompetency = courseCompetencyRepository.save(competencyToCreate);

        return persistedCompetency;
    }

    /**
     * Creates a list of new competencies and links them to a course and lecture units.
     *
     * @param competencies       the competencies to create
     * @param course             the course to link the competencies to
     * @param competencyFunction the function that creates new course competencies
     * @param <C>                the type of the CourseCompetency
     * @return the persisted competencies
     */
    public <C extends CourseCompetency> List<C> createCourseCompetencies(List<C> competencies, Course course, Function<CourseCompetency, C> competencyFunction) {
        var createdCompetencies = new ArrayList<C>();

        for (var competency : competencies) {
            var createdCompetency = competencyFunction.apply(competency);
            createdCompetency.setCourse(course);
            createdCompetency = courseCompetencyRepository.save(createdCompetency);

            createdCompetencies.add(createdCompetency);
        }

        return createdCompetencies;
    }

    /**
     * Updates a competency with the values of another one. Updates progress if necessary.
     *
     * @param competencyToUpdate the competency to update
     * @param competency         the competency to update with
     * @param <C>                the type of the CourseCompetency
     * @return the updated competency
     */
    public <C extends CourseCompetency> C updateCourseCompetency(C competencyToUpdate, C competency) {
        competencyToUpdate.setTitle(competency.getTitle().trim());
        competencyToUpdate.setDescription(competency.getDescription());
        competencyToUpdate.setSoftDueDate(competency.getSoftDueDate());
        competencyToUpdate.setMasteryThreshold(competency.getMasteryThreshold());
        competencyToUpdate.setTaxonomy(competency.getTaxonomy());
        competencyToUpdate.setOptional(competency.isOptional());

        return courseCompetencyRepository.save(competencyToUpdate);
    }

    /**
     * Gets the course progress for all competencies of a course.
     *
     * @param course the course entity
     * @return a list of course competency progress DTOs
     */
    public List<CourseCompetencyProgressDTO> getCourseProgressForAllCompetencies(Course course) {
        var counts = courseCompetencyRepository.findProgressCounts(course.getId());
        if (counts.isEmpty()) {
            return List.of();
        }
        // Keep exercise averages separate from student counts. Joining both would multiply progress rows by the number of exercises.
        var links = courseCompetencyRepository.findExerciseLinksForCourse(course.getId());
        var averages = competencyProgressService.exerciseAverages(links.stream().map(ExerciseLink::exerciseId).collect(Collectors.toSet()));
        var scores = links.stream().filter(link -> averages.containsKey(link.exerciseId()))
                .collect(Collectors.groupingBy(ExerciseLink::competencyId, Collectors.averagingDouble(link -> averages.get(link.exerciseId()))));
        return counts.stream().map(count -> new CourseCompetencyProgressDTO(count.competencyId(), count.students(), count.mastered(),
                RoundingUtil.roundScoreSpecifiedByCourseSettings(scores.getOrDefault(count.competencyId(), 0.0), course))).toList();
    }

    /**
     * Deletes a course competency and all its relations.
     *
     * @param courseCompetency the course competency to delete
     * @param course           the course the competency belongs to
     */
    public void deleteCourseCompetency(CourseCompetency courseCompetency, Course course) {
        competencyRelationRepository.deleteAllByCompetencyId(courseCompetency.getId());
        competencyProgressService.deleteProgressForCompetency(courseCompetency.getId());

        exerciseService.removeCompetency(courseCompetency.getExerciseLinks(), courseCompetency);
        removeCompetencyLectureUnitLinks(courseCompetency.getLectureUnitLinks(), courseCompetency);

        courseCompetencyRepository.deleteById(courseCompetency.getId());
    }

    /**
     * Checks if the competency is part of the course
     *
     * @param competencyId The id of the competency
     * @param courseId     The id of the course
     * @throws BadRequestAlertException if the competency does not belong to the course
     */
    public void checkIfCompetencyBelongsToCourse(long competencyId, long courseId) {
        if (!courseCompetencyRepository.existsByIdAndCourseId(competencyId, courseId)) {
            throw new BadRequestAlertException("The competency does not belong to the course", ENTITY_NAME, "competencyWrongCourse");
        }
    }

    private void removeCompetencyLectureUnitLinks(Set<CompetencyLectureUnitLink> lectureUnitLinks, CourseCompetency competency) {
        lectureUnitLinkRepository.deleteAll(lectureUnitLinks);
        competency.getLectureUnitLinks().removeAll(lectureUnitLinks);
    }

    /**
     * Get the competency contributions for a user in an exercise.
     *
     * @param exerciseId The id of the exercise
     * @param login      The login of the user
     * @return The list of competency contributions
     */
    public List<CompetencyContributionDTO> getCompetencyContributionsForExercise(long exerciseId, String login) {
        return courseCompetencyRepository.findExerciseContributions(exerciseId, login);
    }

    /**
     * Get the competency contributions for a user in a lecture unit.
     *
     * @param lectureUnitId The id of the lecture unit
     * @param login         The login of the user
     * @return The list of competency contributions
     */
    public List<CompetencyContributionDTO> getCompetencyContributionsForLectureUnit(long lectureUnitId, String login) {
        return courseCompetencyRepository.findLectureUnitContributions(lectureUnitId, login);
    }
}

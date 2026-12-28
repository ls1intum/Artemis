package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.LearningPath;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.LearningPathRepository;
import de.tum.cit.aet.artemis.atlas.repository.PrerequisiteRepository;

/**
 * Service to fetch learning paths with transient competencies.
 */
@Conditional(AtlasEnabled.class)
@Service
@Lazy
public class LearningPathRepositoryService {

    private final LearningPathRepository learningPathRepository;

    private final CompetencyRepository competencyRepository;

    private final PrerequisiteRepository prerequisiteRepository;

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final CompetencyLectureUnitLinkRepository lectureUnitLinkRepository;

    public LearningPathRepositoryService(LearningPathRepository learningPathRepository, CompetencyRepository competencyRepository, PrerequisiteRepository prerequisiteRepository,
            CourseCompetencyRepository courseCompetencyRepository, CompetencyLectureUnitLinkRepository lectureUnitLinkRepository) {
        this.learningPathRepository = learningPathRepository;
        this.competencyRepository = competencyRepository;
        this.prerequisiteRepository = prerequisiteRepository;
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.lectureUnitLinkRepository = lectureUnitLinkRepository;
    }

    private LearningPath addTransientCompetencies(LearningPath learningPath) {
        final var competencies = competencyRepository.findByLearningPathId(learningPath.getId());
        final var prerequisites = prerequisiteRepository.findByLearningPathId(learningPath.getId());
        return addTransientCompetencies(learningPath, competencies, prerequisites);
    }

    private LearningPath addTransientCompetenciesAndLectureUnitsAndExercises(LearningPath learningPath) {
        // Competencies and prerequisites share a table. Load both together, keeping the sibling collections separate.
        var competencies = courseCompetencyRepository.findLearningPathCompetenciesByCourseId(learningPath.getCourse().getId());
        var byId = competencies.stream().collect(Collectors.toMap(CourseCompetency::getId, Function.identity()));
        competencies.forEach(competency -> {
            // Score rounding needs the course settings after the repository session has closed.
            competency.setCourse(learningPath.getCourse());
            competency.setLectureUnitLinks(new HashSet<>());
        });
        if (!byId.isEmpty()) {
            for (var link : lectureUnitLinkRepository.findLearningPathLinksByCompetencyIdIn(byId.keySet())) {
                var competency = byId.get(link.getCompetency().getId());
                link.setCompetency(competency);
                competency.getLectureUnitLinks().add(link);
            }
        }
        learningPath.addCompetencies(competencies);
        return learningPath;
    }

    public LearningPath addTransientCompetencies(LearningPath learningPath, Set<Competency> competencies, Set<Prerequisite> prerequisites) {
        learningPath.addCompetencies(competencies);
        learningPath.addCompetencies(prerequisites);
        return learningPath;
    }

    public LearningPath findWithEagerUserAndCourseAndCompetenciesByIdElseThrow(long learningPathId) {
        final var learningPath = learningPathRepository.findWithEagerUserAndCourseByIdElseThrow(learningPathId);
        return addTransientCompetencies(learningPath);
    }

    public Optional<LearningPath> findWithEagerCompetenciesByCourseIdAndUserId(long courseId, long userId) {
        final var learningPath = learningPathRepository.findByCourseIdAndUserId(courseId, userId);
        return learningPath.map(this::addTransientCompetencies);
    }

    public Optional<LearningPath> findWithCompetenciesAndLectureUnitsAndExercisesById(long learningPathId) {
        final var learningPath = learningPathRepository.findWithEagerUserAndCourseById(learningPathId);
        return learningPath.map(this::addTransientCompetenciesAndLectureUnitsAndExercises);
    }

    public LearningPath findWithCompetenciesAndLectureUnitsAndExercisesByIdElseThrow(long learningPathId) {
        return learningPathRepository.getValueElseThrow(findWithCompetenciesAndLectureUnitsAndExercisesById(learningPathId), learningPathId);
    }

    public LearningPath findWithEagerCompetenciesByCourseIdAndUserIdElseThrow(long courseId, long userId) {
        return learningPathRepository.getValueElseThrow(findWithEagerCompetenciesByCourseIdAndUserId(courseId, userId));
    }
}

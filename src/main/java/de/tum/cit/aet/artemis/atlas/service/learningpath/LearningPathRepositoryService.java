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
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.LearningPath;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.LearningPathRepository;
import de.tum.cit.aet.artemis.atlas.repository.PrerequisiteRepository;

/**
 * Service to fetch learning paths together with their competencies.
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

    private LearningPathWithCompetencies loadCompetencies(LearningPath learningPath) {
        Set<CourseCompetency> competencies = new HashSet<>(competencyRepository.findByLearningPathId(learningPath.getId()));
        competencies.addAll(prerequisiteRepository.findByLearningPathId(learningPath.getId()));
        return new LearningPathWithCompetencies(learningPath, competencies);
    }

    private LearningPathWithCompetencies loadCompetenciesAndLectureUnitsAndExercises(LearningPath learningPath) {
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
        return new LearningPathWithCompetencies(learningPath, new HashSet<>(competencies));
    }

    public LearningPathWithCompetencies findWithEagerUserAndCourseAndCompetenciesByIdElseThrow(long learningPathId) {
        return loadCompetencies(learningPathRepository.findWithEagerUserAndCourseByIdElseThrow(learningPathId));
    }

    public Optional<LearningPathWithCompetencies> findWithEagerCompetenciesByCourseIdAndUserId(long courseId, long userId) {
        return learningPathRepository.findByCourseIdAndUserId(courseId, userId).map(this::loadCompetencies);
    }

    public LearningPathWithCompetencies findWithCompetenciesAndLectureUnitsAndExercisesByIdElseThrow(long learningPathId) {
        return loadCompetenciesAndLectureUnitsAndExercises(learningPathRepository.findWithEagerUserAndCourseByIdElseThrow(learningPathId));
    }

    public LearningPathWithCompetencies findWithEagerCompetenciesByCourseIdAndUserIdElseThrow(long courseId, long userId) {
        return loadCompetencies(learningPathRepository.findByCourseIdAndUserIdElseThrow(courseId, userId));
    }
}

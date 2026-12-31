package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.HashSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.LearningPath;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.LearningPathRepository;

/**
 * Service to fetch learning paths together with their competencies.
 */
@Conditional(AtlasEnabled.class)
@Service
@Lazy
public class LearningPathRepositoryService {

    private final LearningPathRepository learningPathRepository;

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final CompetencyLectureUnitLinkRepository lectureUnitLinkRepository;

    public LearningPathRepositoryService(LearningPathRepository learningPathRepository, CourseCompetencyRepository courseCompetencyRepository,
            CompetencyLectureUnitLinkRepository lectureUnitLinkRepository) {
        this.learningPathRepository = learningPathRepository;
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.lectureUnitLinkRepository = lectureUnitLinkRepository;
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

    public LearningPathWithCompetencies findWithCompetenciesAndLectureUnitsAndExercisesByIdElseThrow(long learningPathId) {
        return loadCompetenciesAndLectureUnitsAndExercises(learningPathRepository.findWithEagerUserAndCourseByIdElseThrow(learningPathId));
    }
}

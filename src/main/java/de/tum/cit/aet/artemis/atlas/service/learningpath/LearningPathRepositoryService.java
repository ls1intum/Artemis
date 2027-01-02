package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathCompetencyRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathExerciseRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathUnitRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.RecommendableCompetencyDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyExerciseLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.LearningPathRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;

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

    private final CompetencyExerciseLinkRepository exerciseLinkRepository;

    private final Optional<LectureUnitRepositoryApi> lectures;

    public LearningPathRepositoryService(LearningPathRepository learningPathRepository, CourseCompetencyRepository courseCompetencyRepository,
            CompetencyLectureUnitLinkRepository lectureUnitLinkRepository, CompetencyExerciseLinkRepository exerciseLinkRepository, Optional<LectureUnitRepositoryApi> lectures) {
        this.lectures = lectures;
        this.learningPathRepository = learningPathRepository;
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.lectureUnitLinkRepository = lectureUnitLinkRepository;
        this.exerciseLinkRepository = exerciseLinkRepository;
    }

    /**
     * Finds a learning path with the competencies and prerequisites of its course, their released learning objects, and the progress of its owner.
     *
     * @param learningPathId the id of the learning path
     * @return the learning path with its competencies
     */
    public LearningPathWithCompetencies findWithCompetenciesAndReleasedLearningObjectsByIdElseThrow(long learningPathId) {
        var learningPath = learningPathRepository.findOwnerByIdElseThrow(learningPathId);
        var competencies = courseCompetencyRepository.findLearningPathCompetencies(learningPath.courseId(), learningPath.userId());
        if (competencies.isEmpty()) {
            return new LearningPathWithCompetencies(learningPath, Set.of());
        }
        // One query per kind of learning object, so that the lecture units of a competency are not repeated for each of its exercises.
        var competencyIds = competencies.stream().map(LearningPathCompetencyRowDTO::id).collect(Collectors.toSet());
        var units = lectureUnitLinkRepository.findLearningPathUnits(competencyIds, learningPath.userId()).stream().filter(LearningPathUnitRowDTO::isVisibleToStudents)
                .collect(Collectors.groupingBy(LearningPathUnitRowDTO::competencyId));
        var unitIds = units.values().stream().flatMap(List::stream).filter(unit -> !unit.completed()).map(LearningPathUnitRowDTO::id).collect(Collectors.toSet());
        var watched = lectures.map(api -> api.findWatchedUnits(learningPath.userId(), unitIds)).orElse(Set.of());
        var exercises = exerciseLinkRepository.findLearningPathExercises(competencyIds).stream().filter(LearningPathExerciseRowDTO::isVisibleToStudents)
                .collect(Collectors.groupingBy(LearningPathExerciseRowDTO::competencyId));
        var recommendable = competencies.stream().map(competency -> RecommendableCompetencyDTO.of(competency, units.getOrDefault(competency.id(), List.of()), watched,
                exercises.getOrDefault(competency.id(), List.of()))).toList();
        return new LearningPathWithCompetencies(learningPath, new HashSet<>(recommendable));
    }
}

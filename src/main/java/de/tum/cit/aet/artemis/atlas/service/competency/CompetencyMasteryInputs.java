package de.tum.cit.aet.artemis.atlas.service.competency;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyLectureUnitMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;

/** Inputs for one learner. Exercise metadata is shared by the batch, attempts and unit completions are learner-specific. */
record CompetencyMasteryInputs(Set<CompetencyExerciseMasteryCalculationDTO> exercises, Set<CompetencyLectureUnitMasteryCalculationDTO> lectureUnits) {

    private record Attempt(long userId, long exerciseId) {
    }

    static Map<Long, CompetencyMasteryInputs> load(CourseCompetencyRepository repository, long competencyId, Set<Long> userIds, @Nullable Long excludedResultId) {
        Map<Long, CompetencyMasteryInputs> inputs = new HashMap<>();
        userIds.forEach(id -> inputs.put(id, new CompetencyMasteryInputs(new HashSet<>(), new HashSet<>())));
        var links = repository.findMasteryExercises(competencyId);
        if (!links.isEmpty()) {
            addExercises(repository, links, inputs, excludedResultId);
        }

        for (var unit : repository.findMasteryLectureUnits(competencyId, userIds)) {
            var units = inputs.get(unit.userId()).lectureUnits();
            units.add(new CompetencyLectureUnitMasteryCalculationDTO(unit.lectureUnitId(), unit.completed(), unit.weight()));
            // The original grouping included a second (unmatched) group for a unit also completed by other users.
            if (unit.completed() && unit.otherCompletions()) {
                units.add(new CompetencyLectureUnitMasteryCalculationDTO(unit.lectureUnitId(), false, unit.weight()));
            }
        }
        return inputs;
    }

    private static void addExercises(CourseCompetencyRepository repository, List<MasteryExerciseDTO> links, Map<Long, CompetencyMasteryInputs> inputs,
            @Nullable Long excludedResultId) {
        var exerciseIds = links.stream().map(MasteryExerciseDTO::exerciseId).collect(Collectors.toSet());
        var results = repository.findMasteryResults(exerciseIds, inputs.keySet(), excludedResultId).stream()
                .collect(Collectors.groupingBy(row -> new Attempt(row.userId(), row.exerciseId())));
        Map<Attempt, Long> counts = new HashMap<>();
        for (var count : repository.findMasterySubmissionCounts(exerciseIds, inputs.keySet())) {
            counts.put(new Attempt(count.userId(), count.exerciseId()), count.submissions());
        }
        inputs.forEach((userId, input) -> {
            for (var link : links) {
                var key = new Attempt(userId, link.exerciseId());
                input.addExercise(link, results.getOrDefault(key, List.of()), counts.getOrDefault(key, 0L));
            }
        });
    }

    private void addExercise(MasteryExerciseDTO link, List<MasteryResultDTO> scores, long submissions) {
        if (scores.isEmpty()) {
            exercises.add(new CompetencyExerciseMasteryCalculationDTO(link.exerciseId(), link.maxPoints(), link.difficulty(), link.programming(), link.weight(), null, null, null,
                    submissions));
        }
        for (var score : scores) {
            var points = RoundingUtil.roundToNDecimalPlaces(score.score() * 0.01 * link.maxPoints(), link.accuracy());
            var modified = score.scoreModified() != null ? score.scoreModified() : score.resultModified();
            exercises.add(new CompetencyExerciseMasteryCalculationDTO(link.exerciseId(), link.maxPoints(), link.difficulty(), link.programming(), link.weight(), score.score(),
                    points, modified != null ? modified : score.completed().toInstant(), submissions));
        }
    }
}

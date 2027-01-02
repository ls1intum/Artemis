package de.tum.cit.aet.artemis.atlas.service.competency;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyLectureUnitMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;

/** Mastery inputs for one competency and learner. Each link keeps its own weight, even for shared exercises. */
record CompetencyMasteryInputs(Set<CompetencyExerciseMasteryCalculationDTO> exercises, Set<CompetencyLectureUnitMasteryCalculationDTO> lectureUnits) {

    /** Each unit has equal weight in the displayed progress. Exercise scores are proportional to the points available. */
    double progress() {
        return progress(exercise -> 1, unit -> 1);
    }

    /** Confidence compares ordinary progress with progress weighted by the individual competency links. */
    double linkWeightedProgress() {
        return progress(CompetencyExerciseMasteryCalculationDTO::competencyLinkWeight, CompetencyLectureUnitMasteryCalculationDTO::competencyLinkWeight);
    }

    private double progress(ToDoubleFunction<CompetencyExerciseMasteryCalculationDTO> exerciseWeight, ToDoubleFunction<CompetencyLectureUnitMasteryCalculationDTO> unitWeight) {
        double count = (double) exercises.size() + lectureUnits.size();
        if (count == 0) {
            return 100;
        }

        double achieved = exercises.stream().mapToDouble(exercise -> exercise.lastPoints() == null ? 0 : exercise.lastPoints() * exerciseWeight.applyAsDouble(exercise)).sum();
        double maximum = exercises.stream().mapToDouble(exercise -> exercise.maxPoints() * exerciseWeight.applyAsDouble(exercise)).sum();
        double exerciseProgress = maximum > 0 ? achieved / maximum * 100 : 0;

        double completed = lectureUnits.stream().mapToDouble(unit -> unit.fraction() * unitWeight.applyAsDouble(unit)).sum();
        double total = lectureUnits.stream().mapToDouble(unitWeight).sum();
        double lectureProgress = total > 0 ? completed / total * 100 : 0;

        // Group sizes determine the balance between exercises and lecture units in both calculations.
        double percentage = exercises.size() / count * exerciseProgress + lectureUnits.size() / count * lectureProgress;
        // Neutralize summation-order noise on exact half points, e.g. 49.49999999999999.
        double half = Math.floor(percentage) + 0.5;
        return Math.clamp(Math.round(Math.abs(percentage - half) < 1e-10 ? half : percentage), 0, 100);
    }

    private record Attempt(long userId, long exerciseId) {
    }

    /** Load either one competency for a batch of learners or one learner's path. Index by competency, then learner. */
    static Map<Long, Map<Long, CompetencyMasteryInputs>> load(CourseCompetencyRepository repository, Optional<LectureUnitRepositoryApi> lectures, Set<Long> competencyIds,
            Set<Long> userIds) {
        Map<Long, Map<Long, CompetencyMasteryInputs>> inputs = new HashMap<>();
        for (long competencyId : competencyIds) {
            Map<Long, CompetencyMasteryInputs> learners = new HashMap<>();
            userIds.forEach(id -> learners.put(id, new CompetencyMasteryInputs(new HashSet<>(), new HashSet<>())));
            inputs.put(competencyId, learners);
        }
        var links = repository.findMasteryExercises(competencyIds);
        if (!links.isEmpty()) {
            addExercises(repository, links, userIds, inputs);
        }

        var linkedUnits = repository.findMasteryLectureUnits(competencyIds, userIds);
        var unchecked = linkedUnits.stream().filter(unit -> !unit.completed()).map(unit -> unit.lectureUnitId()).collect(Collectors.toSet());
        var fractions = lectures.map(api -> api.findVideoFractions(userIds, unchecked)).orElse(Map.of());
        for (var unit : linkedUnits) {
            double fraction = unit.completed() ? 1 : fractions.getOrDefault(unit.userId(), Map.of()).getOrDefault(unit.lectureUnitId(), 0.0);
            var units = inputs.get(unit.competencyId()).get(unit.userId()).lectureUnits();
            units.add(new CompetencyLectureUnitMasteryCalculationDTO(unit.lectureUnitId(), fraction, unit.weight()));
        }
        return inputs;
    }

    private static void addExercises(CourseCompetencyRepository repository, List<MasteryExerciseDTO> links, Set<Long> userIds,
            Map<Long, Map<Long, CompetencyMasteryInputs>> inputs) {
        var exerciseIds = links.stream().map(MasteryExerciseDTO::exerciseId).collect(Collectors.toSet());
        var results = repository.findMasteryResults(exerciseIds, userIds).stream().collect(Collectors.groupingBy(row -> new Attempt(row.userId(), row.exerciseId())));
        Map<Attempt, Long> counts = new HashMap<>();
        for (var count : repository.findMasterySubmissionCounts(exerciseIds, userIds)) {
            counts.put(new Attempt(count.userId(), count.exerciseId()), count.submissions());
        }
        for (var link : links) {
            inputs.get(link.competencyId()).forEach((userId, input) -> {
                var key = new Attempt(userId, link.exerciseId());
                input.addExercise(link, results.getOrDefault(key, List.of()), counts.getOrDefault(key, 0L));
            });
        }
    }

    private void addExercise(MasteryExerciseDTO link, List<MasteryResultDTO> scores, long submissions) {
        if (scores.isEmpty()) {
            exercises.add(new CompetencyExerciseMasteryCalculationDTO(link.exerciseId(), link.maxPoints(), link.difficulty(), link.programming(), link.weight(), null, null, null,
                    submissions));
        }
        for (var score : scores) {
            var points = RoundingUtil.roundToNDecimalPlaces(score.score() * 0.01 * link.maxPoints(), link.accuracy());
            var modified = score.resultModified();
            exercises.add(new CompetencyExerciseMasteryCalculationDTO(link.exerciseId(), link.maxPoints(), link.difficulty(), link.programming(), link.weight(), score.score(),
                    points, modified != null ? modified : score.completed().toInstant(), submissions));
        }
    }
}

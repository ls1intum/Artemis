package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.CanonicalMaps;
import de.tum.cit.aet.artemis.hyperion.runtime.verification.GeneratedTestPlan;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCaseType;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTestCaseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseCreationScheduleService;

/** Applies verified grading plans and restores only the grading fields Hyperion changes. */
public final class GenerationGrading {

    private static final Logger log = LoggerFactory.getLogger(GenerationGrading.class);

    private final ProgrammingExerciseTestCaseRepository testCaseRepository;

    private final ProgrammingExerciseCreationScheduleService programmingExerciseCreationScheduleService;

    GenerationGrading(ProgrammingExerciseTestCaseRepository testCaseRepository, ProgrammingExerciseCreationScheduleService scheduleService) {
        this.testCaseRepository = testCaseRepository;
        this.programmingExerciseCreationScheduleService = scheduleService;
    }

    /** Immutable grading values, detached from the entities modified during generation. */
    public record Snapshot(Map<String, Grading> tests) implements Serializable {

        public static final Snapshot EMPTY = new Snapshot(Map.of());

        /**
         * @param cases test cases read together with the generation input or under the save reservation
         * @return detached values of the grading fields that a generated test plan can overwrite
         */
        public static Snapshot of(Iterable<ProgrammingExerciseTestCase> cases) {
            Map<String, Grading> values = new LinkedHashMap<>();
            for (var test : cases) {
                values.put(test.getTestName(), Grading.of(test));
            }
            return new Snapshot(values);
        }

        public Snapshot {
            // Keep detached grading snapshots deterministic across encoding round trips.
            tests = CanonicalMaps.copyOf(tests);
        }
    }

    /** Grading values captured for guarded restoration. */
    public record Grading(@Nullable Double weight, @Nullable Visibility visibility, @Nullable Double bonusPoints) implements Serializable {

        static Grading of(ProgrammingExerciseTestCase test) {
            return new Grading(test.getWeight(), test.getVisibility(), test.getBonusPoints());
        }
    }

    /** A concurrent edit detected before any changes were written. The fixed message is safe for the instructor. */
    public static final class GradingConflictException extends IllegalStateException {

        public GradingConflictException() {
            super("Grading changed while the revision was being prepared. Nothing was saved. Review the current grading and request a new revision.");
        }
    }

    Snapshot captureBeforeSave(ProgrammingExercise exercise, @Nullable String plan, @Nullable Snapshot expected) {
        var validated = validatePlan(exercise, plan);
        var current = capture(exercise.getId());
        // Instructors can change grading without touching repository heads or exercise metadata.
        if (validated != null && expected != null && !current.equals(expected)) {
            throw new GradingConflictException();
        }
        return current;
    }

    Snapshot capture(long exerciseId) {
        return Snapshot.of(testCaseRepository.findByExerciseId(exerciseId));
    }

    boolean canRestore(long exerciseId, Snapshot previous, Snapshot saved) {
        if (previous == null || saved == null) {
            return false;
        }
        Map<String, Grading> current = capture(exerciseId).tests();
        return current.keySet().containsAll(previous.tests().keySet()) && saved.tests().entrySet().stream().allMatch(
                entry -> Objects.equals(current.get(entry.getKey()), entry.getValue()) || Objects.equals(current.get(entry.getKey()), previous.tests().get(entry.getKey())));
    }

    void restore(long exerciseId, Snapshot previous, Snapshot saved) {
        if (!canRestore(exerciseId, previous, saved)) {
            throw new IllegalStateException("Test grading changed after generation; refusing to overwrite instructor edits");
        }
        List<ProgrammingExerciseTestCase> changed = new ArrayList<>();
        for (ProgrammingExerciseTestCase test : testCaseRepository.findByExerciseId(exerciseId)) {
            Grading target = previous.tests().get(test.getTestName());
            if (target != null && !target.equals(Grading.of(test))) {
                test.setWeight(target.weight());
                test.setVisibility(target.visibility());
                test.setBonusPoints(target.bonusPoints());
                changed.add(test);
            }
        }
        if (!changed.isEmpty()) {
            testCaseRepository.saveAll(changed);
        }
        if (!previous.equals(saved)) {
            programmingExerciseCreationScheduleService.scheduleOperations(exerciseId);
        }
    }

    static @Nullable GeneratedTestPlan validatePlan(ProgrammingExercise exercise, @Nullable String testPlanJson) {
        if (testPlanJson == null || testPlanJson.isBlank()) {
            return null;
        }
        GeneratedTestPlan plan = GeneratedTestPlan.parse(testPlanJson);
        if (!plan.hiddenEntries().isEmpty() && exercise.getDueDate() == null) {
            throw new IllegalStateException("The verified test plan contains AFTER_DUE_DATE tests, but exercise " + exercise.getId() + " has no due date");
        }
        return plan;
    }

    void apply(ProgrammingExercise exercise, @Nullable String testPlanJson, Runnable beforeDurableMutation) {
        GeneratedTestPlan plan = validatePlan(exercise, testPlanJson);
        if (plan == null) {
            return;
        }
        // Build synchronization retains replaced tests as inactive rows. Only the active suite must match the verified plan.
        Map<String, ProgrammingExerciseTestCase> byName = testCaseRepository.findByExerciseId(exercise.getId()).stream().filter(ProgrammingExerciseTestCase::isActive)
                .collect(Collectors.toMap(ProgrammingExerciseTestCase::getTestName, testCase -> testCase, (first, second) -> first));
        List<String> plannedStructuralNames = plan.tests().stream().map(GeneratedTestPlan.Entry::name).filter(byName::containsKey)
                .filter(name -> byName.get(name).getType() == ProgrammingExerciseTestCaseType.STRUCTURAL).sorted().toList();
        if (!plannedStructuralNames.isEmpty()) {
            throw new IllegalStateException("The verified test plan contains server-classified structural tests, which cannot carry grading decisions: " + plannedStructuralNames);
        }
        List<String> unresolvedNames = plan.tests().stream().map(GeneratedTestPlan.Entry::name).filter(name -> !byName.containsKey(name)).sorted().toList();
        List<String> unplannedNames = byName.values().stream().filter(testCase -> testCase.getType() != ProgrammingExerciseTestCaseType.STRUCTURAL)
                .map(ProgrammingExerciseTestCase::getTestName).filter(name -> plan.tests().stream().noneMatch(entry -> entry.name().equals(name))).sorted().toList();
        if (!unresolvedNames.isEmpty() || !unplannedNames.isEmpty()) {
            throw new IllegalStateException(
                    "The synchronized test cases no longer match the verified test plan. Missing saved tests: " + unresolvedNames + "; unplanned saved tests: " + unplannedNames);
        }
        List<ProgrammingExerciseTestCase> changed = new ArrayList<>();
        Map<String, Double> effectiveWeights = plan.effectiveWeightsByName();
        for (GeneratedTestPlan.Entry entry : plan.tests()) {
            ProgrammingExerciseTestCase testCase = byName.get(entry.name());
            Double weight = effectiveWeights.get(entry.name());
            Visibility visibility = "AFTER_DUE_DATE".equals(entry.visibility()) ? Visibility.AFTER_DUE_DATE : Visibility.ALWAYS;
            Double bonusPoints = entry.purpose() == GeneratedTestPlan.Purpose.PRESERVATION ? 0.0 : testCase.getBonusPoints();
            if (!Objects.equals(testCase.getWeight(), weight) || testCase.getVisibility() != visibility || !Objects.equals(testCase.getBonusPoints(), bonusPoints)) {
                testCase.setWeight(weight);
                testCase.setVisibility(visibility);
                testCase.setBonusPoints(bonusPoints);
                changed.add(testCase);
            }
        }
        byName.values().stream().filter(testCase -> testCase.getType() == ProgrammingExerciseTestCaseType.STRUCTURAL).forEach(testCase -> {
            if (!Objects.equals(testCase.getWeight(), 0.0) || testCase.getVisibility() != Visibility.ALWAYS) {
                testCase.setWeight(0.0);
                testCase.setVisibility(Visibility.ALWAYS);
                changed.add(testCase);
            }
        });
        if (!changed.isEmpty()) {
            beforeDurableMutation.run();
            testCaseRepository.saveAll(changed);
        }
        boolean scheduleDueDateRecalculation = !plan.hiddenEntries().isEmpty();
        log.info("Applied generated test plan to exercise {}: updated grading for {} tests; plan contains {} tests hidden until the due date", exercise.getId(), changed.size(),
                plan.hiddenEntries().size());
        if (scheduleDueDateRecalculation) {
            programmingExerciseCreationScheduleService.scheduleOperations(exercise.getId());
        }
    }

}

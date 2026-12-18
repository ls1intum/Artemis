package de.tum.cit.aet.artemis.plagiarism.api.dtos;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

public record PlagiarismMapping(Map<Long, Map<Long, PlagiarismCase>> studentIdToExerciseIdToPlagiarismCaseMap) {

    /**
     * Orders cases by how strongly they affect the score: by the severity of their verdict, and between two point deductions by the deducted percentage.
     */
    private static final Comparator<PlagiarismCase> BY_SEVERITY = Comparator.comparing(PlagiarismCase::getVerdict, PlagiarismVerdict.BY_SEVERITY)
            .thenComparingInt(PlagiarismCase::getVerdictPointDeduction);

    /**
     * Factory method to create a PlagiarismMapping from a PlagiarismCase collection.
     * Useful for creating PlagiarismMapping from a database repository response.
     *
     * @param plagiarismCases a collection of relavant plagiarism cases with student/team ids and exercise ids present
     * @return a populated PlagiarismMapping instance
     */
    public static PlagiarismMapping createFromPlagiarismCases(Collection<PlagiarismCase> plagiarismCases) {
        Map<Long, Map<Long, PlagiarismCase>> outerMap = new HashMap<>();
        for (PlagiarismCase plagiarismCase : plagiarismCases) {
            for (User student : plagiarismCase.getStudents()) {
                var innerMap = outerMap.computeIfAbsent(student.getId(), studentId -> new HashMap<>());
                // Should a student have more than one case for the same exercise, the more severe case counts, independent of the order of the cases
                innerMap.merge(plagiarismCase.getExercise().getId(), plagiarismCase, PlagiarismMapping::moreSevere);
            }
        }
        return new PlagiarismMapping(outerMap);
    }

    private static PlagiarismCase moreSevere(PlagiarismCase first, PlagiarismCase second) {
        return BY_SEVERITY.compare(first, second) >= 0 ? first : second;
    }

    /**
     * Returns an empty PlagiarismMapping.
     */
    public static PlagiarismMapping empty() {
        return new PlagiarismMapping(Map.of());
    }

    public PlagiarismCase getPlagiarismCase(Long studentId, Long exerciseId) {
        var innerMap = studentIdToExerciseIdToPlagiarismCaseMap.get(studentId);
        return innerMap != null ? innerMap.get(exerciseId) : null;
    }

    public Map<Long, PlagiarismCase> getPlagiarismCasesForStudent(Long studentId) {
        return studentIdToExerciseIdToPlagiarismCaseMap.getOrDefault(studentId, Map.of());
    }

    public boolean studentHasVerdict(Long studentId, PlagiarismVerdict plagiarismVerdict) {
        var innerMap = getPlagiarismCasesForStudent(studentId);
        return innerMap.values().stream().anyMatch(plagiarismCase -> plagiarismVerdict.equals(plagiarismCase.getVerdict()));
    }
}

package de.tum.cit.aet.artemis.plagiarism.api.dtos;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

public record PlagiarismMapping(Map<Long, Map<Long, PlagiarismCaseScoreDTO>> studentIdToExerciseIdToPlagiarismCaseMap) {

    /**
     * Resolve duplicate verdicts per student and exercise, using the same precedence as course grading.
     *
     * @param cases the score-relevant fields, one row per affected student
     * @return the strongest verdict per student and exercise
     */
    public static PlagiarismMapping fromScores(Collection<PlagiarismCaseScoreDTO> cases) {
        Map<Long, Map<Long, PlagiarismCaseScoreDTO>> byStudent = new HashMap<>();
        for (var row : cases) {
            byStudent.computeIfAbsent(row.studentId(), _ -> new HashMap<>()).merge(row.exerciseId(), row, PlagiarismCaseScoreDTO::moreSevere);
        }
        return new PlagiarismMapping(byStudent);
    }

    /**
     * Returns an empty PlagiarismMapping.
     */
    public static PlagiarismMapping empty() {
        return new PlagiarismMapping(Map.of());
    }

    public PlagiarismCaseScoreDTO getPlagiarismCase(Long studentId, Long exerciseId) {
        var innerMap = studentIdToExerciseIdToPlagiarismCaseMap.get(studentId);
        return innerMap != null ? innerMap.get(exerciseId) : null;
    }

    public Map<Long, PlagiarismCaseScoreDTO> getPlagiarismCasesForStudent(Long studentId) {
        return studentIdToExerciseIdToPlagiarismCaseMap.getOrDefault(studentId, Map.of());
    }

    public boolean studentHasVerdict(Long studentId, PlagiarismVerdict plagiarismVerdict) {
        var innerMap = getPlagiarismCasesForStudent(studentId);
        return innerMap.values().stream().anyMatch(plagiarismCase -> plagiarismVerdict.equals(plagiarismCase.verdict()));
    }
}

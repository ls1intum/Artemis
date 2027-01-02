package de.tum.cit.aet.artemis.programming.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * DTO for a programming exercise task, used both for GET {@code tasks} (active test cases only) and GET
 * {@code tasks-with-unassigned-test-cases} (all test cases, plus a synthetic {@code id == null} "not assigned to
 * task" entry).
 * <p>
 * {@code tasks-with-unassigned-test-cases} returns a {@code List}, as it did before: the synthetic unassigned task
 * carries a {@code null} id, so a {@code Set} would collapse it against any other id-less entry. {@code tasks} keeps
 * the {@code Set} it returned before.
 *
 * @param id        the task id; {@code null} for the synthetic "not assigned to task" entry
 * @param taskName  the task name as written in the problem statement
 * @param testCases the test cases assigned to the task
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseTaskDTO(Long id, String taskName, List<ProgrammingExerciseTestCaseResponseDTO> testCases) {

    /**
     * Copies this task without its inactive test cases.
     *
     * @return the task with only its active test cases
     */
    public ProgrammingExerciseTaskDTO withoutInactiveTestCases() {
        return new ProgrammingExerciseTaskDTO(id, taskName, testCases.stream().filter(ProgrammingExerciseTestCaseResponseDTO::active).toList());
    }
}

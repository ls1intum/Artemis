package de.tum.cit.aet.artemis.exam.dto;

import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The counts that the exam management shows in addition to the exam itself.
 *
 * @param examUsers                the number of registered students
 * @param participations           the number of participations of each exercise, without test runs
 * @param quizExercisesWithTestRun the quiz exercises that have at least one test run
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamCountsDTO(long examUsers, Map<Long, Long> participations, Set<Long> quizExercisesWithTestRun) {
}

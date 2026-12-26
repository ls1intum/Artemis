package de.tum.cit.aet.artemis.exam.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One session for the instructor's comparison, without session tokens or submission data. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSessionAnalysisDTO(long id, long studentExamId, Boolean testRun, long examId, long courseId, long userId, String login, String browserFingerprintHash,
        String ipAddress, String userAgent, Instant createdDate) {
}

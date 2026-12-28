package de.tum.cit.aet.artemis.exam.dto.conduction;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamSession;

/**
 * Projection of an {@link ExamSession} for the conduction payload.
 * <p>
 * Only the non-sensitive fields the client needs are carried: the {@code sessionToken} the client echoes back on
 * reconnect and the {@code initialSession} flag. The fingerprint / IP / user-agent details must not reach the student,
 * so they are not modelled here.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSessionForConductionDTO(long id, String sessionToken, boolean initialSession, Instant createdDate) {

    /**
     * Converts an ExamSession into an ExamSessionForConductionDTO.
     *
     * @param examSession    the exam session to convert
     * @param initialSession whether it is the first session of its student exam
     * @return the converted DTO
     */
    public static ExamSessionForConductionDTO of(ExamSession examSession, boolean initialSession) {
        return new ExamSessionForConductionDTO(examSession.getId(), examSession.getSessionToken(), initialSession, examSession.getCreatedDate());
    }
}

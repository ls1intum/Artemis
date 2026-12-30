package de.tum.cit.aet.artemis.atlas.dto.practice;

import java.time.ZonedDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.practice.PracticeSession;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeSessionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long courseId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ZonedDateTime startTime, List<PracticeQuestionDTO> questions) {

    public static PracticeSessionDTO of(PracticeSession session, List<PracticeQuestionDTO> questions) {
        return new PracticeSessionDTO(session.getId(), session.getCourse().getId(), session.getStartTime(), questions);
    }
}

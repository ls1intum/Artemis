package de.tum.cit.aet.artemis.iris.dto.export;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionRequestStatus;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;

/**
 * An Iris chat of a study exercise in the export of the solution study, with the messages since the student's start.
 *
 * @param login     the student's login, the same as in the groups
 * @param group     the student's group
 * @param sessionId the chat
 * @param messages  the messages since the start
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionStudyChatExportDTO(String login, IrisSolutionGroup group, long sessionId, List<StudyMessageDTO> messages) {

    /** Only a student message has a classification and only an Iris answer has containsSolution, which marks the answer to a confirmed SHOW_SOLUTION decision. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StudyMessageDTO(long id, ZonedDateTime sentAt, IrisMessageSender sender, String content, @Nullable Boolean helpful,
            @Nullable IrisSolutionRequestStatus classification, @Nullable Boolean containsSolution, List<IrisSolutionChoice> choices,
            @Nullable IrisSolutionOfferResponseDTO response, @Nullable Long reflectedSolutionMessageId) {
    }
}

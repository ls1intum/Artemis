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
 * @param participant the student's number in the export, the same as in the groups
 * @param group       the student's group
 * @param sessionId   the chat
 * @param messages    the messages since the start
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionStudyChatExportDTO(int participant, IrisSolutionGroup group, long sessionId, List<StudyMessageDTO> messages) {

    /** Classification belongs to the student request. A solution is the Iris answer linked to a confirmed SHOW_SOLUTION decision. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StudyMessageDTO(long id, ZonedDateTime sentAt, IrisMessageSender sender, String content, @Nullable Boolean helpful, IrisSolutionRequestStatus classification,
            boolean containsSolution, List<IrisSolutionChoice> choices, @Nullable IrisSolutionOfferResponseDTO response, @Nullable Long reflectedSolutionMessageId) {
    }
}

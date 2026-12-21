package de.tum.cit.aet.artemis.iris.dto.export;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;

/**
 * An Iris chat of a study exercise in the export of the solution study, with the messages since the student's start.
 *
 * @param participant the student's number in the export, the same as in the groups
 * @param group       the student's group
 * @param sessionId   the chat
 * @param messages    the messages since the start
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionStudyChatExportDTO(int participant, IrisSolutionGroup group, long sessionId, List<IrisMessageExportDTO> messages) {
}

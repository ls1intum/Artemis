package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.atlas.domain.competency.LearningPath;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPathInformationDTO(long id, UserNameAndLoginDTO user, int progress) {

    /** Builds the same public name as the single-path response using only the selected user columns. */
    public LearningPathInformationDTO(long id, String login, String firstName, String lastName, int progress) {
        this(id, new UserNameAndLoginDTO(login, firstName, lastName), progress);
    }

    public static LearningPathInformationDTO of(LearningPath learningPath) {
        return new LearningPathInformationDTO(learningPath.getId(), UserNameAndLoginDTO.of(learningPath.getUser()), learningPath.getProgress());
    }
}

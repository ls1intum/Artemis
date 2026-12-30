package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AnswerMessageDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, AuthorDTO author, ZonedDateTime creationDate, ZonedDateTime updatedDate,
        String content, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isSaved, List<ReactionDTO> reactions, Boolean resolvesPost, Double confidenceScore,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean verified, VerifiedByDTO verifiedBy, ZonedDateTime verifiedAt, ParentPostDTO post) {

    public AnswerMessageDTO(AnswerPost answerPost, boolean isSaved) {
        this(answerPost.getId(), AuthorDTO.fromUser(answerPost.getAuthor()), answerPost.getCreationDate(), answerPost.getUpdatedDate(), answerPost.getContent(), isSaved,
                answerPost.getReactions().stream().map(ReactionDTO::new).toList(), answerPost.doesResolvePost(), answerPost.getConfidenceScore(), answerPost.isVerified(),
                VerifiedByDTO.fromUser(answerPost.getVerifiedBy()), answerPost.getVerifiedAt(),
                answerPost.getPost() != null ? new ParentPostDTO(answerPost.getPost().getId()) : null);
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record VerifiedByDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String login, String firstName, String lastName) {

        public static VerifiedByDTO fromUser(User user) {
            return user == null ? null : new VerifiedByDTO(user.getId(), user.getLogin(), user.getFirstName(), user.getLastName());
        }
    }
}

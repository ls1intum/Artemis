package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.account.dto.UserSummaryDTO;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Cycle-free projection of {@link AnswerPost} for REST and websocket responses.
 * <p>
 * The {@link #post} field carries only a {@link AnswerParentPostRefDTO} — the parent post's id
 * plus a cycle-free {@link ConversationRefDTO}. That is enough for the web client to route the
 * answer to the correct conversation (its {@code AnswerPostService} reads
 * {@code answerPost.post.conversation} to disambiguate communication vs plagiarism answer-post
 * endpoints) while still cutting the {@code Post ↔ AnswerPost} JSON cycle that triggers Jackson's
 * cyclic-reference race during integration test deserialization. {@link AnswerParentPostRefDTO}
 * does not expose the parent's {@code reactions} or {@code answers} collections, so the cycle
 * {@code AnswerPost.post → Post.answers → AnswerPost.post → ...} cannot be reconstructed from the
 * wire payload.
 *
 * @param id                   the answer id
 * @param author               the author of the answer
 * @param authorRole           the role of the author in the course, {@code null} if it was not determined
 * @param creationDate         when the answer was created
 * @param updatedDate          when the answer was last edited, {@code null} if never edited
 * @param content              the answer content
 * @param resolvesPost         whether the answer resolves the parent post
 * @param isSaved              whether the requesting user has bookmarked the answer
 * @param hasForwardedMessages whether this answer has forwarded messages attached
 * @param post                 cycle-free parent-post reference (id + conversation) for client routing
 * @param reactions            reactions on the answer
 * @param verified             whether an Iris-generated answer has been verified by a tutor; the client uses this to gate the tutor approve/edit/reject controls.
 *                                 Unverified Iris replies are stripped before they reach students, so this only ever surfaces a pending reply to tutors. The
 *                                 confidence score, verifier and verification timestamp are intentionally not exposed here — they are only needed by the tutor
 *                                 review notification ({@code IrisResponseNeedsReviewNotification}), not the thread, so they are kept off the per-answer wire shape.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AnswerPostResponseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable UserSummaryDTO author, @Nullable UserRole authorRole,
        @Nullable ZonedDateTime creationDate, @Nullable ZonedDateTime updatedDate, @Nullable String content,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean resolvesPost, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @JsonProperty("isSaved") boolean isSaved,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasForwardedMessages, @Nullable AnswerParentPostRefDTO post, Set<ReactionResponseDTO> reactions,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean verified) {

    /**
     * Build an {@link AnswerPostResponseDTO} from an {@link AnswerPost} entity.
     *
     * @param answerPost the entity to project; must not be {@code null}
     * @param details    the author roles and the bookmarks of the viewer
     * @return the projected response
     */
    public static AnswerPostResponseDTO from(AnswerPost answerPost, PostingDetailsDTO details) {
        Set<ReactionResponseDTO> reactions = answerPost.getReactions() == null ? Set.of()
                : answerPost.getReactions().stream().map(ReactionResponseDTO::from).collect(Collectors.toUnmodifiableSet());
        return new AnswerPostResponseDTO(answerPost.getId(), UserSummaryDTO.from(answerPost.getAuthor()), details.authorRole(answerPost), answerPost.getCreationDate(),
                answerPost.getUpdatedDate(), answerPost.getContent(), Boolean.TRUE.equals(answerPost.doesResolvePost()), details.savedAnswerIds().contains(answerPost.getId()),
                answerPost.getHasForwardedMessages(), AnswerParentPostRefDTO.from(answerPost.getPost()), reactions, answerPost.isVerified());
    }

    /**
     * @param answer       the projected answer
     * @param conversation the conversation of the answered post, or null for a post of a plagiarism case
     * @param authorRole   the role of the author in the course, or null if it was not determined
     * @param reactions    the reactions on the answer
     * @return the response without a bookmark
     */
    public static AnswerPostResponseDTO of(AnswerPostRowDTO answer, @Nullable ConversationRefDTO conversation, @Nullable UserRole authorRole, Set<ReactionResponseDTO> reactions) {
        return new AnswerPostResponseDTO(answer.id(), answer.author().toSummary(), authorRole, answer.creationDate(), answer.updatedDate(), answer.content(),
                Boolean.TRUE.equals(answer.resolvesPost()), false, answer.hasForwardedMessages(), new AnswerParentPostRefDTO(answer.postId(), conversation), reactions,
                answer.verified());
    }

    /** Returns the intentionally shared message without private conversation metadata, reactions, or thread contents. */
    public static AnswerPostResponseDTO fromForwardedSource(AnswerPostRowDTO answer) {
        return new AnswerPostResponseDTO(answer.id(), answer.author().toSummary(), null, answer.creationDate(), answer.updatedDate(), answer.content(),
                Boolean.TRUE.equals(answer.resolvesPost()), false, false, null, Set.of(), answer.verified());
    }
}

package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.account.dto.UserSummaryDTO;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.UserRole;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseRefDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Cycle-free projection of {@link Post} for REST and websocket responses.
 * <p>
 * Mirrors the wire shape produced today by serializing the {@code Post} entity with its
 * {@code @JsonIncludeProperties}/{@code @JsonIgnoreProperties} configuration, but replaces every
 * nested entity reference with a cycle-free DTO so Jackson cannot hit its cyclic-reference race
 * during integration test deserialization (see {@code JacksonDeserializerInitializationConfig}).
 *
 * <h4>Cycle breaks</h4>
 * <ul>
 * <li>{@code Post.reactions} → {@link ReactionResponseDTO} which drops the {@code post}/{@code answerPost} back-refs.</li>
 * <li>{@code Post.answers} → {@link AnswerPostResponseDTO} which drops the {@code post} back-ref.</li>
 * <li>{@code Post.conversation} → {@link ConversationRefDTO} which carries only id/type/name plus the channel flags the client reads.</li>
 * <li>{@code Post.plagiarismCase} → {@link PlagiarismCaseRefDTO} which carries only the id.</li>
 * <li>{@code Post.author} → {@link UserSummaryDTO} which carries id/name/imageUrl/bot — matching the pre-refactor wire shape from {@code @JsonIncludeProperties} on
 * {@code Posting.author}.</li>
 * </ul>
 *
 * @param id                   the post id
 * @param author               the author of the post
 * @param authorRole           the role of the author in the course, {@code null} if it was not determined
 * @param creationDate         when the post was created
 * @param updatedDate          when the post was last edited, {@code null} if never edited
 * @param content              the post content
 * @param title                the post title, {@code null} for messages
 * @param visibleForStudents   whether the post is visible to students
 * @param displayPriority      the display priority (e.g. pinned, none)
 * @param conversation         the conversation the post belongs to
 * @param plagiarismCase       the plagiarism case the post belongs to, {@code null} for regular messages
 * @param resolved             whether the post is marked as resolved
 * @param isSaved              whether the requesting user has bookmarked the post
 * @param hasForwardedMessages whether this post has forwarded messages attached
 * @param reactions            reactions on the post
 * @param answers              answers on the post, ordered by creation date ascending
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostResponseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable UserSummaryDTO author, @Nullable UserRole authorRole,
        @Nullable ZonedDateTime creationDate, @Nullable ZonedDateTime updatedDate, @Nullable String content, @Nullable String title, @Nullable Boolean visibleForStudents,
        @Nullable DisplayPriority displayPriority, @Nullable ConversationRefDTO conversation, @Nullable PlagiarismCaseRefDTO plagiarismCase,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean resolved, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @JsonProperty("isSaved") boolean isSaved,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasForwardedMessages, Set<ReactionResponseDTO> reactions, List<AnswerPostResponseDTO> answers) {

    /**
     * Build a {@link PostResponseDTO} from a {@link Post} entity.
     *
     * @param post    the entity to project; must not be {@code null}
     * @param details the author roles and the bookmarks of the viewer
     * @return the projected response
     */
    public static PostResponseDTO from(Post post, PostingDetailsDTO details) {
        Set<ReactionResponseDTO> reactions = post.getReactions() == null ? Set.of()
                : post.getReactions().stream().map(ReactionResponseDTO::from).collect(Collectors.toUnmodifiableSet());
        return from(post, reactions, details);
    }

    /**
     * @param post      post with its replies
     * @param reactions projected reactions for this post
     * @param details   the author roles and the bookmarks of the viewer
     * @return the same response without reading the post's reaction collection
     */
    public static PostResponseDTO from(Post post, Set<ReactionResponseDTO> reactions, PostingDetailsDTO details) {
        List<AnswerPostResponseDTO> answers = post.getAnswers() == null ? List.of()
                : post.getAnswers().stream()
                        // Sort by creation date with a stable id tie-breaker so two answers with identical
                        // timestamps come back in the same order on every request — otherwise the source
                        // HashSet's iteration order would surface flaky payload ordering in clients.
                        .sorted(Comparator.comparing((AnswerPost a) -> a.getCreationDate(), Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(AnswerPost::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                        .map(answer -> AnswerPostResponseDTO.from(answer, details)).toList();
        return new PostResponseDTO(post.getId(), UserSummaryDTO.from(post.getAuthor()), details.authorRole(post), post.getCreationDate(), post.getUpdatedDate(), post.getContent(),
                post.getTitle(), post.isVisibleForStudents(), post.getDisplayPriority(), ConversationRefDTO.from(post.getConversation()),
                PlagiarismCaseRefDTO.from(post.getPlagiarismCase()), post.isResolved(), details.savedPostIds().contains(post.getId()), post.getHasForwardedMessages(), reactions,
                answers);
    }

    /**
     * @param post         the projected post
     * @param conversation the conversation of the post, or null for a post of a plagiarism case
     * @param authorRole   the role of the author in the course, or null if it was not determined
     * @param reactions    the reactions on the post
     * @param answers      the answers in the order to show
     * @return the response without a bookmark
     */
    public static PostResponseDTO of(PostRowDTO post, @Nullable ConversationRefDTO conversation, @Nullable UserRole authorRole, Set<ReactionResponseDTO> reactions,
            List<AnswerPostResponseDTO> answers) {
        var plagiarismCase = post.plagiarismCaseId() == null ? null : new PlagiarismCaseRefDTO(post.plagiarismCaseId());
        return new PostResponseDTO(post.id(), post.author().toSummary(), authorRole, post.creationDate(), post.updatedDate(), post.content(), post.title(),
                post.visibleForStudents(), post.displayPriority(), conversation, plagiarismCase, post.resolved(), false, post.hasForwardedMessages(), reactions, answers);
    }

    /** Returns the intentionally shared message without private conversation metadata, reactions, or thread contents. */
    public static PostResponseDTO fromForwardedSource(PostRowDTO post) {
        return new PostResponseDTO(post.id(), post.author().toSummary(), null, post.creationDate(), post.updatedDate(), post.content(), post.title(), null, null, null, null, false,
                false, false, Set.of(), List.of());
    }
}

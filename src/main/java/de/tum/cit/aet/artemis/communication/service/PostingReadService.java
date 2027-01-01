package de.tum.cit.aet.artemis.communication.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.communication.domain.UserRole;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostRowDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationRefDTO;
import de.tum.cit.aet.artemis.communication.dto.PostReactionDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostRowDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingAuthorRowDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingConversationRowDTO;
import de.tum.cit.aet.artemis.communication.dto.ReactionResponseDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.ConversationMessageRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ConversationRepository;

/**
 * Reads postings with one query for each kind of data, independent of the number of postings.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class PostingReadService {

    private final ConversationMessageRepository conversationMessageRepository;

    private final AnswerPostRepository answerPostRepository;

    private final ConversationRepository conversationRepository;

    public PostingReadService(ConversationMessageRepository conversationMessageRepository, AnswerPostRepository answerPostRepository,
            ConversationRepository conversationRepository) {
        this.conversationMessageRepository = conversationMessageRepository;
        this.answerPostRepository = answerPostRepository;
        this.conversationRepository = conversationRepository;
    }

    /**
     * @param conversationIds the conversations of the postings, with null for a posting of a plagiarism case
     * @return the conversations by id
     */
    public Map<Long, PostingConversationRowDTO> findConversations(Stream<Long> conversationIds) {
        Set<Long> ids = conversationIds.filter(Objects::nonNull).collect(Collectors.toSet());
        List<PostingConversationRowDTO> conversations = ids.isEmpty() ? List.of() : conversationRepository.findPostingConversations(ids);
        // a HashMap, because the callers look up postings without a conversation and remove conversations
        return conversations.stream().collect(Collectors.toMap(PostingConversationRowDTO::id, Function.identity(), (first, second) -> first, HashMap::new));
    }

    /**
     * @param postIds the ids of the posts
     * @return the reactions by post
     */
    public Map<Long, List<PostReactionDTO>> findPostReactions(Collection<Long> postIds) {
        return groupByPosting(postIds.isEmpty() ? List.of() : conversationMessageRepository.findPostReactions(postIds));
    }

    /**
     * @param answerIds the ids of the answers
     * @return the reactions by answer
     */
    public Map<Long, List<PostReactionDTO>> findAnswerReactions(Collection<Long> answerIds) {
        return groupByPosting(answerIds.isEmpty() ? List.of() : answerPostRepository.findAnswerReactions(answerIds));
    }

    private static Map<Long, List<PostReactionDTO>> groupByPosting(List<PostReactionDTO> reactions) {
        return reactions.stream().collect(Collectors.groupingBy(PostReactionDTO::postingId));
    }

    /**
     * Adds the reactions and answers to posts that the viewer may read.
     *
     * @param posts                  the posts
     * @param conversations          the conversations of the posts by id
     * @param showPendingIrisReplies whether the viewer is a tutor, who also sees the Iris replies that nobody has approved
     * @param findAuthorRoles        finds the roles of the authors by user id
     * @return the responses in the order of the posts
     */
    public List<PostResponseDTO> createPostResponses(List<PostRowDTO> posts, Map<Long, PostingConversationRowDTO> conversations, boolean showPendingIrisReplies,
            Function<Set<Long>, Map<Long, UserRole>> findAuthorRoles) {
        if (posts.isEmpty()) {
            return List.of();
        }
        var postIds = posts.stream().map(PostRowDTO::id).toList();
        var answers = answerPostRepository.findRowsByPostIdIn(postIds).stream().filter(answer -> showPendingIrisReplies || !answer.isUnverifiedIrisReply()).toList();
        var authorRoles = findAuthorRoles.apply(Stream.concat(posts.stream().map(PostRowDTO::author), answers.stream().map(AnswerPostRowDTO::author)).map(PostingAuthorRowDTO::id)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        var answersByPost = createAnswerResponses(answers, conversations, authorRoles).stream().collect(Collectors.groupingBy(answer -> answer.post().id()));
        var reactions = findPostReactions(postIds);
        return posts.stream().map(post -> PostResponseDTO.of(post, conversationReference(conversations, post.conversationId()), authorRole(authorRoles, post.author()),
                toResponses(reactions.get(post.id())), answersByPost.getOrDefault(post.id(), List.of()))).toList();
    }

    /**
     * Adds the reactions to answers that the viewer may read.
     *
     * @param answers       the answers
     * @param conversations the conversations of the answered posts by id
     * @param authorRoles   the roles of the authors by user id
     * @return the responses in the order of the answers
     */
    public List<AnswerPostResponseDTO> createAnswerResponses(List<AnswerPostRowDTO> answers, Map<Long, PostingConversationRowDTO> conversations, Map<Long, UserRole> authorRoles) {
        var reactions = findAnswerReactions(answers.stream().map(AnswerPostRowDTO::id).toList());
        return answers.stream().map(answer -> AnswerPostResponseDTO.of(answer, conversationReference(conversations, answer.conversationId()),
                authorRole(authorRoles, answer.author()), toResponses(reactions.get(answer.id())))).toList();
    }

    private static @Nullable UserRole authorRole(Map<Long, UserRole> authorRoles, PostingAuthorRowDTO author) {
        return author.id() == null ? null : authorRoles.get(author.id());
    }

    private static @Nullable ConversationRefDTO conversationReference(Map<Long, PostingConversationRowDTO> conversations, @Nullable Long conversationId) {
        var conversation = conversationId == null ? null : conversations.get(conversationId);
        return conversation == null ? null : conversation.toReference();
    }

    private static Set<ReactionResponseDTO> toResponses(@Nullable List<PostReactionDTO> reactions) {
        return reactions == null ? Set.of() : reactions.stream().map(PostReactionDTO::toResponse).collect(Collectors.toUnmodifiableSet());
    }
}

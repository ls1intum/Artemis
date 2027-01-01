package de.tum.cit.aet.artemis.communication.repository;

import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getAnsweredOrReactedSpecification;
import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getConversationsSpecification;
import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getCourseWideChannelsSpecification;
import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getPinnedSpecification;
import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getSearchTextAndAuthorSpecification;
import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getSortSpecification;
import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getUnresolvedSpecification;
import static de.tum.cit.aet.artemis.communication.repository.MessageSpecs.getUnverifiedIrisAnswersSpecification;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.dto.PostContextFilterDTO;
import de.tum.cit.aet.artemis.communication.dto.PostReactionDTO;
import de.tum.cit.aet.artemis.communication.dto.ReactionResponseDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;

/**
 * Spring Data repository for the Message (Post) entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ConversationMessageRepository extends ArtemisJpaRepository<Post, Long>, CustomPostRepository {

    Logger log = LoggerFactory.getLogger(ConversationMessageRepository.class);

    /**
     * Persist a message and its recipients' unread counters as one unit. A reader must not see the message while
     * its increment is still pending, or acknowledging that message can be overwritten by the late increment.
     *
     * @param message the new conversation message
     * @return the persisted message
     */
    @Transactional // the message and its unread increments must become visible together
    default Post saveWithUnreadMessages(Post message) {
        Post saved = save(message);
        incrementUnreadMessagesCountOfParticipants(saved.getConversation().getId(), saved.getAuthor().getId());
        return saved;
    }

    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ConversationParticipant conversationParticipant
            SET conversationParticipant.unreadMessagesCount = conversationParticipant.unreadMessagesCount + 1
            WHERE conversationParticipant.conversation.id = :conversationId
                AND conversationParticipant.user.id <> :senderId
                AND conversationParticipant.unreadMessagesCount IS NOT NULL
                AND conversationParticipant.isMuted = FALSE
            """)
    void incrementUnreadMessagesCountOfParticipants(@Param("conversationId") Long conversationId, @Param("senderId") Long senderId);

    /**
     * Configures the search specifications based on the provided filter criteria.
     *
     * @param specification                The existing specification to be configured.
     * @param postContextFilter            Filtering and sorting properties for post objects.
     * @param userId                       The id of the user for which the messages should be returned.
     * @param includeUnverifiedIrisAnswers whether the requester may read pending Iris replies
     * @return A Specification object configured with search criteria.
     */
    private Specification<Post> configureSearchSpecification(Specification<Post> specification, PostContextFilterDTO postContextFilter, long userId,
            boolean includeUnverifiedIrisAnswers) {
        return specification
        // @formatter:off
            .and(getSearchTextAndAuthorSpecification(postContextFilter.searchText(), postContextFilter.authorIds(), includeUnverifiedIrisAnswers))
            .and(getCourseWideChannelsSpecification(Boolean.TRUE.equals(postContextFilter.filterToCourseWide()), postContextFilter.courseId()))
            .and(getAnsweredOrReactedSpecification(Boolean.TRUE.equals(postContextFilter.filterToAnsweredOrReacted()), userId))
            .and(getUnresolvedSpecification(Boolean.TRUE.equals(postContextFilter.filterToUnresolved())))
            .and(getPinnedSpecification(Boolean.TRUE.equals(postContextFilter.pinnedOnly())))
            .and(getUnverifiedIrisAnswersSpecification(Boolean.TRUE.equals(postContextFilter.filterToUnverifiedIris()), User.IRIS_BOT_LOGIN))
            .and(getSortSpecification(true, postContextFilter.postSortCriterion(), postContextFilter.sortingOrder()));
            // @formatter:on
    }

    /**
     * Generates SQL Query via specifications to find and sort Messages
     *
     * @param postContextFilter            filtering and sorting properties for post objects
     * @param pageable                     paging object which contains the page number and number of records to fetch
     * @param userId                       the id of the user for which the messages should be returned
     * @param includeUnverifiedIrisAnswers whether the requester may read pending Iris replies
     * @return returns a Page of Messages
     */
    @Transactional(readOnly = true)
    default Page<MessageRow> findMessages(PostContextFilterDTO postContextFilter, Pageable pageable, long userId, boolean includeUnverifiedIrisAnswers) {
        var specification = getConversationsSpecification(postContextFilter.conversationIds());
        specification = configureSearchSpecification(specification, postContextFilter, userId, includeUnverifiedIrisAnswers);
        // Fetch all necessary attributes to avoid lazy loading (even though relations are defined as EAGER in the domain class, specification queries do not respect this)
        return findPostsWithSpecification(pageable, specification);
    }

    private PageImpl<MessageRow> findPostsWithSpecification(Pageable pageable, Specification<Post> specification) {
        // Only fetch the postIds without any left joins to avoid that Hibernate loads all objects and creates the page in Java
        long start = System.nanoTime();
        Page<Long> postIds = findPostIdsWithSpecification(specification, pageable);
        log.debug("findPostIdsWithSpecification took {}", TimeLogUtil.formatDurationFrom(start));
        // Fetch all necessary attributes to avoid lazy loading (even though relations are defined as EAGER in the domain class, specification queries do not respect this)
        long start2 = System.nanoTime();
        if (postIds.isEmpty()) {
            return new PageImpl<>(List.of(), postIds.getPageable(), postIds.getTotalElements());
        }
        // Fetch sibling collections separately so each post reaction is not repeated for every answer and answer reaction.
        List<Post> posts = findWithAnswersByIdIn(postIds.getContent());
        var reactions = findPostReactions(postIds.getContent()).stream()
                .collect(Collectors.groupingBy(PostReactionDTO::postingId, Collectors.mapping(PostReactionDTO::toResponse, Collectors.toUnmodifiableSet())));
        // Make sure to sort the posts in the same order as the postIds
        Map<Long, Post> postMap = posts.stream().collect(Collectors.toMap(Post::getId, post -> post));
        var rows = postIds.stream().map(id -> new MessageRow(postMap.get(id), reactions.getOrDefault(id, Set.of()))).toList();
        log.debug("findWithAnswersByIdIn took {}", TimeLogUtil.formatDurationFrom(start2));
        // Recreate the page with the fetched posts
        return new PageImpl<>(rows, postIds.getPageable(), postIds.getTotalElements());
    }

    // FETCH graphs override Post's eager mappings. A fetch join alone would still load the other collection.
    @EntityGraph(attributePaths = { "author", "conversation", "answers.author", "answers.reactions.user" })
    List<Post> findWithAnswersByIdIn(List<Long> postIds);

    record MessageRow(Post post, Set<ReactionResponseDTO> reactions) {
    }

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.communication.dto.PostReactionDTO(
                r.post.id, r.id,
                NEW de.tum.cit.aet.artemis.communication.dto.PostingAuthorRowDTO(u.id, u.firstName, u.lastName, u.login, u.imageUrl),
                r.emojiId, r.creationDate)
            FROM Reaction r
                LEFT JOIN r.user u
            WHERE r.post.id IN :postIds
            ORDER BY r.id
            """)
    List<PostReactionDTO> findPostReactions(Collection<Long> postIds);

    // The broadcast needs both sets of reactions. Loading the parent separately avoids a cross product with its replies.
    @EntityGraph(attributePaths = { "author", "conversation.course", "conversation.creator", "reactions.user" })
    Optional<Post> findReplyParentByIdAndConversationIsNotNull(Long id);

    default Post findReplyParentElseThrow(Long id) {
        return getValueElseThrow(findReplyParentByIdAndConversationIsNotNull(id), id);
    }

    default Post findMessagePostByIdElseThrow(Long postId) throws EntityNotFoundException {
        return getValueElseThrow(findById(postId).filter(post -> post.getConversation() != null), postId);
    }

    Integer countByConversationId(Long conversationId);

    @Query("""
            SELECT DISTINCT answer.author.id
            FROM AnswerPost answer
                JOIN ConversationParticipant cp ON cp.conversation = answer.post.conversation AND cp.user = answer.author
            WHERE answer.post.id = :postId
            """)
    Set<Long> findUserIdsWhoRepliedInMessage(@Param("postId") Long postId);
}

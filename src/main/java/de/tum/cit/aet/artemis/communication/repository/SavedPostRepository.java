package de.tum.cit.aet.artemis.communication.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.dto.SavedPostDTO;
import de.tum.cit.aet.artemis.communication.dto.SavedPostExportDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SavedPostRepository extends ArtemisJpaRepository<SavedPost, Long> {

    /***
     * Get the amount of saved posts of a user. E.g. for checking if maximum allowed bookmarks are reached.
     * Cached by user id.
     *
     * @param userId to query for
     *
     * @return The amount of bookmarks of the user.
     */
    Long countByUserId(Long userId);

    /***
     * Get all saved post by user id, connected post/answer post id and posting type. Not cached.
     *
     * @param userId   of the bookmark
     * @param postId   of the bookmark
     * @param postType of the bookmark
     *
     * @return The saved posts if they exist.
     */
    List<SavedPost> findSavedPostsByUserIdAndPostIdAndPostType(Long userId, Long postId, PostingType postType);

    /**
     * Deletes the bookmarks of a user for a posting.
     *
     * @param userId   the user who saved the posting
     * @param postId   the ID of the post or answer post
     * @param postType whether the ID belongs to a post or an answer post
     * @return the number of deleted bookmarks
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM SavedPost savedPost
            WHERE savedPost.user.id = :userId
                AND savedPost.postId = :postId
                AND savedPost.postType = :postType
            """)
    int deleteByUserIdAndPostIdAndPostType(@Param("userId") long userId, @Param("postId") long postId, @Param("postType") PostingType postType);

    /**
     * Deletes the bookmarks of all users for a posting.
     *
     * @param postId   the ID of the post or answer post
     * @param postType whether the ID belongs to a post or an answer post
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM SavedPost savedPost
            WHERE savedPost.postId = :postId
                AND savedPost.postType = :postType
            """)
    void deleteAllByPostIdAndPostType(@Param("postId") long postId, @Param("postType") PostingType postType);

    /**
     * Deletes all bookmarks of a user.
     *
     * @param userId the user who saved the postings
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM SavedPost savedPost
            WHERE savedPost.user.id = :userId
            """)
    void deleteAllByUserId(@Param("userId") long userId);

    record SavedKey(Long postId, PostingType type) {
    }

    @Query("""
            SELECT s.postId, s.postType
            FROM SavedPost s
            WHERE s.user.id = :userId
                AND ((s.postType = de.tum.cit.aet.artemis.communication.domain.PostingType.POST AND s.postId IN :postIds)
                    OR (s.postType = de.tum.cit.aet.artemis.communication.domain.PostingType.ANSWER AND s.postId IN :answerIds))
            """)
    Set<SavedKey> findSavedOnPage(long userId, Set<Long> postIds, Set<Long> answerIds);

    /***
     * Query all saved posts of a user by status. E.g. for displaying the saved posts. Cached by user id and status.
     *
     * @param userId of the bookmarks
     * @param status of the bookmarks
     *
     * @return List of saved posts of the given user, filtered by the given status.
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.communication.dto.SavedPostDTO(sp.postId, sp.postType, sp.status)
            FROM SavedPost sp
            WHERE sp.user.id = :userId
                AND sp.status = :status
            ORDER BY sp.completedAt DESC, sp.id DESC
            """)
    List<SavedPostDTO> findSavedPostsByUserIdAndStatusOrderByCompletedAtDescIdDesc(@Param("userId") long userId, @Param("status") SavedPostStatus status);

    /**
     * Reads the user's bookmarks without fetching the owner.
     *
     * @param userId user requesting the export
     * @return the bookmarked post identifiers, types, statuses and completion dates
     */
    List<SavedPostExportDTO> findAllForExportByUserId(long userId);

    /**
     * Deletes the bookmarks that were completed or archived before the given date.
     *
     * @param cutoffDate the date before which a bookmark must have been completed
     * @return the number of deleted bookmarks
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM SavedPost savedPost
            WHERE savedPost.completedAt < :cutoffDate
            """)
    int deleteAllByCompletedAtBefore(@Param("cutoffDate") ZonedDateTime cutoffDate);

    /***
     * Saving should clear the cached queries for a given user
     * The value "saved_post_type_POST" represents a post, given by the enum {{@link PostingType}}
     * The value "saved_post_type_ANSWER" represents an answer post, given by the enum {{@link PostingType}}
     * The value "saved_post_status_IN_PROGRESS" represents in progress, given by the enum {{@link SavedPostStatus}}
     * The value "saved_post_status_COMPLETED" represents in completed, given by the enum {{@link SavedPostStatus}}
     * The value "saved_post_status_ARCHIVED" represents in archived, given by the enum {{@link SavedPostStatus}}
     *
     * @param savedPost to create / update
     *
     * @return Newly stored saved post
     */
    @Override
    <S extends SavedPost> S save(S savedPost);

    /**
     * Deletes the bookmarks of posts that do not exist anymore. No foreign key connects a bookmark with its post.
     *
     * @return the number of deleted bookmarks
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM SavedPost savedPost
            WHERE savedPost.postType = de.tum.cit.aet.artemis.communication.domain.PostingType.POST
                AND NOT EXISTS (SELECT post.id FROM Post post WHERE post.id = savedPost.postId)
            """)
    int deleteAllWithoutPost();

    /**
     * Deletes the bookmarks of answer posts that do not exist anymore. No foreign key connects a bookmark with its answer post.
     *
     * @return the number of deleted bookmarks
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM SavedPost savedPost
            WHERE savedPost.postType = de.tum.cit.aet.artemis.communication.domain.PostingType.ANSWER
                AND NOT EXISTS (SELECT answerPost.id FROM AnswerPost answerPost WHERE answerPost.id = savedPost.postId)
            """)
    int deleteAllWithoutAnswerPost();
}

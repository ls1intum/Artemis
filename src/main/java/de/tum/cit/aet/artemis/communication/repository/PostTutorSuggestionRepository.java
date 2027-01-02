package de.tum.cit.aet.artemis.communication.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;

import org.apache.commons.collections4.ListUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Shared by the repositories that remove posts, including posts removed with a plagiarism case. */
@Profile(PROFILE_CORE)
@Lazy
@Repository
@NoRepositoryBean
public interface PostTutorSuggestionRepository {

    @Query("""
            SELECT s.id
            FROM IrisTutorSuggestionSession s
            WHERE s.postId = :postId
            ORDER BY s.id
            """)
    List<Long> findTutorSessionIdsByPostId(@Param("postId") long postId);

    @Query("""
            SELECT s.id
            FROM IrisTutorSuggestionSession s
                JOIN Post p ON p.id = s.postId
            WHERE p.plagiarismCase.id IN :caseIds
            ORDER BY s.id
            """)
    List<Long> findTutorSessionIdsByCaseIds(@Param("caseIds") Collection<Long> caseIds);

    /**
     * Delete messages inside the post deletion transaction. MySQL can leave rows behind when a delete cascades
     * through several sessions or messages. Read the session IDs separately because a subquery in the DELETE
     * takes shared locks on the sessions and can deadlock with another deletion of the same post.
     *
     * @param sessionIds the affected tutor sessions, in ID order
     * @return the number of messages removed
     */
    default int deleteTutorSuggestionMessages(List<Long> sessionIds) {
        int deleted = 0;
        for (var batch : ListUtils.partition(sessionIds, 1000)) {
            deleted += deleteMessagesBySessionIds(batch);
        }
        return deleted;
    }

    @Modifying
    @Query("""
            DELETE FROM IrisMessage m
            WHERE m.session.id IN :sessionIds
            """)
    int deleteMessagesBySessionIds(@Param("sessionIds") List<Long> sessionIds);
}

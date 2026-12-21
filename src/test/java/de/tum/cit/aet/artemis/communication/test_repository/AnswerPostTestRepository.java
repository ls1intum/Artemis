package de.tum.cit.aet.artemis.communication.test_repository;

import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;

@Lazy
@Repository
@Primary
public interface AnswerPostTestRepository extends AnswerPostRepository {

    /** Loads the bot's replies for verification and cleanup in tutor tests. */
    Set<AnswerPost> findAnswerPostsByAuthorId(long authorId);
}

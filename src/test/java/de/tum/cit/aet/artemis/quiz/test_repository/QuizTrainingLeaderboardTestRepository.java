package de.tum.cit.aet.artemis.quiz.test_repository;

import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.quiz.domain.QuizTrainingLeaderboard;
import de.tum.cit.aet.artemis.quiz.repository.QuizTrainingLeaderboardRepository;

@Lazy
@Repository
@Primary
public interface QuizTrainingLeaderboardTestRepository extends QuizTrainingLeaderboardRepository {

    Optional<QuizTrainingLeaderboard> findByUserIdAndCourseId(long userId, long courseId);
}

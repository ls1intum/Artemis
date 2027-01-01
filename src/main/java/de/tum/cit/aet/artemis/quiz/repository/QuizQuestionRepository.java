package de.tum.cit.aet.artemis.quiz.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.dto.QuizPictureDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionRowDTO;

/**
 * Spring Data JPA repository for the QuizQuestion entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface QuizQuestionRepository extends ArtemisJpaRepository<QuizQuestion, Long> {

    String QUESTIONS_WITH_SOLUTIONS = """
            SELECT new de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionRowDTO(
                new de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionBaseDTO(q.id, q.title, q.text, q.hint, q.points, q.scoringType, q.randomizeOrder, COALESCE(q.invalid, FALSE),
                    CASE TYPE(q)
                        WHEN MultipleChoiceQuestion THEN 'multiple-choice'
                        WHEN DragAndDropQuestion THEN 'drag-and-drop'
                        ELSE 'short-answer'
                    END),
                q.explanation, q.content, TREAT(q AS MultipleChoiceQuestion).singleChoice, TREAT(q AS DragAndDropQuestion).backgroundFilePath,
                TREAT(q AS ShortAnswerQuestion).similarityValue, TREAT(q AS ShortAnswerQuestion).matchLetterCase)
            FROM QuizQuestion q
            """;

    String PRACTICE_QUESTIONS = QUESTIONS_WITH_SOLUTIONS + """
            WHERE q.exercise.course.id = :courseId AND q.exercise.dueDate IS NOT NULL AND q.exercise.dueDate < :now
            """;

    @Query("""
            SELECT question
            FROM QuizQuestion question
            WHERE question.exercise.id IN :exerciseIds
            ORDER BY question.exercise.id, question.sortOrder, question.id
            """)
    List<QuizQuestion> findAllByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query(QUESTIONS_WITH_SOLUTIONS + """
            WHERE q.exercise.id = :exerciseId AND q.exercise.exerciseGroup.exam.id = :examId
            ORDER BY q.sortOrder, q.id
            """)
    List<QuizQuestionWithSolutionRowDTO> findSolutionsByExamIdAndExerciseId(long examId, long exerciseId);

    @Query("""
            SELECT COUNT(quiz) > 0
            FROM QuizExercise quiz
            WHERE quiz.id = :exerciseId AND quiz.exerciseGroup.exam.id = :examId
            """)
    boolean existsQuizInExam(long examId, long exerciseId);

    @Query(PRACTICE_QUESTIONS)
    Slice<QuizQuestionWithSolutionRowDTO> findAllQuizQuestionsByCourseIdWithDueDateBefore(@Param("courseId") long courseId, @Param("now") ZonedDateTime now, Pageable pageable);

    @Query(PRACTICE_QUESTIONS + """
                AND q.id NOT IN (:ids)
            """)
    Slice<QuizQuestionWithSolutionRowDTO> findAllQuizQuestionsByCourseIdWithDueDateBeforeNotIn(@Param("ids") Set<Long> ids, @Param("courseId") long courseId,
            @Param("now") ZonedDateTime now, Pageable pageable);

    @Query("""
            SELECT COUNT(q) > 0
            FROM QuizQuestion q
            WHERE q.exercise.course.id = :courseId AND q.exercise.dueDate IS NOT NULL AND q.exercise.dueDate < :now
            """)
    boolean areQuizExercisesWithDueDateBefore(@Param("courseId") long courseId, @Param("now") ZonedDateTime now);

    @Query("""
            SELECT COUNT(q)
            FROM QuizQuestion q
            WHERE q.exercise.course.id = :courseId AND q.exercise.dueDate IS NOT NULL AND q.exercise.dueDate < :now
            """)
    long countAllQuizQuestionsByCourseIdBefore(@Param("courseId") long courseId, @Param("now") ZonedDateTime now);

    @Query("""
            SELECT q
            FROM QuizQuestion q
            WHERE q.id = :questionId AND q.exercise.course.id = :courseId AND q.exercise.dueDate IS NOT NULL AND q.exercise.dueDate < :now
            """)
    Optional<QuizQuestion> findByIdAndCourseIdWithDueDateBefore(@Param("questionId") long questionId, @Param("courseId") long courseId, @Param("now") ZonedDateTime now);

    /**
     * Find a quiz question by id, scoped to a specific course and to quiz exercises whose due date has passed,
     * i.e. the same set of questions that is offered for training.
     *
     * @param questionId the id of the quiz question
     * @param courseId   the id of the course the question's exercise must belong to
     * @param now        the reference point in time for the due date comparison
     * @return the quiz question
     * @throws de.tum.cit.aet.artemis.core.exception.EntityNotFoundException if no matching question exists in the course
     */
    default QuizQuestion findByIdAndCourseIdWithDueDateBeforeElseThrow(long questionId, long courseId, ZonedDateTime now) {
        return getValueElseThrow(findByIdAndCourseIdWithDueDateBefore(questionId, courseId, now), questionId);
    }

    @Query("""
            SELECT e.id, e.course.id, e.exerciseGroup.id, e.releaseDate, q.backgroundFilePath, q.content
            FROM DragAndDropQuestion q
                JOIN q.exercise e
            WHERE q.id = :questionId
            """)
    Optional<QuizPictureDTO> findPictureByQuestionId(long questionId);

    // The caller already has the quiz and its course or exam.
    @EntityGraph(attributePaths = { "id" })
    List<QuizQuestion> findStudentQuestionsByExercise_IdInOrderBySortOrderAscIdAsc(Set<Long> exerciseIds);

}

package de.tum.cit.aet.artemis.quiz.domain;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * A QuizBatch.
 */
@Entity
@Table(name = "quiz_batch")
public class QuizBatch extends DomainObject {

    @Nullable
    @Column(name = "start_date")
    private ZonedDateTime startTime;

    @Nullable
    @Column(name = "password")
    private String password;

    @Column(name = "creator_id")
    private Long creator;

    @ManyToOne
    @JoinColumn(name = "quiz_id", nullable = false)
    @Parent
    private QuizExercise quizExercise;

    @Nullable
    public ZonedDateTime getStartTime() {
        return startTime;
    }

    public void setStartTime(@Nullable ZonedDateTime startTime) {
        this.startTime = startTime;
    }

    @Nullable
    public String getPassword() {
        return password;
    }

    public void setPassword(@Nullable String password) {
        this.password = password;
    }

    public Long getCreator() {
        return creator;
    }

    public void setCreator(Long creator) {
        this.creator = creator;
    }

    public QuizExercise getQuizExercise() {
        return quizExercise;
    }

    public void setQuizExercise(QuizExercise quizExercise) {
        this.quizExercise = quizExercise;
    }

    /**
     * Get the remaining time in seconds
     *
     * @return null, if the batch has not started, the remaining time in seconds otherwise
     */
    public Long getRemainingTime() {
        return isStarted() ? getQuizExercise() == null ? 0 : remainingSeconds(getStartTime(), getQuizExercise().getDuration()) : null;
    }

    /**
     * Check if the batch has started
     *
     * @return true if batch has started, false otherwise
     */
    public Boolean isStarted() {
        return isStarted(getStartTime());
    }

    /**
     * @param startTime the start time of a batch
     * @return true if the batch has started
     */
    public static boolean isStarted(@Nullable ZonedDateTime startTime) {
        return startTime != null && ZonedDateTime.now().isAfter(startTime);
    }

    /**
     * @param startTime       the start time of a batch
     * @param durationSeconds the duration of its quiz
     * @return true if the batch has started and submissions are still accepted
     */
    public static boolean isSubmissionAllowed(@Nullable ZonedDateTime startTime, Integer durationSeconds) {
        return isStarted(startTime) && isWithinGracePeriod(remainingSeconds(startTime, durationSeconds));
    }

    /**
     * @param startTime       the start time of a batch
     * @param durationSeconds the duration of its quiz
     * @return true if the batch has started and submissions are no longer accepted
     */
    public static boolean isEnded(@Nullable ZonedDateTime startTime, Integer durationSeconds) {
        return isStarted(startTime) && !isWithinGracePeriod(remainingSeconds(startTime, durationSeconds));
    }

    private static long remainingSeconds(ZonedDateTime startTime, Integer durationSeconds) {
        return ChronoUnit.SECONDS.between(ZonedDateTime.now(), ChronoUnit.SECONDS.addTo(startTime, durationSeconds));
    }

    private static boolean isWithinGracePeriod(long remainingSeconds) {
        return remainingSeconds + Constants.QUIZ_GRACE_PERIOD_IN_SECONDS > 0;
    }

    /**
     * Check if submissions for this batch are allowed at the moment
     *
     * @return true if submissions are allowed, false otherwise
     */
    public Boolean isSubmissionAllowed() {
        return isStarted() && isWithinGracePeriod(getRemainingTime());
    }

    /**
     * Check if the batch has ended
     *
     * @return true if batch has ended, false otherwise
     */
    public Boolean isEnded() {
        return isStarted() && !isWithinGracePeriod(getRemainingTime());
    }

    @Override
    public String toString() {
        return "QuizBatch{" + "id=" + getId() + ", startTime=" + getStartTime() + "}";
    }

}

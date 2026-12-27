package de.tum.cit.aet.artemis.quiz.domain;

import static de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Transient;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonGetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;

/**
 * A QuizExercise contains multiple quiz quizQuestions, which can be either multiple choice, drag and drop or short answer. Artemis supports live quizzes with a start and end time
 * which are
 * rated. Within this time, students can participate in the quiz and select their answers to the given quizQuestions. After the end time, the quiz is automatically evaluated
 * and made available to the students to practice.
 */
@Entity
@DiscriminatorValue(value = "Q")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class QuizExercise extends Exercise implements QuizConfiguration {

    @Column(name = "randomize_question_order")
    private Boolean randomizeQuestionOrder;

    // not used at the moment
    @Column(name = "allowed_number_of_attempts")
    private Integer allowedNumberOfAttempts;

    @Transient
    private transient Integer remainingNumberOfAttempts;

    @Enumerated(EnumType.STRING)
    @Column(name = "quiz_mode", columnDefinition = "varchar(63) default 'SYNCHRONIZED'", nullable = false)
    private QuizMode quizMode = QuizMode.SYNCHRONIZED; // default value

    /**
     * The duration of the quiz exercise in seconds
     */
    @Column(name = "duration")
    private Integer duration;

    @OneToMany(mappedBy = "exercise", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC, id ASC")
    private Set<QuizQuestion> quizQuestions = new LinkedHashSet<>();

    @OneToMany(mappedBy = "quizExercise", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<QuizBatch> quizBatches = new HashSet<>();

    // used to distinguish the type when used in collections (e.g. SearchResultPageDTO --> resultsOnPage)
    @Override
    public String getType() {
        return "quiz";
    }

    public Boolean isRandomizeQuestionOrder() {
        return randomizeQuestionOrder;
    }

    public void setRandomizeQuestionOrder(Boolean randomizeQuestionOrder) {
        this.randomizeQuestionOrder = randomizeQuestionOrder;
    }

    public Integer getAllowedNumberOfAttempts() {
        return allowedNumberOfAttempts;
    }

    public void setAllowedNumberOfAttempts(Integer allowedNumberOfAttempts) {
        this.allowedNumberOfAttempts = allowedNumberOfAttempts;
    }

    @JsonProperty
    public Integer getRemainingNumberOfAttempts() {
        return remainingNumberOfAttempts;
    }

    public void setRemainingNumberOfAttempts(Integer remainingNumberOfAttempts) {
        this.remainingNumberOfAttempts = remainingNumberOfAttempts;
    }

    public Integer getDuration() {
        return duration;
    }

    public void setDuration(Integer duration) {
        this.duration = duration;
    }

    public QuizExercise duration(Integer duration) {
        this.duration = duration;
        return this;
    }

    public Set<QuizBatch> getQuizBatches() {
        return quizBatches;
    }

    public void setQuizBatches(Set<QuizBatch> quizBatches) {
        this.quizBatches = quizBatches;
    }

    public QuizMode getQuizMode() {
        return quizMode;
    }

    public void setQuizMode(QuizMode quizMode) {
        this.quizMode = quizMode;
    }

    /**
     * Check if the quiz has started, that means quiz batches could potentially start
     *
     * @return true if quiz has started, false otherwise
     */
    public boolean isQuizStarted() {
        return isVisibleToStudents();
    }

    /**
     * Check if the quiz has ended
     *
     * @return true if quiz has ended, false otherwise
     */
    public boolean isQuizEnded() {
        return getDueDate() != null && ZonedDateTime.now().isAfter(getDueDate());
    }

    /**
     * Check if the quiz should be filtered for students (because it hasn't ended yet)
     *
     * @return true if quiz should be filtered, false otherwise
     */
    @JsonIgnore
    public boolean shouldFilterForStudents() {
        return !isQuizEnded();
    }

    /**
     * Check if the quiz is valid. This means, the quiz needs a title, a valid duration, at least one question, and all quizQuestions must be valid
     *
     * @return true if the quiz is valid, otherwise false
     */
    @JsonIgnore
    public boolean isValid() {
        // check title
        if (getTitle() == null || getTitle().isEmpty()) {
            return false;
        }

        // check duration (only for course exercises)
        if (isCourseExercise()) {
            if (getDuration() == null || getDuration() < 0) {
                return false;
            }
        }

        // check quizQuestions
        if (!Hibernate.isInitialized(quizQuestions) || quizQuestions.isEmpty()) {
            return false;
        }
        for (QuizQuestion quizQuestion : quizQuestions) {
            if (!quizQuestion.isValid()) {
                return false;
            }
        }

        // passed all checks
        return true;
    }

    /** @return the ordered quiz questions for a query that fetched them */
    @Override
    public List<QuizQuestion> getQuizQuestions() {
        return List.copyOf(quizQuestions);
    }

    /** @return the quiz questions for serialization, or null if the query omitted them */
    @JsonGetter("quizQuestions")
    public @Nullable List<QuizQuestion> quizQuestionsIfLoaded() {
        return Hibernate.isInitialized(quizQuestions) ? getQuizQuestions() : null;
    }

    /**
     * Replace the questions in editor order. An imported quiz needs a fresh collection because the
     * detached source collection still tracks the original questions for orphan removal.
     *
     * @param questions the ordered questions, or null to clear them
     */
    public void setQuizQuestions(@Nullable List<QuizQuestion> questions) {
        // Filtering a detached quiz must not initialize its lazy collection.
        if (getId() == null || !Hibernate.isInitialized(quizQuestions)) {
            quizQuestions = new LinkedHashSet<>();
        }
        else {
            quizQuestions.clear();
        }
        if (questions != null) {
            questions.forEach(this::addQuestion);
        }
    }

    /**
     * Append a question and set its owning exercise and position.
     *
     * @param question a question that is not already part of this quiz
     */
    public void addQuestion(QuizQuestion question) {
        if (!quizQuestions.add(question)) {
            throw new BadRequestAlertException("A quiz cannot contain the same question twice", "quizExercise", "duplicateQuestion");
        }
        question.setExercise(this);
        question.setSortOrder(quizQuestions.size() - 1);
    }

    /**
     * filter this quiz exercise for students depending on the current state of the batch that the student participates in
     *
     * @param batch The batch that the student that should be filtered for is currrently in
     */
    public void applyAppropriateFilterForStudents(@Nullable QuizBatch batch) {
        if (isQuizEnded()) {
            return; // no filtering required after the end of the quiz
        }
        if (batch == null || !batch.isSubmissionAllowed()) {
            filterSensitiveInformation();
        }
        else if (shouldFilterForStudents()) {
            filterForStudentsDuringQuiz();
        }
    }

    /**
     * set all sensitive information to null, so no info with respect to the solution gets leaked to students through json
     */
    @Override
    public void filterSensitiveInformation() {
        setQuizQuestions(List.of());
        super.filterSensitiveInformation();
    }

    /**
     * filter out information about correct answers, so no info with respect to the solution gets leaked to students through json
     */
    public void filterForStudentsDuringQuiz() {
        // filter out explanations and any information about correct answers from all quizQuestions
        // so students cannot find them in the JSON while answering the quiz
        for (QuizQuestion quizQuestion : this.getQuizQuestions()) {
            quizQuestion.filterForStudentsDuringQuiz();
        }
    }

    /**
     * Get the score for this submission as a number from 0 to 100 (100 being the best possible result)
     *
     * @param quizSubmission the submission that should be evaluated
     * @return the resulting score
     */
    public Double getScoreForSubmission(QuizSubmission quizSubmission) {
        return getScoreForPoints(quizSubmission.getScoreInPoints(getQuizQuestions()));
    }

    /**
     * Convert already evaluated points using the same percentage calculation as a fresh evaluation.
     *
     * @param score points earned across all questions
     * @return the percentage before course-specific rounding
     */
    public double getScoreForPoints(double score) {
        double maxPoints = getOverallQuizPoints();
        // map the resulting score to the 0 to 100 scale
        return 100.0 * score / maxPoints;
    }

    /**
     * Get question by ID
     *
     * @param questionId the ID of the question, which should be found
     * @return the question with the given ID, or null if the question is not contained in the quizExercise
     */
    public QuizQuestion findQuestionById(Long questionId) {

        if (questionId != null) {
            // iterate through all quizQuestions of this quiz
            for (QuizQuestion quizQuestion : quizQuestions) {
                // return quizQuestion if the IDs are equal
                if (quizQuestion.getId().equals(questionId)) {
                    return quizQuestion;
                }
            }
        }
        return null;
    }

    @Override
    public void filterResultsForStudents(Participation participation) {
        if (shouldFilterForStudents()) {
            // results are never relevant before quiz has ended => clear all results
            participation.getSubmissions().forEach(submission -> {
                Set<Result> results = submission.getResults();
                if (results != null) {
                    results.clear();
                }
            });
        }
    }

    @Override
    public ExerciseType getExerciseType() {
        return QUIZ;
    }

    /**
     * Get the maximum total score for this quiz
     *
     * @return the sum of all the quizQuestions' maximum scores
     */
    @JsonIgnore
    public Double getOverallQuizPoints() {
        double maxPoints = 0.0;
        // iterate through all quizQuestions of this quiz and add up the score
        if (Hibernate.isInitialized(quizQuestions)) {
            for (QuizQuestion quizQuestion : quizQuestions) {
                maxPoints += quizQuestion.getPoints();
            }
        }
        return maxPoints;
    }

    @Override
    public Double getMaxPoints() {
        // this is a temporary solution for legacy exercises where maxScore was not set
        Double score = super.getMaxPoints();
        if (score != null) {
            return score;
        }
        else if (Hibernate.isInitialized(quizQuestions)) {
            return getOverallQuizPoints();
        }
        return null;
    }

    @JsonIgnore
    @Override
    public void validateDates() {
        super.validateDates();
        quizBatches.forEach(quizBatch -> {
            if (quizBatch.getStartTime() != null && getReleaseDate() != null && quizBatch.getStartTime().isBefore(getReleaseDate())) {
                throw new BadRequestAlertException("Start time must not be before release date!", getTitle(), "noValidDates");
            }
        });
    }

    @Override
    public void setQuestionParent(QuizQuestion quizQuestion) {
        quizQuestion.setExercise(this);
    }

    /**
     * Recreate missing pointers from children to parents that were removed by @JSONIgnore
     */
    @Override
    public void reconnectJSONIgnoreAttributes() {
        QuizConfiguration.super.reconnectJSONIgnoreAttributes();

        // reconnect quizBatches
        if (getQuizBatches() != null) {
            for (QuizBatch quizBatch : getQuizBatches()) {
                quizBatch.setQuizExercise(this);
            }
        }
    }

    @Override
    public String toString() {
        return "QuizExercise{" + "id=" + getId() + ", title='" + getTitle() + "'" + ", randomizeQuestionOrder='" + isRandomizeQuestionOrder() + "'" + ", allowedNumberOfAttempts='"
                + getAllowedNumberOfAttempts() + "'" + ", releaseDate='" + getReleaseDate() + "'" + ", duration='" + getDuration() + "'" + ", dueDate='" + getDueDate() + "'" + "}";
    }
}

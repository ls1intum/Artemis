package de.tum.cit.aet.artemis.quiz.domain;

import java.util.List;

public interface QuizConfiguration {

    /**
     * Find the list of QuizQuestion of the implementor entity.
     *
     * @return the list of QuizQuestion belongs to the implementor entity
     */
    List<QuizQuestion> getQuizQuestions();

    /**
     * Set the parent of the given QuizQuestion.
     *
     * @param quizQuestion the QuizQuestion of which the parent to be set
     */
    void setQuestionParent(QuizQuestion quizQuestion);

    /**
     * Sets the parent of every question, which a request does not name.
     */
    default void setParentOfChildren() {
        if (getQuizQuestions() == null) {
            return;
        }
        for (QuizQuestion quizQuestion : getQuizQuestions()) {
            if (quizQuestion == null) {
                continue;
            }
            setQuestionParent(quizQuestion);
        }
    }
}

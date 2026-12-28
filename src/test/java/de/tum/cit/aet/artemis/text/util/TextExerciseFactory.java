package de.tum.cit.aet.artemis.text.util;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.util.ExerciseFactory;
import de.tum.cit.aet.artemis.text.domain.TextBlock;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Factory for creating TextExercises and related objects.
 */
public class TextExerciseFactory {

    /**
     * Generates a TextExercise for a Course.
     *
     * @param releaseDate       The release date of the TextExercise
     * @param dueDate           The due date of the TextExercise
     * @param assessmentDueDate The assessment due date of the TextExercise
     * @param course            The Course to which the TextExercise belongs
     * @return The generated TextExercise
     */
    public static TextExercise generateTextExercise(ZonedDateTime releaseDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Course course) {
        var textExercise = (TextExercise) ExerciseFactory.populateExercise(new TextExercise(), releaseDate, dueDate, assessmentDueDate, course);
        textExercise.setExampleSolution("This is my example solution");
        return textExercise;
    }

    /**
     * Generates a TextExercise for a Course.
     *
     * @param startDate         The release date of the TextExercise
     * @param releaseDate       The release date of the TextExercise
     * @param dueDate           The due date of the TextExercise
     * @param assessmentDueDate The assessment due date of the TextExercise
     * @param course            The Course to which the TextExercise belongs
     * @return The generated TextExercise
     */
    public static TextExercise generateTextExercise(ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Course course) {
        var textExercise = (TextExercise) ExerciseFactory.populateExercise(new TextExercise(), releaseDate, dueDate, assessmentDueDate, course);
        textExercise.setStartDate(startDate);
        textExercise.setExampleSolution("This is my example solution");
        return textExercise;
    }

    /**
     * Generates a TextExercise for an Exam.
     *
     * @param exerciseGroup The ExerciseGroup to which the TextExercise belongs
     * @return The generated TextExercise
     */
    public static TextExercise generateTextExerciseForExam(ExerciseGroup exerciseGroup) {
        var textExercise = (TextExercise) ExerciseFactory.populateExerciseForExam(new TextExercise(), exerciseGroup);
        textExercise.setExampleSolution("This is my example solution");
        return textExercise;
    }

    /**
     * Generates a TextExercise for an Exam.
     *
     * @param exerciseGroup The ExerciseGroup to which the TextExercise belongs
     * @param title         The title of the TextExercise
     * @return The generated TextExercise
     */
    public static TextExercise generateTextExerciseForExam(ExerciseGroup exerciseGroup, String title) {
        var textExercise = (TextExercise) ExerciseFactory.populateExerciseForExam(new TextExercise(), exerciseGroup, title);
        textExercise.setExampleSolution("This is my example solution");
        return textExercise;
    }

    /**
     * Generates a TextBlock with the given parameters.
     *
     * @param startIndex The start index of the TextBlock
     * @param endIndex   The end index of the TextBlock
     * @param text       The text of the TextBlock
     * @return The generated TextBlock
     */
    public static TextBlock generateTextBlock(int startIndex, int endIndex, String text) {
        final TextBlock textBlock = new TextBlock();
        textBlock.setStartIndex(startIndex);
        textBlock.setEndIndex(endIndex);
        textBlock.setText(text);
        textBlock.computeId();
        return textBlock;
    }

    /**
     * Generates a TextBlock with the given indices and empty text.
     *
     * @param startIndex The start index of the TextBlock
     * @param endIndex   The end index of the TextBlock
     * @return The generated TextBlock
     */
    public static TextBlock generateTextBlock(int startIndex, int endIndex) {
        return generateTextBlock(startIndex, endIndex, "");
    }

    /**
     * Generates a TextSubmission with the passed text.
     *
     * @param textExercise The TextExercise to which the TextSubmission belongs
     * @param text         The text of the TextSubmission
     * @return The generated TextSubmission
     */
    public static TextSubmission generateTextExerciseSubmission(TextExercise textExercise, String text) {
        TextSubmission submission = new TextSubmission();
        StudentParticipation studentParticipation = new StudentParticipation();
        submission.setParticipation(studentParticipation);

        submission.setText(text);

        textExercise.getStudentParticipations().add(studentParticipation);
        return submission;
    }

    /**
     * Generates a Set with a given number of TextBlocks.
     *
     * @param count The number of TextBlocks to create
     * @return The generated Set of TextBlocks
     */
    public static Set<TextBlock> generateTextBlocks(int count) {
        Set<TextBlock> textBlocks = new HashSet<>();
        TextBlock textBlock;
        for (int i = 0; i < count; i++) {
            textBlock = new TextBlock();
            textBlock.setText("TextBlock" + i);
            textBlocks.add(textBlock);
        }
        return textBlocks;
    }
}

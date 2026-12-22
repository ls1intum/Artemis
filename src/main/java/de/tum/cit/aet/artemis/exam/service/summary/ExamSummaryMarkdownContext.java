package de.tum.cit.aet.artemis.exam.service.summary;

import java.util.Map;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;

/**
 * What a markdown text of the document needs besides its source.
 *
 * @param pictures    supplies the pictures the text refers to
 * @param testResults the visible test results by test id, which give the tasks and diagrams of a problem statement their status; null if there is no visible result
 * @param spots       what the student wrote into the spots of a short answer question by spot number, null for any other text
 */
record ExamSummaryMarkdownContext(ExamSummaryPictures pictures, @Nullable Map<Long, TestFeedbackInputDTO> testResults, @Nullable Map<Integer, String> spots) {

    ExamSummaryMarkdownContext(ExamSummaryPictures pictures) {
        this(pictures, null, null);
    }
}

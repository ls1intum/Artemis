package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.dto.ExamScheduleDTO;

/**
 * The exercise group of an exam exercise with its exam.
 *
 * @param id                             the id of the group, null in the rows of course exercises
 * @param title                          the title of the group
 * @param isMandatory                    whether the group is part of every student exam
 * @param examId                         the id of the exam, null if it is left out
 * @param examTitle                      the title of the exam
 * @param schedule                       the schedule and mode of the exam
 * @param publishResultsDate             when the results are published
 * @param exampleSolutionPublicationDate when the example solutions are published
 * @param examSummaryPublicationDate     when the summary is published
 * @param numberOfCorrectionRounds       the number of correction rounds
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamGroupRowDTO(@Nullable Long id, @Nullable String title, @Nullable Boolean isMandatory, @Nullable Long examId, @Nullable String examTitle,
        @Nullable ExamScheduleDTO schedule, @Nullable ZonedDateTime publishResultsDate, @Nullable ZonedDateTime exampleSolutionPublicationDate,
        @Nullable ZonedDateTime examSummaryPublicationDate, @Nullable Integer numberOfCorrectionRounds) {

    /** Used by the queries. All columns are null for course exercises. */
    public ExamGroupRowDTO(@Nullable Long id, @Nullable String title, @Nullable Boolean isMandatory, @Nullable Long examId, @Nullable String examTitle, @Nullable ExamMode examMode,
            @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime endDate, @Nullable Integer gracePeriod, @Nullable Integer workingTime,
            @Nullable ZonedDateTime publishResultsDate, @Nullable ZonedDateTime exampleSolutionPublicationDate, @Nullable ZonedDateTime examSummaryPublicationDate,
            @Nullable Integer numberOfCorrectionRounds) {
        this(id, title, isMandatory, examId, examTitle, examId == null ? null : new ExamScheduleDTO(startDate, endDate, gracePeriod, examMode, workingTime), publishResultsDate,
                exampleSolutionPublicationDate, examSummaryPublicationDate, numberOfCorrectionRounds == null ? 1 : numberOfCorrectionRounds);
    }

    /**
     * @return whether the results are published, see {@link Exam#resultsPublished()}
     */
    public boolean resultsPublished() {
        return Exam.resultsPublished(publishResultsDate);
    }

    /**
     * @return whether the summary is published, see {@link Exam#isExamSummaryPublished()}
     */
    public boolean isExamSummaryPublished() {
        return Exam.isExamSummaryPublished(schedule.examMode(), examSummaryPublicationDate, publishResultsDate);
    }

    /**
     * @return the group for a view that does not name the exam
     */
    public ExamGroupRowDTO withoutExam() {
        return new ExamGroupRowDTO(id, title, isMandatory, null, null, null, null, null, null, null);
    }
}

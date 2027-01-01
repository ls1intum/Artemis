package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.annotation.JsonSerialize;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.core.util.KeepEmptyStringSerializer;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A submission as the submission list endpoints report it.
 * <p>
 * The exercise-type specific components are filled for the matching subclass only, which is why {@code submissionExerciseType}
 * stays on the wire: it is the Jackson discriminator of {@link Submission} and the client switches on it.
 * <p>
 * {@code NON_EMPTY} drops empty collections, so {@code results} and {@code participation.submissions} are absent
 * rather than empty; every client reader of both already treats absent and empty the same way. Boolean wrappers
 * keep their {@code false} (pinned by the complaint dashboard wire test), which is what
 * {@code Result.successful === false} relies on.
 *
 * @param id                     the submission id
 * @param submitted              whether the student submitted; absent in the team assessment queue when the database has no value
 * @param type                   how the submission was triggered
 * @param submissionDate         when the submission was made
 * @param submissionExerciseType the polymorphic discriminator of {@link Submission}
 * @param participation          the participation the submission belongs to, without its exercise
 * @param results                the results of the submission, or null when they were not loaded
 * @param buildFailed            whether the programming build failed, for programming submissions
 * @param commitHash             the commit the submission was built from, for programming submissions
 * @param text                   the submitted text, for text submissions
 * @param language               the language of the text, for text submissions
 * @param model                  the submitted model, for modeling submissions
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionResponseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable Boolean submitted, @Nullable SubmissionType type,
        @Nullable ZonedDateTime submissionDate, @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {
                "programming", "modeling", "quiz", "text", "file-upload" }) String submissionExerciseType,
        @Nullable SubmissionParticipationDTO participation, @Nullable List<SubmissionResultDTO> results, @Nullable Boolean buildFailed, @Nullable String commitHash,
        @Nullable String text, @Nullable Language language, @Nullable String model){

    /**
     * Maps a submission without the sibling submissions of its participation. The results carry their stored feedback, if it is loaded, but not the automatic feedback of a
     * programming exercise, see {@link #of(Submission, Map)}.
     *
     * @param submission the submission to map
     * @return the submission as the response reports it
     */
    public static SubmissionResponseDTO of(Submission submission) {
        return of(submission, resultsOf(submission));
    }

    /**
     * Maps a submission without the sibling submissions of its participation, with an explicit feedback list for each result.
     *
     * @param submission         the submission to map, with its results loaded
     * @param feedbackByResultId the feedback items by result id; a result without an entry gets no feedback list
     * @return the submission as the response reports it
     */
    public static SubmissionResponseDTO of(Submission submission, Map<Long, List<FeedbackItemDTO>> feedbackByResultId) {
        return of(submission,
                submission.getResults().stream().filter(Objects::nonNull).map(result -> SubmissionResultDTO.of(result, feedbackByResultId.get(result.getId()))).toList());
    }

    /**
     * Maps a selected submission together with all submissions of its participation.
     * <p>
     * The example-submission import table resolves the result it shows over all submissions of the participation, not
     * over the listed submission alone, so that endpoint needs the siblings.
     *
     * @param row                 the submission with its participation and results
     * @param siblings            all submissions of the participation, ordered by id: the client reads the date of the first one to decide whether the participation was in due
     *                                time
     * @param resultsBySubmission the results of the siblings by submission id
     * @return the submission as the response reports it
     */
    public static SubmissionResponseDTO ofWithParticipationSubmissions(SubmissionWithResultsRowDTO row, List<SubmissionDateRowDTO> siblings,
            Map<Long, List<SubmissionResultRowDTO>> resultsBySubmission) {
        String submissionExerciseType = row.submission().exerciseType().getValue();
        List<ParticipationSubmissionDTO> submissions = siblings.stream().map(sibling -> new ParticipationSubmissionDTO(sibling.id(), sibling.submissionDate(),
                submissionExerciseType, resultsBySubmission.get(sibling.id()).stream().map(SubmissionResultDTO::of).toList())).toList();
        return of(row, row.participation().participantName(), submissions);
    }

    /**
     * Maps a selected submission without its participant and without the sibling submissions of its participation.
     *
     * @param row the submission with its participation and results
     * @return the submission as the response reports it
     */
    public static SubmissionResponseDTO ofWithoutParticipant(SubmissionWithResultsRowDTO row) {
        return of(row, null, null);
    }

    private static SubmissionResponseDTO of(SubmissionWithResultsRowDTO row, @Nullable String participantName, @Nullable List<ParticipationSubmissionDTO> submissions) {
        SubmissionRowDTO submission = row.submission();
        ParticipationRowDTO participation = row.participation();
        var participationDTO = new SubmissionParticipationDTO(participation.id(), participation.type(), participation.testRun(), participation.initializationState(),
                participation.initializationDate(), participation.individualDueDate(), participantName, submissions);
        return new SubmissionResponseDTO(submission.id(), submission.submitted(), submission.type(), submission.submissionDate(), submission.exerciseType().getValue(),
                participationDTO, row.results().stream().map(SubmissionResultDTO::of).toList(), submission.buildFailed(), submission.commitHash(), submission.text(),
                submission.language(), submission.model());
    }

    private static SubmissionResponseDTO of(@NonNull Submission submission, @Nullable List<SubmissionResultDTO> results) {
        SubmissionParticipationDTO participation = null;
        if (submission.getParticipation() != null && Hibernate.isInitialized(submission.getParticipation())) {
            participation = SubmissionParticipationDTO.of(submission.getParticipation());
        }

        Boolean buildFailed = null;
        String commitHash = null;
        String text = null;
        Language language = null;
        String model = null;
        if (submission instanceof ProgrammingSubmission programmingSubmission) {
            buildFailed = programmingSubmission.isBuildFailed();
            commitHash = programmingSubmission.getCommitHash();
        }
        else if (submission instanceof TextSubmission textSubmission) {
            text = textSubmission.getText();
            language = textSubmission.getLanguage();
        }
        else if (submission instanceof ModelingSubmission modelingSubmission) {
            model = modelingSubmission.getModel();
        }

        return new SubmissionResponseDTO(submission.getId(), submission.isSubmitted(), submission.getType(), submission.getSubmissionDate(), submission.getSubmissionExerciseType(),
                participation, results, buildFailed, commitHash, text, language, model);
    }

    @Nullable
    private static List<SubmissionResultDTO> resultsOf(Submission submission) {
        if (!Hibernate.isInitialized(submission.getResults())) {
            return null;
        }
        return submission.getResults().stream().filter(Objects::nonNull).map(SubmissionResultDTO::of).toList();
    }

    /**
     * The participation of a listed submission, without its exercise.
     * <p>
     * The exercise is deliberately left out: all three list endpoints either strip it server-side or hold it as an
     * uninitialized proxy, so it never reached the client, and every consumer page passes the exercise in separately.
     *
     * @param id                  the participation id
     * @param type                the polymorphic discriminator of {@link Participation}
     * @param testRun             whether the participation is a practice or test run
     * @param initializationState the state the participation is in
     * @param initializationDate  when the participation started
     * @param individualDueDate   the individual due date, if one was set
     * @param participantName     the display name of the student or team, null where the participant is withheld
     * @param submissions         the other submissions of the participation, only where the caller asked for them
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record SubmissionParticipationDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String type,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean testRun, @Nullable InitializationState initializationState, @Nullable ZonedDateTime initializationDate,
            @Nullable ZonedDateTime individualDueDate, @Nullable String participantName, @Nullable List<ParticipationSubmissionDTO> submissions) {

        static SubmissionParticipationDTO of(Participation participation) {
            String participantName = participation instanceof StudentParticipation studentParticipation ? studentParticipation.getParticipantName() : null;
            return new SubmissionParticipationDTO(participation.getId(), participation.getType(), participation.isTestRun(), participation.getInitializationState(),
                    participation.getInitializationDate(), participation.getIndividualDueDate(), participantName, null);
        }
    }

    /**
     * A sibling submission of the participation, carrying only what the client needs to resolve the displayed result.
     * <p>
     * {@code submissionDate} is how the client decides whether the participation was in due time: it reads the date of
     * the first sibling, not the one of the listed submission, and without it every listed result is labelled late.
     *
     * @param id                     the submission id
     * @param submissionDate         when that submission was made
     * @param submissionExerciseType the polymorphic discriminator of {@link Submission}
     * @param results                the results of that submission, or null when they were not loaded
     */
    @Schema(name = "SiblingSubmissionDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ParticipationSubmissionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable ZonedDateTime submissionDate,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String submissionExerciseType, @Nullable List<SubmissionResultDTO> results) {
    }

    /**
     * A result of a listed submission.
     * <p>
     * {@code testCaseCount}, {@code passedTestCaseCount} and {@code codeIssueCount} are real columns the client turns
     * into the "x of y passed tests" result string for programming exercises, and {@code correctionRound} is how the
     * assessment dashboard picks the result of the round it displays.
     *
     * @param id                  the result id
     * @param completionDate      when the assessment was completed
     * @param successful          whether the result is successful
     * @param score               the score in percent
     * @param rated               whether the result counts towards the exercise score
     * @param assessmentType      how the result was produced
     * @param correctionRound     the correction round the result belongs to
     * @param hasComplaint        whether a complaint exists for the result
     * @param testCaseCount       the number of programming test cases
     * @param passedTestCaseCount the number of passed programming test cases
     * @param codeIssueCount      the number of static code analysis issues
     * @param assessor            the assessor, where it was loaded
     * @param feedbacks           the feedback of the result, where it was loaded
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record SubmissionResultDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable ZonedDateTime completionDate, @Nullable Boolean successful,
            @Nullable Double score, @Nullable Boolean rated, @Nullable AssessmentType assessmentType, @Nullable Integer correctionRound, @Nullable Boolean hasComplaint,
            @Nullable Integer testCaseCount, @Nullable Integer passedTestCaseCount, @Nullable Integer codeIssueCount, @Nullable UserNameDTO assessor,
            @Nullable List<SubmissionFeedbackDTO> feedbacks) {

        static SubmissionResultDTO of(SubmissionResultRowDTO result) {
            return new SubmissionResultDTO(result.id(), result.completionDate(), result.successful(), result.score(), result.rated(), result.assessmentType(),
                    result.correctionRound(), result.hasComplaint(), result.testCaseCount(), result.passedTestCaseCount(), result.codeIssueCount(), result.assessor(), null);
        }

        static SubmissionResultDTO of(Result result) {
            return of(result, Hibernate.isInitialized(result.getFeedbacks()) ? FeedbackItemDTO.ofStored(result) : null);
        }

        static SubmissionResultDTO of(Result result, @Nullable List<FeedbackItemDTO> feedback) {
            UserNameDTO assessor = result.getAssessor() != null && Hibernate.isInitialized(result.getAssessor()) ? UserNameDTO.of(result.getAssessor()) : null;
            List<SubmissionFeedbackDTO> feedbacks = feedback == null ? null : feedback.stream().map(SubmissionFeedbackDTO::of).toList();
            return new SubmissionResultDTO(result.getId(), result.getCompletionDate(), result.isSuccessful(), result.getScore(), result.isRated(), result.getAssessmentType(),
                    result.getCorrectionRound(), result.hasComplaint(), result.getTestCaseCount(), result.getPassedTestCaseCount(), result.getCodeIssueCount(), assessor,
                    feedbacks);
        }

        /**
         * The feedback of a listed result.
         * <p>
         * {@code testCase} is what the client renders the test name from: the test-run list ships the automatic feedback
         * of programming results, and its test case is the only carrier of that name (this feedback has no text).
         *
         * @param id                  the feedback id, negative for the automatic feedback of a programming result
         * @param text                the feedback title
         * @param detailText          the feedback text, shortened to a preview where a long text exists
         * @param hasLongFeedbackText whether the full text has to be fetched separately
         * @param reference           the assessed element
         * @param credits             the points the feedback is worth
         * @param positive            whether the feedback is positive
         * @param type                how the feedback was produced
         * @param visibility          when the feedback becomes visible to the student
         * @param gradingInstruction  the structured grading instruction the feedback was created from
         * @param testCase            the programming test case the feedback belongs to
         */
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        public record SubmissionFeedbackDTO(Long id, @Nullable String text, @JsonSerialize(using = KeepEmptyStringSerializer.class) @Nullable String detailText,
                @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasLongFeedbackText, @Nullable String reference, @Nullable Double credits, @Nullable Boolean positive,
                @Nullable FeedbackType type, @Nullable Visibility visibility, @Nullable GradingInstructionDTO gradingInstruction, @Nullable FeedbackTestCaseDTO testCase) {

            static SubmissionFeedbackDTO of(FeedbackItemDTO item) {
                return new SubmissionFeedbackDTO(item.id(), item.text(), item.detailText(), item.hasLongFeedbackText(), item.reference(), item.credits(), item.positive(),
                        item.type(), item.visibility(), item.gradingInstruction(), FeedbackTestCaseDTO.of(item.testCase()));
            }

            /**
             * The programming test case of a feedback, with a name of its own in the API specification.
             *
             * @param testName the name of the test
             * @param id       the test case id
             */
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            public record FeedbackTestCaseDTO(String testName, Long id) {

                static @Nullable FeedbackTestCaseDTO of(FeedbackDTO.@Nullable TestCaseDTO testCase) {
                    return testCase == null ? null : new FeedbackTestCaseDTO(testCase.testName(), testCase.id());
                }
            }
        }
    }
}

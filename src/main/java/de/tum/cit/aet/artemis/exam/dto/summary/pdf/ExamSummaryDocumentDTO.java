package de.tum.cit.aet.artemis.exam.dto.summary.pdf;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.dto.BonusResultDTO;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryFeedbackKind;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryQuizResult;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.quiz.domain.ScoringType;

/**
 * The renderer-independent document model of the server-rendered exam summary of one student exam.
 * <p>
 * The model is assembled once from persisted data and is the single input of every renderer. It is never returned from a REST endpoint. Its
 * content hash ({@code ExamSummaryHasher}) covers everything except {@link MetaDTO#generatedAt()}, {@link MetaDTO#language()} and
 * {@link MetaDTO#timeZone()}, so the same persisted state yields the same hash.
 * <p>
 * All points are the values of the on-screen grade summary and all timestamps are instants; the renderer formats them with {@link MetaDTO#timeZone()}.
 * Lists are never null, an absent optional section is {@code null}.
 *
 * @param meta      when and how the document was generated
 * @param exam      the exam as printed on the cover
 * @param student   the examined student and the attempt
 * @param notices   the notices to print prominently on the cover
 * @param result    the result overview, null if the profile may not see results yet
 * @param exercises the exercises in the order of the student exam
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSummaryDocumentDTO(MetaDTO meta, ExamInfoDTO exam, StudentInfoDTO student, List<ExamSummaryNotice> notices, @Nullable ResultOverviewDTO result,
        List<ExerciseSummaryDTO> exercises) {

    /**
     * @param generatedAt     when the persisted data had been read, excluded from the content hash
     * @param rendererVersion the version of the document layout, part of the content hash
     * @param language        the language code of the document, excluded from the content hash
     * @param timeZone        the zone id timestamps are printed in, excluded from the content hash
     * @param viewProfile     whom the document is written for, part of the content hash
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record MetaDTO(Instant generatedAt, String rendererVersion, String language, String timeZone, ExamSummaryViewProfile viewProfile) {
    }

    /**
     * @param examId                 the id of the exam
     * @param courseId               the id of the course
     * @param title                  the exam title
     * @param moduleNumber           the module number, if set
     * @param courseTitle            the course title
     * @param examiner               the examiner, if set
     * @param examMode               real exam or one of the practice modes
     * @param startDate              the visible start of the exam
     * @param endDate                the end of the exam
     * @param workingTimeSeconds     the regular working time, which the working time of the student can differ from
     * @param gracePeriodSeconds     the grace period after the end of the working time
     * @param studentReviewStartDate the start of the student review period, if set
     * @param studentReviewEndDate   the end of the student review period, if set
     * @param accuracyOfScores       the course setting for decimal places in scores
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExamInfoDTO(long examId, long courseId, String title, @Nullable String moduleNumber, String courseTitle, @Nullable String examiner, ExamMode examMode,
            @Nullable Instant startDate, @Nullable Instant endDate, @Nullable Integer workingTimeSeconds, @Nullable Integer gracePeriodSeconds,
            @Nullable Instant studentReviewStartDate, @Nullable Instant studentReviewEndDate, int accuracyOfScores) {
    }

    /**
     * @param studentExamId      the id of the student exam
     * @param name               the name of the student
     * @param login              the login of the student
     * @param registrationNumber the registration (matriculation) number, if set
     * @param testRun            whether the student exam is a test run
     * @param submitted          whether the student exam was submitted
     * @param workingTimeSeconds the individual working time including a time extension
     * @param startedDate        when the student started the exam
     * @param submissionDate     when the student submitted the exam
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StudentInfoDTO(long studentExamId, String name, String login, @Nullable String registrationNumber, boolean testRun, boolean submitted,
            @Nullable Integer workingTimeSeconds, @Nullable Instant startedDate, @Nullable Instant submissionDate) {
    }

    /**
     * The numbers of {@code ExamService#getStudentExamGradesForSummary}, never a second computation.
     *
     * @param maxPoints        the maximum points of the exam
     * @param maxBonusPoints   the maximum bonus points of the exam
     * @param achievedPoints   the overall achieved points, null while a result is still pending
     * @param achievedScore    the overall score in percent, null while a result is still pending
     * @param gradeType        the grade type of the grading scale, null without grading scale
     * @param grade            the final grade, which includes the bonus if there is one
     * @param gradeBeforeBonus the grade without the bonus, null if no bonus was applied
     * @param passed           whether the final grade is a passing grade, null without a grade
     * @param bonus            the bonus source and its effect, if any
     * @param exercises        one row per exercise
     * @param gradeKey         the grade key, ascending by lower bound
     * @param bonusGradeKey    the grade key of the exam or course the bonus comes from, empty without a bonus
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ResultOverviewDTO(@Nullable Double maxPoints, @Nullable Double maxBonusPoints, @Nullable Double achievedPoints, @Nullable Double achievedScore,
            @Nullable GradeType gradeType, @Nullable String grade, @Nullable String gradeBeforeBonus, @Nullable Boolean passed, @Nullable BonusResultDTO bonus,
            List<ExerciseRowDTO> exercises, List<GradeKeyRowDTO> gradeKey, List<GradeKeyRowDTO> bonusGradeKey) {
    }

    /**
     * @param exerciseId     the id of the exercise
     * @param position       the 1-based position in the student exam
     * @param title          the exercise title
     * @param type           the exercise type
     * @param included       how the exercise counts towards the overall score
     * @param maxPoints      the maximum points, 0 for bonus exercises
     * @param bonusPoints    the bonus points of the exercise
     * @param achievedPoints the achieved points
     * @param percentage     the achieved percentage of the maximum points, null if there are none
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExerciseRowDTO(long exerciseId, int position, String title, ExerciseType type, IncludedInOverallScore included, @Nullable Double maxPoints,
            @Nullable Double bonusPoints, @Nullable Double achievedPoints, @Nullable Double percentage) {
    }

    /**
     * @param gradeName      the name of the grade
     * @param lowerBound     the lower bound in percent
     * @param lowerInclusive whether the lower bound belongs to the step
     * @param upperBound     the upper bound in percent
     * @param upperInclusive whether the upper bound belongs to the step
     * @param passing        whether the grade is a passing grade
     * @param achieved       whether this is the grade of the student
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record GradeKeyRowDTO(String gradeName, double lowerBound, boolean lowerInclusive, double upperBound, boolean upperInclusive, boolean passing, boolean achieved) {
    }

    /**
     * Everything printed for one exercise.
     *
     * @param exerciseId        the id of the exercise
     * @param position          the 1-based position in the student exam
     * @param groupTitle        the title of the exercise group
     * @param title             the exercise title
     * @param type              the exercise type
     * @param difficulty        the difficulty, if set
     * @param maxPoints         the maximum points
     * @param bonusPoints       the bonus points
     * @param notSubmitted      whether there is no submission or it was not submitted
     * @param problemStatement  the problem statement as markdown
     * @param achievedPoints    the achieved points, null if results are not visible
     * @param percentage        the achieved percentage, null if results are not visible
     * @param resultCompletedAt when the visible result was completed, null if results are not visible
     * @param feedback          the visible feedback
     * @param omittedFeedback   the feedback items that are left out because there are too many, null if all are printed
     * @param submission        the type specific content of the submission, null if there is none
     * @param complaint         the complaint or request for more feedback about the visible result with its response, null if there is none
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExerciseSummaryDTO(long exerciseId, int position, @Nullable String groupTitle, String title, ExerciseType type, @Nullable DifficultyLevel difficulty,
            @Nullable Double maxPoints, @Nullable Double bonusPoints, boolean notSubmitted, @Nullable String problemStatement, @Nullable Double achievedPoints,
            @Nullable Double percentage, @Nullable Instant resultCompletedAt, List<FeedbackSummaryDTO> feedback, @Nullable TruncationDTO omittedFeedback,
            @Nullable SubmissionDetailsDTO submission, @Nullable ComplaintSummaryDTO complaint) {
    }

    /**
     * A complaint about a result or a request for more feedback, as the student sees it. Who handled it is not part of it, the assessor and the reviewer stay anonymous.
     *
     * @param type         whether it is a complaint or a request for more feedback
     * @param submittedAt  when the student submitted it
     * @param text         what the student wrote
     * @param accepted     whether it was accepted, null as long as it is not answered
     * @param responseText the response, null as long as it is not answered
     * @param respondedAt  when the response was submitted, null as long as it is not answered
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ComplaintSummaryDTO(ComplaintType type, @Nullable Instant submittedAt, @Nullable String text, @Nullable Boolean accepted, @Nullable String responseText,
            @Nullable Instant respondedAt) {
    }

    /**
     * What a document leaves out because the content is longer than the document prints. The hash covers the full content, so that the original can be identified.
     *
     * @param omitted how much is left out, in the unit of the field: characters of a text, or items of a list
     * @param sha256  the SHA-256 of the full content in hex
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TruncationDTO(int omitted, String sha256) {
    }

    /**
     * One feedback item as visible to the profile; the visibility rules of the on-screen summary are applied before this is built.
     *
     * @param kind       where the feedback comes from
     * @param text       the short text, for example the name of the test case, null if the exercise does not show the names to students
     * @param detailText the feedback text
     * @param credits    the points of the feedback
     * @param reference  what the feedback refers to in readable form: a quote of the text, the name of a diagram element, or a file with its lines
     * @param positive   whether the feedback is positive, null if the type has no verdict
     * @param number     the number with which the text answer marks the place the feedback refers to, null if it marks none
     * @param testCaseId the id of the test case, which the tasks of the problem statement refer to
     * @param truncation what is left out of the feedback text, null if it is complete
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FeedbackSummaryDTO(ExamSummaryFeedbackKind kind, @Nullable String text, @Nullable String detailText, @Nullable Double credits, @Nullable String reference,
            @Nullable Boolean positive, @Nullable Integer number, @Nullable Long testCaseId, @Nullable TruncationDTO truncation) {
    }

    /** The type specific content of a submission. Every permitted type belongs to one exercise type; {@code kind} names it in the JSON. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
    @JsonSubTypes({ @JsonSubTypes.Type(value = TextSubmissionDetailsDTO.class, name = "text"),
            @JsonSubTypes.Type(value = FileUploadSubmissionDetailsDTO.class, name = "fileUpload"),
            @JsonSubTypes.Type(value = ProgrammingSubmissionDetailsDTO.class, name = "programming"),
            @JsonSubTypes.Type(value = ModelingSubmissionDetailsDTO.class, name = "modeling"), @JsonSubTypes.Type(value = QuizSubmissionDetailsDTO.class, name = "quiz") })
    public sealed interface SubmissionDetailsDTO
            permits TextSubmissionDetailsDTO, FileUploadSubmissionDetailsDTO, ProgrammingSubmissionDetailsDTO, ModelingSubmissionDetailsDTO, QuizSubmissionDetailsDTO {
    }

    /**
     * @param text           the submission text with its line breaks
     * @param language       the detected language of the text, if any
     * @param wordCount      the number of words of the full text
     * @param characterCount the number of characters of the full text
     * @param segments       the same text cut into the parts that feedback refers to and the parts between them, empty if no feedback refers to a part
     * @param truncation     what is left out of the text, null if it is complete
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TextSubmissionDetailsDTO(@Nullable String text, @Nullable String language, int wordCount, int characterCount, List<TextSegmentDTO> segments,
            @Nullable TruncationDTO truncation) implements SubmissionDetailsDTO {
    }

    /**
     * @param text           a part of the text answer
     * @param feedbackNumber the number of the feedback that refers to this part, null if none does
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TextSegmentDTO(String text, @Nullable Integer feedbackNumber) {
    }

    /**
     * The uploaded file is not part of the document, only what identifies it.
     *
     * @param fileName   the name of the uploaded file
     * @param extension  the extension of the file name in upper case, null if it has none
     * @param uploadedAt when the student submitted the file
     * @param sizeBytes  the size of the stored file, null if it cannot be read
     * @param sha256     the SHA-256 of the stored file in hex, null if it cannot be read
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FileUploadSubmissionDetailsDTO(@Nullable String fileName, @Nullable String extension, @Nullable Instant uploadedAt, @Nullable Long sizeBytes,
            @Nullable String sha256) implements SubmissionDetailsDTO {
    }

    /**
     * The source code is not part of the document, only the commit that was graded.
     *
     * @param commitHash          the full commit hash of the submission
     * @param repositoryUri       the URI of the student repository, if known
     * @param buildFailed         whether the build of the submission failed
     * @param submissionDate      when the commit was submitted
     * @param testCaseCount       the number of test cases of the visible result, null if results are not visible
     * @param passedTestCaseCount the number of passed test cases of the visible result
     * @param codeIssueCount      the number of static code analysis issues of the visible result
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ProgrammingSubmissionDetailsDTO(@Nullable String commitHash, @Nullable String repositoryUri, boolean buildFailed, @Nullable Instant submissionDate,
            @Nullable Integer testCaseCount, @Nullable Integer passedTestCaseCount, @Nullable Integer codeIssueCount) implements SubmissionDetailsDTO {
    }

    /**
     * @param diagramType      the type of the diagram, null if the exercise has none
     * @param explanationText  the explanation the student wrote next to the model
     * @param modelSha256      the SHA-256 of the stored model JSON in hex
     * @param modelLength      the number of characters of the stored model JSON
     * @param outline          a short text representation of the model, one line per element and relationship, for the reader who cannot see the diagram
     * @param outlineTruncated whether the model has more lines than the outline shows; {@code modelSha256} identifies the full model
     * @param truncation       what is left out of the explanation, null if it is complete
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ModelingSubmissionDetailsDTO(@Nullable DiagramType diagramType, @Nullable String explanationText, @Nullable String modelSha256, int modelLength,
            List<String> outline, boolean outlineTruncated, @Nullable TruncationDTO truncation) implements SubmissionDetailsDTO {
    }

    /**
     * @param answers     one entry per question of the quiz in the order of the quiz, also for unanswered questions
     * @param resultState whether to show the evaluation, a missing result notice or neither
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record QuizSubmissionDetailsDTO(List<QuizAnswerDTO> answers, ExamSummaryQuizResult resultState) implements SubmissionDetailsDTO {
    }

    /** The answer to one quiz question. Fields that reveal the solution are null unless the results are visible to the profile. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
    @JsonSubTypes({ @JsonSubTypes.Type(value = MultipleChoiceAnswerDTO.class, name = "multipleChoice"),
            @JsonSubTypes.Type(value = ShortAnswerAnswerDTO.class, name = "shortAnswer"), @JsonSubTypes.Type(value = DragAndDropAnswerDTO.class, name = "dragAndDrop") })
    public sealed interface QuizAnswerDTO permits MultipleChoiceAnswerDTO, ShortAnswerAnswerDTO, DragAndDropAnswerDTO {
    }

    /**
     * @param questionTitle  the title of the question
     * @param text           the question text as markdown
     * @param hint           the hint of the question
     * @param explanation    the explanation of the solution, only with visible results
     * @param maxPoints      the points of the question
     * @param achievedPoints the points of the answer, only with visible results
     * @param scoringType    how the points of the question are computed
     * @param invalid        whether the question was declared invalid, so that it counts as fully correct
     * @param singleChoice   whether exactly one option may be selected
     * @param answered       whether the student answered the question
     * @param options        all options in the order of the question
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record MultipleChoiceAnswerDTO(String questionTitle, @Nullable String text, @Nullable String hint, @Nullable String explanation, double maxPoints,
            @Nullable Double achievedPoints, @Nullable ScoringType scoringType, boolean invalid, boolean singleChoice, boolean answered, List<AnswerOptionDTO> options)
            implements QuizAnswerDTO {
    }

    /**
     * @param text     the option text as markdown
     * @param selected whether the student selected the option
     * @param correct  whether the option is correct, only with visible results and for a valid option
     * @param invalid  whether the option was declared invalid, so that it does not count, only with visible results
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record AnswerOptionDTO(@Nullable String text, boolean selected, @Nullable Boolean correct, boolean invalid) {
    }

    /**
     * @param questionTitle  the title of the question
     * @param text           the question text as markdown with the spot markers
     * @param hint           the hint of the question
     * @param explanation    the explanation of the solution, only with visible results
     * @param maxPoints      the points of the question
     * @param achievedPoints the points of the answer, only with visible results
     * @param scoringType    how the points of the question are computed
     * @param invalid        whether the question was declared invalid, so that it counts as fully correct
     * @param answered       whether the student answered the question
     * @param spots          one entry per spot in the order of the spot numbers
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ShortAnswerAnswerDTO(String questionTitle, @Nullable String text, @Nullable String hint, @Nullable String explanation, double maxPoints,
            @Nullable Double achievedPoints, @Nullable ScoringType scoringType, boolean invalid, boolean answered, List<ShortAnswerSpotDTO> spots) implements QuizAnswerDTO {
    }

    /**
     * @param spotNumber        the number of the spot in the question text
     * @param submittedText     what the student wrote, null if the spot is empty
     * @param correct           whether the text is correct, only with visible results and after the assessment of the quiz
     * @param acceptedSolutions the accepted solutions of the spot, only with visible results
     * @param invalid           whether the spot was declared invalid, only with visible results
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ShortAnswerSpotDTO(int spotNumber, @Nullable String submittedText, @Nullable Boolean correct, List<String> acceptedSolutions, boolean invalid) {
    }

    /**
     * The placement is a table of drop locations, so that the answer can be read without the picture.
     *
     * @param questionTitle  the title of the question
     * @param text           the question text as markdown
     * @param hint           the hint of the question
     * @param explanation    the explanation of the solution, only with visible results
     * @param maxPoints      the points of the question
     * @param achievedPoints the points of the answer, only with visible results
     * @param scoringType    how the points of the question are computed
     * @param invalid        whether the question was declared invalid, so that it counts as fully correct
     * @param answered       whether the student answered the question
     * @param dragItems      all drag items, numbered by position
     * @param dropLocations  one entry per drop location, numbered by position
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record DragAndDropAnswerDTO(String questionTitle, @Nullable String text, @Nullable String hint, @Nullable String explanation, double maxPoints,
            @Nullable Double achievedPoints, @Nullable ScoringType scoringType, boolean invalid, boolean answered, List<DragItemDTO> dragItems, List<DropLocationDTO> dropLocations)
            implements QuizAnswerDTO {
    }

    /**
     * @param number  the 1-based position of the item
     * @param text    the text of the item, null for a picture item
     * @param picture whether the item is a picture
     * @param invalid whether the item was declared invalid, only with visible results
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record DragItemDTO(int number, @Nullable String text, boolean picture, boolean invalid) {
    }

    /**
     * @param number       the 1-based position of the drop location, which the picture of the answer shows as well
     * @param placedItem   the number of the item the student placed here, null if empty
     * @param correct      whether the placement counts as correct, only with visible results; an invalid location or item always does
     * @param correctItems the numbers of the items that belong here, only with visible results; empty for a location that has to stay empty
     * @param invalid      whether the location was declared invalid, only with visible results
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record DropLocationDTO(int number, @Nullable Integer placedItem, @Nullable Boolean correct, List<Integer> correctItems, boolean invalid) {
    }
}

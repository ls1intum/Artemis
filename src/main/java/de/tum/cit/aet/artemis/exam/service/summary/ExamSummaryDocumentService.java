package de.tum.cit.aet.artemis.exam.service.summary;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ComplaintSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExamInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseRowDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FeedbackSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.GradeKeyRowDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MetaDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ResultOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.StudentInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.SubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.service.ExamReadAudience;
import de.tum.cit.aet.artemis.exam.service.ExamService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;

/**
 * Assembles the {@link ExamSummaryDocumentDTO} of one student exam from persisted data.
 * <p>
 * The assembler decides what goes into the document. It does not check whether the caller may fetch the document; the caller has to apply the same gates as the
 * {@code /summary} endpoint (owner, submitted, summary publication date) or the instructor checks first. What the assembler enforces is the visibility of the content:
 * <ul>
 * <li>Without published results (and without instructor profile or test run) the document contains no scores, no feedback and no quiz solutions.</li>
 * <li>Points, grade and bonus are the values of {@link ExamService#getStudentExamGradesForSummary(StudentExam, boolean, ExamReadAudience)}, the same computation as
 * the on-screen summary. Feedback is filtered by {@link ResultService#filterFeedbackForClient(Result)} for the current user.</li>
 * </ul>
 * The type specific content of the submissions is built by {@link ExamSummarySubmissionDetailsBuilder}; it is a summary of what was graded, not the work itself (a file upload is
 * identified by name, size and hash, a programming submission by its commit).
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamSummaryDocumentService {

    /** The version of the document layout. Increase it with every change of the content or order of the document, it is part of the content hash. */
    public static final String RENDERER_VERSION = "1";

    private final ExamService examService;

    private final GradingScaleRepository gradingScaleRepository;

    private final ResultRepository resultRepository;

    private final ResultService resultService;

    private final ComplaintRepository complaintRepository;

    private final ExamSummaryHasher hasher;

    public ExamSummaryDocumentService(ExamService examService, GradingScaleRepository gradingScaleRepository, ResultRepository resultRepository, ResultService resultService,
            ComplaintRepository complaintRepository, JsonMapper jsonMapper) {
        this.examService = examService;
        this.gradingScaleRepository = gradingScaleRepository;
        this.resultRepository = resultRepository;
        this.resultService = resultService;
        this.complaintRepository = complaintRepository;
        this.hasher = new ExamSummaryHasher(jsonMapper);
    }

    /**
     * Assembles the document of a student exam.
     * <p>
     * The student exam is changed: its exercises are replaced by the masked projection of the profile, as the {@code /summary} endpoint does.
     *
     * @param studentExam the student exam with its exercises, which the caller is allowed to read
     * @param profile     whom the document is written for, derived from the caller's role
     * @param locale      the language of the document
     * @param zone        the time zone timestamps are printed in
     * @return the document model
     */
    public ExamSummaryDocumentDTO assemble(StudentExam studentExam, ExamSummaryViewProfile profile, Locale locale, ZoneId zone) {
        boolean instructorCopy = profile == ExamSummaryViewProfile.INSTRUCTOR;
        boolean resultsVisible = instructorCopy || studentExam.isTestRun() || studentExam.areResultsPublishedYet();

        StudentExamWithGradeDTO grades = null;
        if (resultsVisible) {
            // loads the quiz questions and attaches the masked participations, submissions and results itself
            grades = examService.getStudentExamGradesForSummary(studentExam, instructorCopy, audienceOf(profile));
        }
        else {
            examService.loadQuizExercisesForStudentExam(studentExam);
            examService.fetchParticipationsSubmissionsAndResultsForExam(studentExam, audienceOf(profile));
        }
        // the data has been read, from here on only the document is built
        Instant generatedAt = Instant.now();

        Exam exam = studentExam.getExam();
        Course course = exam.getCourse();
        List<Exercise> exercises = studentExam.getExercises().stream().filter(Objects::nonNull).toList();

        var resultOverview = grades == null ? null : buildResultOverview(exam, course, exercises, grades);
        var exerciseSummaries = new ArrayList<ExerciseSummaryDTO>();
        for (int i = 0; i < exercises.size(); i++) {
            exerciseSummaries.add(buildExercise(i + 1, exercises.get(i), grades, resultsVisible, course));
        }

        var meta = new MetaDTO(generatedAt, RENDERER_VERSION, locale.getLanguage(), zone.getId(), profile);
        return new ExamSummaryDocumentDTO(meta, buildExamInfo(exam, course), buildStudentInfo(studentExam), buildNotices(studentExam, profile, resultsVisible), resultOverview,
                exerciseSummaries);
    }

    /**
     * Computes the content hash of a document.
     *
     * @param document the document model
     * @return the SHA-256 of the canonical JSON of the content, see {@link ExamSummaryHasher}
     */
    public String contentHash(ExamSummaryDocumentDTO document) {
        return hasher.contentHash(document);
    }

    private static ExamReadAudience audienceOf(ExamSummaryViewProfile profile) {
        return profile == ExamSummaryViewProfile.INSTRUCTOR ? ExamReadAudience.INSTRUCTOR : ExamReadAudience.STUDENT;
    }

    private static List<ExamSummaryNotice> buildNotices(StudentExam studentExam, ExamSummaryViewProfile profile, boolean resultsVisible) {
        var notices = new ArrayList<ExamSummaryNotice>();
        if (studentExam.isTestRun()) {
            notices.add(ExamSummaryNotice.TEST_RUN);
        }
        if (!Boolean.TRUE.equals(studentExam.isSubmitted())) {
            notices.add(ExamSummaryNotice.UNSUBMITTED);
        }
        if (profile == ExamSummaryViewProfile.INSTRUCTOR && !studentExam.isTestRun() && !studentExam.areResultsPublishedYet()) {
            notices.add(ExamSummaryNotice.INSTRUCTOR_COPY);
        }
        if (!resultsVisible) {
            notices.add(ExamSummaryNotice.RESULTS_NOT_PUBLISHED);
        }
        return notices;
    }

    private static ExamInfoDTO buildExamInfo(Exam exam, Course course) {
        return new ExamInfoDTO(exam.getId(), course.getId(), exam.getTitle(), exam.getModuleNumber(), exam.getCourseName(), exam.getExaminer(), exam.getExamMode(),
                toInstant(exam.getStartDate()), toInstant(exam.getEndDate()), exam.getGracePeriod(), toInstant(exam.getExamStudentReviewStart()),
                toInstant(exam.getExamStudentReviewEnd()));
    }

    private static StudentInfoDTO buildStudentInfo(StudentExam studentExam) {
        User user = studentExam.getUser();
        return new StudentInfoDTO(studentExam.getId(), user.getName(), user.getLogin(), user.getRegistrationNumber(), studentExam.isTestRun(),
                Boolean.TRUE.equals(studentExam.isSubmitted()), studentExam.getWorkingTime(), toInstant(studentExam.getStartedDate()), toInstant(studentExam.getSubmissionDate()));
    }

    private ResultOverviewDTO buildResultOverview(Exam exam, Course course, List<Exercise> exercises, StudentExamWithGradeDTO grades) {
        var studentResult = grades.studentResult();
        Map<Long, Double> achievedPointsPerExercise = grades.achievedPointsPerExercise() == null ? Map.of() : grades.achievedPointsPerExercise();

        var rows = new ArrayList<ExerciseRowDTO>();
        for (int i = 0; i < exercises.size(); i++) {
            Exercise exercise = exercises.get(i);
            Double achievedPoints = achievedPointsPerExercise.get(exercise.getId());
            rows.add(new ExerciseRowDTO(exercise.getId(), i + 1, exercise.getTitle(), exercise.getExerciseType(), exercise.getIncludedInOverallScore(), exercise.getMaxPoints(),
                    exercise.getBonusPoints(), achievedPoints, percentage(achievedPoints, exercise.getMaxPoints(), course)));
        }

        // the grade of the first correction is only printed if the bonus changed the grade
        String gradeBeforeBonus = studentResult.gradeWithBonus() != null ? studentResult.overallGradeInFirstCorrection() : null;
        var gradingScale = gradingScaleRepository.findByExamId(exam.getId());
        return new ResultOverviewDTO(grades.maxPoints(), grades.maxBonusPoints(), studentResult.overallPointsAchieved(), studentResult.overallScoreAchieved(), grades.gradeType(),
                blankToNull(studentResult.overallGrade()), blankToNull(gradeBeforeBonus), studentResult.hasPassed(), studentResult.gradeWithBonus(), rows,
                gradingScale.map(scale -> buildGradeKey(scale, studentResult.overallGrade())).orElse(List.of()));
    }

    private static List<GradeKeyRowDTO> buildGradeKey(GradingScale gradingScale, @Nullable String studentGrade) {
        return gradingScale.getGradeSteps().stream().sorted(Comparator.comparingDouble(GradeStep::getLowerBoundPercentage))
                .map(step -> new GradeKeyRowDTO(step.getGradeName(), step.getLowerBoundPercentage(), step.isLowerBoundInclusive(), step.getUpperBoundPercentage(),
                        step.isUpperBoundInclusive(), step.getIsPassingGrade(), Objects.equals(step.getGradeName(), studentGrade)))
                .toList();
    }

    private ExerciseSummaryDTO buildExercise(int position, Exercise exercise, @Nullable StudentExamWithGradeDTO grades, boolean resultsVisible, Course course) {
        StudentParticipation participation = exercise.getStudentParticipations().stream().findFirst().orElse(null);
        Submission submission = participation == null ? null : participation.findLatestSubmission().orElse(null);
        boolean notSubmitted = submission == null || !Boolean.TRUE.equals(submission.isSubmitted());

        Double achievedPoints = null;
        Double percentage = null;
        Instant completedAt = null;
        Result visibleResult = null;
        List<FeedbackSummaryDTO> feedback = List.of();
        ComplaintSummaryDTO complaint = null;
        if (resultsVisible && grades != null) {
            achievedPoints = grades.achievedPointsPerExercise() == null ? null : grades.achievedPointsPerExercise().get(exercise.getId());
            percentage = percentage(achievedPoints, exercise.getMaxPoints(), course);
            // only a completed, grade relevant result may be printed; the masked graph holds no other result unless the profile may see it
            visibleResult = submission == null ? null : submission.getLatestCompletedResult();
            if (visibleResult != null) {
                completedAt = toInstant(visibleResult.getCompletionDate());
                feedback = loadVisibleFeedback(visibleResult);
                complaint = loadComplaint(submission);
            }
        }
        SubmissionDetailsDTO details = notSubmitted ? null : ExamSummarySubmissionDetailsBuilder.build(exercise, participation, submission, visibleResult, resultsVisible);
        return new ExerciseSummaryDTO(exercise.getId(), position, exercise.getExerciseGroup() == null ? null : exercise.getExerciseGroup().getTitle(), exercise.getTitle(),
                exercise.getExerciseType(), exercise.getDifficulty(), exercise.getMaxPoints(), exercise.getBonusPoints(), notSubmitted, exercise.getProblemStatement(),
                achievedPoints, percentage, completedAt, feedback, details, complaint);
    }

    /**
     * The complaint of the submission as the {@code complaints?submissionId=} endpoint delivers it to the student: the response is part of it only once it is answered, and the
     * assessor and the reviewer are not. A complaint exists only after the review period has started, and quizzes have none, so there is no further check.
     */
    @Nullable
    private ComplaintSummaryDTO loadComplaint(Submission submission) {
        return complaintRepository.findWithEagerComplaintResponseByResultSubmissionId(submission.getId()).map(ExamSummaryDocumentService::toComplaintSummary).orElse(null);
    }

    private static ComplaintSummaryDTO toComplaintSummary(Complaint complaint) {
        ComplaintResponse response = complaint.isAccepted() == null ? null : complaint.getComplaintResponse();
        return new ComplaintSummaryDTO(complaint.getComplaintType(), toInstant(complaint.getSubmittedTime()), complaint.getComplaintText(), complaint.isAccepted(),
                response == null ? null : response.getResponseText(), response == null ? null : toInstant(response.getSubmittedTime()));
    }

    /** The feedback of the result as the {@code results/{id}/details} endpoint delivers it: reloaded with its feedback items and filtered for the current user. */
    private List<FeedbackSummaryDTO> loadVisibleFeedback(Result maskedResult) {
        Result result = resultRepository.findByIdWithEagerFeedbacksElseThrow(maskedResult.getId());
        if (result.getCompletionDate() == null) {
            return List.of();
        }
        return resultService.filterFeedbackForClient(result).stream().map(ExamSummaryDocumentService::toFeedbackSummary).toList();
    }

    private static FeedbackSummaryDTO toFeedbackSummary(Feedback feedback) {
        return new FeedbackSummaryDTO(feedback.getText(), feedback.getDetailText(), feedback.getCredits(), feedback.getReference(), feedback.isPositive());
    }

    @Nullable
    private static Double percentage(@Nullable Double achievedPoints, @Nullable Double maxPoints, Course course) {
        if (achievedPoints == null || maxPoints == null || maxPoints <= 0) {
            return null;
        }
        return RoundingUtil.roundScoreSpecifiedByCourseSettings(achievedPoints / maxPoints * 100.0, course);
    }

    /** Without a grading scale the grade is the empty string, which the document leaves out like any other missing value. */
    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value;
    }

    @Nullable
    private static Instant toInstant(@Nullable ZonedDateTime date) {
        return date == null ? null : date.toInstant();
    }
}

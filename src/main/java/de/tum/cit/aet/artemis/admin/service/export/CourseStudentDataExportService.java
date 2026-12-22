package de.tum.cit.aet.artemis.admin.service.export;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundScoreSpecifiedByCourseSettings;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.repository.LLMTokenUsageTraceRepository;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.atlas.api.LearnerProfileApi;
import de.tum.cit.aet.artemis.communication.dto.CoursePostExportDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.PostRepository;
import de.tum.cit.aet.artemis.core.util.StatisticsUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseScoreColumnDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.iris.api.IrisSettingsApi;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupApi;

/**
 * Service for exporting student data from a course for archival purposes.
 * <p>
 * This service exports data that would be deleted during a course reset, allowing
 * instructors to preserve student data before resetting or at the end of a semester.
 * <p>
 * Exported data includes:
 * <ul>
 * <li>Course scores (aggregated student scores for all exercises)</li>
 * <li>Exam scores (aggregated student scores per exam)</li>
 * <li>Participation results with feedback (latest submission + result)</li>
 * <li>Posts and messages from conversations</li>
 * <li>Competency progress records</li>
 * <li>Course learner profiles</li>
 * <li>Tutorial group registrations</li>
 * <li>Iris chat sessions</li>
 * <li>LLM token usage traces</li>
 * </ul>
 */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseStudentDataExportService {

    private static final Logger log = LoggerFactory.getLogger(CourseStudentDataExportService.class);

    /** Everything an exam title may not contribute to a file name, replaced by an underscore. */
    private static final Pattern UNSAFE_TITLE_CHARACTER = Pattern.compile("[^a-zA-Z0-9-_]");

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // The two reports used to load independently. Keep their two chances to read the inputs even for failures
    // without a Spring transient classification. Never repeat a file write.
    private static final RetryTemplate SCORE_READ = RetryTemplate.builder().maxAttempts(2).retryOn(RuntimeException.class).noBackoff().build();

    private final ParticipationRepository participationRepository;

    private final PostRepository postRepository;

    private final AnswerPostRepository answerPostRepository;

    private final LLMTokenUsageTraceRepository llmTokenUsageTraceRepository;

    private final CourseRepository courseRepository;

    private final Optional<CompetencyProgressApi> competencyProgressApi;

    private final Optional<LearnerProfileApi> learnerProfileApi;

    private final Optional<IrisSettingsApi> irisSettingsApi;

    private final Optional<TutorialGroupApi> tutorialGroupApi;

    private final GradingScaleRepository gradingScaleRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final UserRepository userRepository;

    private final JsonMapper objectMapper;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    public CourseStudentDataExportService(ParticipationRepository participationRepository, PostRepository postRepository, AnswerPostRepository answerPostRepository,
            LLMTokenUsageTraceRepository llmTokenUsageTraceRepository, CourseRepository courseRepository, Optional<CompetencyProgressApi> competencyProgressApi,
            Optional<LearnerProfileApi> learnerProfileApi, Optional<IrisSettingsApi> irisSettingsApi, Optional<TutorialGroupApi> tutorialGroupApi,
            GradingScaleRepository gradingScaleRepository, StudentParticipationRepository studentParticipationRepository, UserRepository userRepository, JsonMapper objectMapper,
            ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        this.participationRepository = participationRepository;
        this.postRepository = postRepository;
        this.answerPostRepository = answerPostRepository;
        this.llmTokenUsageTraceRepository = llmTokenUsageTraceRepository;
        this.courseRepository = courseRepository;
        this.competencyProgressApi = competencyProgressApi;
        this.learnerProfileApi = learnerProfileApi;
        this.irisSettingsApi = irisSettingsApi;
        this.tutorialGroupApi = tutorialGroupApi;
        this.gradingScaleRepository = gradingScaleRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * Exports all student data for a course to the specified output directory.
     * <p>
     * This method creates a "student-data" subdirectory containing:
     * <ul>
     * <li>course-scores.csv - Aggregated student scores for all exercises</li>
     * <li>exam-scores-{examId}.csv - Aggregated student scores per exam</li>
     * <li>participation-results.csv - Latest submissions and results with feedback</li>
     * <li>posts.csv - All posts and answer posts</li>
     * <li>competency-progress.csv - Competency progress records</li>
     * <li>learner-profiles.csv - Course learner profiles</li>
     * <li>tutorial-group-registrations.csv - Tutorial group registrations</li>
     * <li>iris-sessions.json - Iris chat sessions (if available)</li>
     * <li>llm-token-usage.csv - LLM token usage traces</li>
     * </ul>
     *
     * @param courseId  the ID of the course to export data from
     * @param outputDir the directory where the student-data folder will be created
     * @param errors    list to collect any export errors
     * @return list of paths to exported files
     * @throws IllegalStateException if both reads of the shared course score inputs fail
     */
    public List<Path> exportAllStudentData(long courseId, Path outputDir, List<String> errors) {
        List<Path> exportedFiles = new ArrayList<>();

        try {
            Path studentDataDir = outputDir.resolve("student-data");
            Files.createDirectories(studentDataDir);

            exportCourseScoresAndGrades(courseId, studentDataDir, errors, exportedFiles);

            // Note: Exam scores are exported separately by CourseArchiveService to avoid circular dependencies

            // Export participation results with feedback
            exportParticipationResults(courseId, studentDataDir, errors).ifPresent(exportedFiles::add);

            // Export posts and answers
            exportPosts(courseId, studentDataDir, errors).ifPresent(exportedFiles::add);

            // Export competency progress
            exportCompetencyProgress(courseId, studentDataDir, errors).ifPresent(exportedFiles::add);

            // Export learner profiles
            exportLearnerProfiles(courseId, studentDataDir, errors).ifPresent(exportedFiles::add);

            // Export tutorial group registrations
            exportTutorialGroupRegistrations(courseId, studentDataDir, errors).ifPresent(exportedFiles::add);

            // Export Iris chat sessions
            exportIrisChatSessions(courseId, studentDataDir, errors).ifPresent(exportedFiles::add);

            // Export LLM token usage traces
            exportLLMTokenUsageTraces(courseId, studentDataDir, errors).ifPresent(exportedFiles::add);

            log.info("Successfully exported student data for course {} to {}", courseId, studentDataDir);
        }
        catch (IOException e) {
            String message = "Failed to create student-data directory for course " + courseId;
            log.error(message, e);
            errors.add(message);
        }

        return exportedFiles;
    }

    /**
     * Exports participation results with the latest submission and result for each participation.
     * Includes both rated (before due date) and practice (after due date) participations.
     *
     * @param courseId  the course ID
     * @param outputDir the directory to write to
     * @param errors    list to collect errors
     * @return path to the exported file
     */
    private Optional<Path> exportParticipationResults(long courseId, Path outputDir, List<String> errors) {
        try {
            List<StudentParticipation> participations = participationRepository.findAllWithLatestSubmissionAndResultByCourseId(courseId);

            if (participations.isEmpty()) {
                log.info("No participations found for course {}", courseId);
                return Optional.empty();
            }

            // the automatic test-case and SCA feedback of programming results lives in JSON-ignored typed
            // tables - attach the synthesized legacy views (two grouped queries for all results) so the
            // exported CSV keeps containing the automatic feedback
            List<Result> latestResults = participations.stream().map(this::getLatestSubmission).filter(Objects::nonNull).map(this::getLatestResult).filter(Objects::nonNull)
                    .toList();
            programmingFeedbackSynthesizerService.attachSynthesizedFeedback(latestResults);

            List<String> lines = new ArrayList<>();
            lines.add("ExerciseId,ExerciseTitle,ParticipantLogin,ParticipantName,ParticipationType,SubmissionDate,Score,Rated,Successful,FeedbackCount,FeedbackDetails");

            for (StudentParticipation participation : participations) {
                Submission latestSubmission = getLatestSubmission(participation);
                Result latestResult = latestSubmission != null ? getLatestResult(latestSubmission) : null;

                String exerciseId = participation.getExercise() != null ? String.valueOf(participation.getExercise().getId()) : "";
                String exerciseTitle = participation.getExercise() != null ? escapeCSV(participation.getExercise().getTitle()) : "";
                String participantLogin = participation.getParticipant() != null ? participation.getParticipant().getParticipantIdentifier() : "";
                String participantName = participation.getParticipant() != null ? escapeCSV(participation.getParticipant().getName()) : "";
                String participationType = participation.isPracticeMode() ? "PRACTICE" : "RATED";
                String submissionDate = latestSubmission != null && latestSubmission.getSubmissionDate() != null ? latestSubmission.getSubmissionDate().format(DATE_FORMATTER) : "";

                String score = "";
                String rated = "";
                String successful = "";
                String feedbackCount = "0";
                String feedbackDetails = "";

                if (latestResult != null) {
                    score = latestResult.getScore() != null ? String.valueOf(latestResult.getScore()) : "";
                    rated = String.valueOf(latestResult.isRated());
                    successful = latestResult.isSuccessful() != null ? String.valueOf(latestResult.isSuccessful()) : "";

                    if (latestResult.getFeedbacks() != null && !latestResult.getFeedbacks().isEmpty()) {
                        feedbackCount = String.valueOf(latestResult.getFeedbacks().size());
                        feedbackDetails = escapeCSV(formatFeedbacks(latestResult.getFeedbacks()));
                    }
                }

                lines.add(String.join(",", exerciseId, exerciseTitle, participantLogin, participantName, participationType, submissionDate, score, rated, successful, feedbackCount,
                        feedbackDetails));
            }

            Path outputFile = outputDir.resolve("participation-results.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export participation results for course " + courseId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /**
     * Exports all posts and answer posts from the course.
     *
     * @param courseId  the course ID
     * @param outputDir the directory to write to
     * @param errors    list to collect errors
     * @return path to the exported file
     */
    private Optional<Path> exportPosts(long courseId, Path outputDir, List<String> errors) {
        try {
            var posts = postRepository.findPostsForCourseExport(courseId);
            var answerPosts = answerPostRepository.findAnswersForCourseExport(courseId);

            if (posts.isEmpty() && answerPosts.isEmpty()) {
                log.info("No posts found for course {}", courseId);
                return Optional.empty();
            }

            List<String> lines = new ArrayList<>();
            lines.add("Type,Id,AuthorLogin,CreationDate,Content,ConversationId,ParentPostId");

            // Export regular posts
            posts.forEach(post -> lines.add(postExportLine("POST", post)));
            answerPosts.forEach(answer -> lines.add(postExportLine("ANSWER", answer)));

            Path outputFile = outputDir.resolve("posts.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export posts for course " + courseId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    private String postExportLine(String type, CoursePostExportDTO post) {
        String created = post.creationDate() == null ? "" : post.creationDate().format(DATE_FORMATTER);
        return String.join(",", type, String.valueOf(post.id()), Objects.toString(post.authorLogin(), ""), created, escapeCSV(post.content()),
                Objects.toString(post.conversationId(), ""), Objects.toString(post.parentPostId(), ""));
    }

    /**
     * Exports competency progress records for the course.
     *
     * @param courseId  the course ID
     * @param outputDir the directory to write to
     * @param errors    list to collect errors
     * @return path to the exported file
     */
    private Optional<Path> exportCompetencyProgress(long courseId, Path outputDir, List<String> errors) {
        if (competencyProgressApi.isEmpty()) {
            return Optional.empty();
        }

        try {
            var progressList = competencyProgressApi.get().findAllForExportByCourseId(courseId);

            if (progressList.isEmpty()) {
                log.info("No competency progress found for course {}", courseId);
                return Optional.empty();
            }

            List<String> lines = new ArrayList<>();
            lines.add("CompetencyId,CompetencyTitle,UserLogin,Progress,Confidence,LastModified");

            for (var progress : progressList) {
                String competencyId = progress.competencyId() != null ? String.valueOf(progress.competencyId()) : "";
                String competencyTitle = escapeCSV(progress.competencyTitle());
                String userLogin = progress.userLogin() != null ? progress.userLogin() : "";
                String progressValue = progress.progress() != null ? String.valueOf(progress.progress()) : "";
                String confidence = progress.confidence() != null ? String.valueOf(progress.confidence()) : "";
                String lastModified = progress.lastModifiedDate() != null ? DATE_FORMATTER.format(progress.lastModifiedDate().atZone(java.time.ZoneId.systemDefault())) : "";

                lines.add(String.join(",", competencyId, competencyTitle, userLogin, progressValue, confidence, lastModified));
            }

            Path outputFile = outputDir.resolve("competency-progress.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export competency progress for course " + courseId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /**
     * Exports course learner profiles.
     *
     * @param courseId  the course ID
     * @param outputDir the directory to write to
     * @param errors    list to collect errors
     * @return path to the exported file
     */
    private Optional<Path> exportLearnerProfiles(long courseId, Path outputDir, List<String> errors) {
        if (learnerProfileApi.isEmpty()) {
            return Optional.empty();
        }

        try {
            var profiles = learnerProfileApi.get().findAllForExportByCourseId(courseId);

            if (profiles.isEmpty()) {
                log.info("No learner profiles found for course {}", courseId);
                return Optional.empty();
            }

            List<String> lines = new ArrayList<>();
            lines.add("UserLogin,AimForGradeOrBonus,TimeInvestment,RepetitionIntensity");

            for (var profile : profiles) {
                String userLogin = profile.userLogin() != null ? profile.userLogin() : "";
                String aimForGradeOrBonus = profile.aimForGradeOrBonus() != null ? String.valueOf(profile.aimForGradeOrBonus()) : "";
                String timeInvestment = profile.timeInvestment() != null ? String.valueOf(profile.timeInvestment()) : "";
                String repetitionIntensity = profile.repetitionIntensity() != null ? String.valueOf(profile.repetitionIntensity()) : "";

                lines.add(String.join(",", userLogin, aimForGradeOrBonus, timeInvestment, repetitionIntensity));
            }

            Path outputFile = outputDir.resolve("learner-profiles.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export learner profiles for course " + courseId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /**
     * Exports Iris chat sessions for the course.
     *
     * @param courseId  the course ID
     * @param outputDir the directory to write to
     * @param errors    list to collect errors
     * @return path to the exported file
     */
    private Optional<Path> exportIrisChatSessions(long courseId, Path outputDir, List<String> errors) {
        if (irisSettingsApi.isEmpty()) {
            return Optional.empty();
        }

        try {
            var sessions = irisSettingsApi.get().findCourseChatSessionsForExport(courseId);

            if (sessions.isEmpty()) {
                log.info("No Iris chat sessions found for course {}", courseId);
                return Optional.empty();
            }

            Path outputFile = outputDir.resolve("iris-sessions.json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(outputFile.toFile(), sessions);
            return Optional.of(outputFile);
        }
        catch (Exception e) {
            String message = "Failed to export Iris chat sessions for course " + courseId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /**
     * Exports LLM token usage traces for the course.
     * Each trace may contain multiple requests, and each request is exported as a separate row.
     *
     * @param courseId  the course ID
     * @param outputDir the directory to write to
     * @param errors    list to collect errors
     * @return path to the exported file
     */
    private Optional<Path> exportLLMTokenUsageTraces(long courseId, Path outputDir, List<String> errors) {
        try {
            var requests = llmTokenUsageTraceRepository.findRequestsForCourseExport(courseId);

            if (requests.isEmpty()) {
                log.info("No LLM token usage traces found for course {}", courseId);
                return Optional.empty();
            }

            List<String> lines = new ArrayList<>();
            lines.add("TraceId,ServiceType,UserId,ExerciseId,Time,Model,Pipeline,NumInputTokens,NumOutputTokens,NumCachedInputTokens,NumCacheWriteInputTokens,TotalCostUsd");

            for (var request : requests) {
                if (request.requestId() == null) {
                    continue;
                }
                String time = request.time() == null ? "" : request.time().format(DATE_FORMATTER);
                lines.add(String.join(",", String.valueOf(request.traceId()), request.serviceType() == null ? "" : request.serviceType().name(),
                        Objects.toString(request.userId(), ""), Objects.toString(request.exerciseId(), ""), time, Objects.toString(request.model(), ""),
                        Objects.toString(request.pipeline(), ""), String.valueOf(request.inputTokens()), String.valueOf(request.outputTokens()),
                        String.valueOf(request.cachedInputTokens()), String.valueOf(request.cacheWriteInputTokens()), Objects.toString(request.totalCostUsd(), "")));
            }

            Path outputFile = outputDir.resolve("llm-token-usage.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export LLM token usage traces for course " + courseId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /** Shared only within a single archive. The distribution includes scored IDs even if a corresponding account is missing from the score sheet. */
    private record CourseScoreData(Course course, List<CourseScoreColumnDTO> exercises, Map<Long, Map<Long, Double>> scores, Map<Long, Double> presentationScores,
            Optional<GradingScale> gradingScale) {
    }

    private Optional<CourseScoreData> loadCourseScoreData(long courseId) {
        var gradeScores = studentParticipationRepository.findGradeScoresForAllExercisesForCourse(courseId);
        if (gradeScores.isEmpty()) {
            return Optional.empty();
        }

        var course = courseRepository.findByIdElseThrow(courseId);
        var exercises = courseRepository.findScoreColumnsForExport(courseId).stream()
                .sorted(Comparator.comparing((CourseScoreColumnDTO e) -> e.type().name()).thenComparing(CourseScoreColumnDTO::title)).toList();
        Map<Long, Map<Long, Double>> scores = new HashMap<>();
        Map<Long, Double> presentationScores = new HashMap<>();
        for (var score : gradeScores) {
            scores.computeIfAbsent(score.userId(), _ -> new HashMap<>()).put(score.exerciseId(), score.score());
            if (score.presentationScore() != null && score.presentationScore() > 0) {
                presentationScores.merge(score.userId(), 1.0, Double::sum);
            }
        }
        return Optional.of(new CourseScoreData(course, exercises, scores, presentationScores, gradingScaleRepository.findByCourseId(courseId)));
    }

    private void exportCourseScoresAndGrades(long courseId, Path outputDir, List<String> errors, List<Path> exportedFiles) {
        CourseScoreData data;
        try {
            var scores = SCORE_READ.execute(_ -> loadCourseScoreData(courseId));
            if (scores.isEmpty()) {
                return;
            }
            data = scores.get();
        }
        catch (RuntimeException e) {
            // Without the shared input neither report can be produced. Do not let retention use
            // an incomplete archive as the backup for a later course reset.
            throw new IllegalStateException("Failed to load course scores for course " + courseId, e);
        }

        // A failure writing one file must not prevent the other one from being written.
        exportCourseScores(data, outputDir, errors).ifPresent(exportedFiles::add);
        data.gradingScale().flatMap(scale -> exportCourseGradeDistribution(data, scale, outputDir, errors)).ifPresent(exportedFiles::add);
    }

    private Optional<Path> exportCourseScores(CourseScoreData data, Path outputDir, List<String> errors) {
        Course course = data.course();
        try {
            var exercises = data.exercises();
            var gradingScaleOpt = data.gradingScale();
            var studentIds = data.scores().keySet();
            var usersById = userRepository.findAllStudentsByIdIn(studentIds).stream().collect(Collectors.toMap(StudentDTO::id, u -> u));

            // Build header
            List<String> headerParts = new ArrayList<>();
            headerParts.add("Name");
            headerParts.add("Username");
            headerParts.add("Email");
            headerParts.add("RegistrationNumber");

            // Add exercise columns
            for (CourseScoreColumnDTO exercise : exercises) {
                String exerciseTitle = Objects.toString(exercise.title(), "");
                headerParts.add(escapeCSV(exerciseTitle + " Points"));
                headerParts.add(escapeCSV(exerciseTitle + " Score"));
            }

            // Check if presentation points are configured
            boolean hasPresentationPoints = course.getPresentationScore() != null && course.getPresentationScore() > 0;
            if (hasPresentationPoints) {
                headerParts.add("Presentation Score");
            }

            headerParts.add("Overall Points");
            headerParts.add("Overall Score");
            headerParts.add("Max Points");

            if (gradingScaleOpt.isPresent()) {
                headerParts.add("Grade");
                headerParts.add("Passed");
            }

            List<String> lines = new ArrayList<>();
            lines.add(String.join(",", headerParts));

            // Calculate max points from all exercises in the list (already filtered to exclude NOT_INCLUDED)
            double maxPoints = exercises.stream().mapToDouble(CourseScoreColumnDTO::maxPoints).sum();

            // Collect statistics data
            List<Double> allOverallPoints = new ArrayList<>();
            List<Double> allOverallScores = new ArrayList<>();
            Map<Long, List<Double>> pointsByExercise = new HashMap<>();

            // Build data rows for each student
            for (Long studentId : studentIds) {
                var user = usersById.get(studentId);
                if (user == null) {
                    continue;
                }

                Map<Long, Double> studentScores = data.scores().get(studentId);

                List<String> rowParts = new ArrayList<>();
                rowParts.add(escapeCSV(user.name()));
                rowParts.add(user.login());
                rowParts.add(user.email() != null ? user.email() : "");
                rowParts.add(user.registrationNumber() != null ? user.registrationNumber() : "");

                double totalPoints = 0.0;

                // Add exercise columns
                for (CourseScoreColumnDTO exercise : exercises) {
                    Double score = studentScores.get(exercise.id());
                    double exercisePoints = 0.0;
                    double exerciseScore = 0.0;

                    if (score != null) {
                        exerciseScore = roundScoreSpecifiedByCourseSettings(score, course);
                        exercisePoints = roundScoreSpecifiedByCourseSettings(score * 0.01 * exercise.maxPoints(), course);
                        // Add to total - exercises list is already filtered to exclude NOT_INCLUDED
                        totalPoints += exercisePoints;
                    }

                    rowParts.add(formatValue(exercisePoints, course));
                    rowParts.add(formatValue(exerciseScore, course));

                    // Collect for statistics
                    pointsByExercise.computeIfAbsent(exercise.id(), _ -> new ArrayList<>()).add(exercisePoints);
                }

                // Presentation score
                if (hasPresentationPoints) {
                    double presentationScore = data.presentationScores().getOrDefault(studentId, 0.0);
                    rowParts.add(formatValue(presentationScore, course));
                }

                double overallScore = maxPoints > 0 ? roundScoreSpecifiedByCourseSettings(totalPoints / maxPoints * 100.0, course) : 0.0;

                rowParts.add(formatValue(totalPoints, course));
                rowParts.add(formatValue(overallScore, course));
                rowParts.add(formatValue(maxPoints, course));

                // Collect for statistics
                allOverallPoints.add(totalPoints);
                allOverallScores.add(overallScore);

                // Grade if grading scale exists
                if (gradingScaleOpt.isPresent()) {
                    try {
                        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(overallScore, gradingScaleOpt.get());
                        rowParts.add(escapeCSV(gradeStep.getGradeName()));
                        rowParts.add(String.valueOf(gradeStep.getIsPassingGrade()));
                    }
                    catch (Exception e) {
                        rowParts.add("");
                        rowParts.add("");
                    }
                }

                lines.add(String.join(",", rowParts));
            }

            // Add statistics rows
            lines.add("");
            lines.add("---Statistics---");

            // Prepare data for statistics helper
            Map<Long, Double> maxPointsByExercise = exercises.stream().collect(Collectors.toMap(CourseScoreColumnDTO::id, CourseScoreColumnDTO::maxPoints));
            int suffixCells = gradingScaleOpt.isPresent() ? 2 : 0;

            // Max row
            lines.add(String.join(",", createCourseMaxRow(exercises, maxPoints, hasPresentationPoints, course, gradingScaleOpt.isPresent())));

            // Average row
            lines.add(String.join(",", createCourseStatisticsRow("Average", exercises, pointsByExercise, maxPointsByExercise, StatisticsUtil::calculateMean, hasPresentationPoints,
                    allOverallPoints, allOverallScores, suffixCells, course)));

            // Median row
            lines.add(String.join(",", createCourseStatisticsRow("Median", exercises, pointsByExercise, maxPointsByExercise, StatisticsUtil::calculateMedian, hasPresentationPoints,
                    allOverallPoints, allOverallScores, suffixCells, course)));

            // Standard deviation row
            lines.add(String.join(",", createCourseStatisticsRow("Std Dev", exercises, pointsByExercise, maxPointsByExercise, StatisticsUtil::calculateStandardDeviation,
                    hasPresentationPoints, allOverallPoints, allOverallScores, suffixCells, course)));

            // Participant count row
            lines.add("Participants," + studentIds.size());

            Path outputFile = outputDir.resolve("course-scores.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export course scores for course " + course.getId();
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /**
     * Exports comprehensive exam scores from the provided ExamScoresDTO.
     * Provides detailed information including per-exercise-group breakdown,
     * grades, bonus information, and plagiarism verdicts.
     * Also includes statistics rows.
     * <p>
     * This method is public to allow CourseArchiveService to call it with pre-fetched exam data,
     * avoiding circular dependencies with ExamApi.
     *
     * @param examScores the exam scores data to export
     * @param outputDir  the directory to write to
     * @param errors     list to collect errors
     * @param course     the course for rounding precision
     * @return list of paths to exported files (exam scores and grade distribution)
     */
    public List<Path> exportExamScoresFromData(ExamScoresDTO examScores, Path outputDir, List<String> errors, Course course) {
        List<Path> exportedFiles = new ArrayList<>();

        if (examScores == null || examScores.studentResults().isEmpty()) {
            log.info("No exam scores found for exam {}", examScores != null ? examScores.examId() : "null");
            return exportedFiles;
        }

        Long examId = examScores.examId();

        try {

            // Build header
            List<String> headerParts = new ArrayList<>();
            headerParts.add("Name");
            headerParts.add("Username");
            headerParts.add("Email");
            headerParts.add("RegistrationNumber");
            headerParts.add("Submitted");

            // Add exercise group columns
            for (ExamScoresDTO.ExerciseGroupDTO exerciseGroup : examScores.exerciseGroups()) {
                String exerciseGroupTitle = Objects.toString(exerciseGroup.title(), "");
                headerParts.add(escapeCSV(exerciseGroupTitle + " Exercise"));
                headerParts.add(escapeCSV(exerciseGroupTitle + " Points"));
                headerParts.add(escapeCSV(exerciseGroupTitle + " Score"));
            }

            headerParts.add("Overall Points");
            headerParts.add("Overall Score");
            headerParts.add("Max Points");

            // Check for grading scale presence
            boolean hasGrade = examScores.studentResults().stream().anyMatch(sr -> sr.overallGrade() != null && !sr.overallGrade().isEmpty());
            boolean hasBonus = examScores.studentResults().stream().anyMatch(sr -> sr.gradeWithBonus() != null);
            boolean hasSecondCorrection = Boolean.TRUE.equals(examScores.hasSecondCorrectionAndStarted());

            if (hasGrade) {
                headerParts.add("Grade");
                headerParts.add("Passed");
            }

            if (hasSecondCorrection) {
                headerParts.add("First Correction Points");
                headerParts.add("First Correction Grade");
            }

            if (hasBonus) {
                headerParts.add("Bonus Source Points");
                headerParts.add("Bonus Grade");
                headerParts.add("Final Grade");
            }

            headerParts.add("Plagiarism Verdict");

            List<String> lines = new ArrayList<>();
            lines.add(String.join(",", headerParts));

            // Collect statistics data
            List<Double> allOverallPoints = new ArrayList<>();
            List<Double> submittedOverallPoints = new ArrayList<>();
            List<Double> passedOverallPoints = new ArrayList<>();
            List<Double> allOverallScores = new ArrayList<>();
            List<Double> submittedOverallScores = new ArrayList<>();
            List<Double> passedOverallScores = new ArrayList<>();
            var attemptMaxima = examScores.studentResults().stream().map(ExamScoresDTO.StudentResultDTO::maxPoints).filter(Objects::nonNull).distinct().toList();
            boolean useAttemptScores = !attemptMaxima.isEmpty();
            Map<Long, List<Double>> pointsByExerciseGroup = new HashMap<>();

            int submittedCount = 0;
            int passedCount = 0;

            // Build data rows for each student
            final var configuredPoints = examScores.maxPoints() != null ? String.valueOf(examScores.maxPoints()) : "";
            // A single maximum describes all real exams. Test attempts can have different automatic subtotals.
            var points = configuredPoints;
            if (useAttemptScores) {
                points = attemptMaxima.size() == 1 ? formatValue(attemptMaxima.getFirst(), course) : "";
            }
            for (ExamScoresDTO.StudentResultDTO studentResult : examScores.studentResults()) {
                List<String> rowParts = new ArrayList<>();
                rowParts.add(escapeCSV(studentResult.name()));
                rowParts.add(studentResult.login() != null ? studentResult.login() : "");
                rowParts.add(studentResult.email() != null ? studentResult.email() : "");
                rowParts.add(studentResult.registrationNumber() != null ? studentResult.registrationNumber() : "");
                rowParts.add(studentResult.submitted() != null ? String.valueOf(studentResult.submitted()) : "false");

                // Add exercise group columns
                for (ExamScoresDTO.ExerciseGroupDTO exerciseGroup : examScores.exerciseGroups()) {
                    ExamScoresDTO.ExerciseResultDTO exerciseResult = studentResult.exerciseGroupIdToExerciseResult() != null
                            ? studentResult.exerciseGroupIdToExerciseResult().get(exerciseGroup.id())
                            : null;

                    if (exerciseResult != null) {
                        rowParts.add(escapeCSV(exerciseResult.title()));
                        boolean ungradedPracticeExercise = studentResult.maxPoints() != null && exerciseResult.achievedPoints() == null;
                        if (ungradedPracticeExercise) {
                            rowParts.add("");
                            rowParts.add("");
                        }
                        else {
                            rowParts.add(formatValue(Objects.requireNonNullElse(exerciseResult.achievedPoints(), 0.0), course));
                            rowParts.add(formatValue(Objects.requireNonNullElse(exerciseResult.achievedScore(), 0.0), course));
                        }

                        // Collect for statistics
                        if (exerciseResult.achievedPoints() != null) {
                            pointsByExerciseGroup.computeIfAbsent(exerciseGroup.id(), _ -> new ArrayList<>()).add(exerciseResult.achievedPoints());
                        }
                    }
                    else {
                        rowParts.add("");
                        rowParts.add(formatValue(0.0, course));
                        rowParts.add(formatValue(0.0, course));
                        pointsByExerciseGroup.computeIfAbsent(exerciseGroup.id(), _ -> new ArrayList<>()).add(0.0);
                    }
                }

                double overallPoints = studentResult.overallPointsAchieved() != null ? studentResult.overallPointsAchieved() : 0.0;
                double overallScore = studentResult.overallScoreAchieved() != null ? studentResult.overallScoreAchieved() : 0.0;

                boolean unscoredAttempt = isUnscoredTestAttempt(studentResult);
                rowParts.add(unscoredAttempt ? "" : formatValue(overallPoints, course));
                rowParts.add(unscoredAttempt ? "" : formatValue(overallScore, course));
                rowParts.add(studentResult.maxPoints() != null ? formatValue(studentResult.maxPoints(), course) : configuredPoints);

                // Pending builds and manual-only attempts have no automatic aggregate yet.
                if (!unscoredAttempt) {
                    allOverallPoints.add(overallPoints);
                    allOverallScores.add(overallScore);
                }
                if (Boolean.TRUE.equals(studentResult.submitted())) {
                    submittedCount++;
                    if (!unscoredAttempt) {
                        submittedOverallPoints.add(overallPoints);
                        submittedOverallScores.add(overallScore);
                    }
                }
                if (Boolean.TRUE.equals(studentResult.hasPassed())) {
                    passedCount++;
                    if (!unscoredAttempt) {
                        passedOverallPoints.add(overallPoints);
                        passedOverallScores.add(overallScore);
                    }
                }

                if (hasGrade) {
                    rowParts.add(studentResult.overallGrade() != null ? escapeCSV(studentResult.overallGrade()) : "");
                    rowParts.add(!unscoredAttempt && studentResult.hasPassed() != null ? String.valueOf(studentResult.hasPassed()) : "");
                }

                if (hasSecondCorrection) {
                    rowParts.add(studentResult.overallPointsAchievedInFirstCorrection() != null ? formatValue(studentResult.overallPointsAchievedInFirstCorrection(), course) : "");
                    rowParts.add(studentResult.overallGradeInFirstCorrection() != null ? escapeCSV(studentResult.overallGradeInFirstCorrection()) : "");
                }

                if (hasBonus) {
                    if (studentResult.gradeWithBonus() != null) {
                        rowParts.add(studentResult.gradeWithBonus().studentPointsOfBonusSource() != null
                                ? formatValue(studentResult.gradeWithBonus().studentPointsOfBonusSource(), course)
                                : "");
                        rowParts.add(studentResult.gradeWithBonus().bonusGrade() != null ? escapeCSV(studentResult.gradeWithBonus().bonusGrade()) : "");
                        rowParts.add(studentResult.gradeWithBonus().finalGrade() != null ? escapeCSV(studentResult.gradeWithBonus().finalGrade()) : "");
                    }
                    else {
                        rowParts.add("");
                        rowParts.add("");
                        rowParts.add("");
                    }
                }

                rowParts.add(studentResult.mostSeverePlagiarismVerdict() != null ? studentResult.mostSeverePlagiarismVerdict().name() : "");

                lines.add(String.join(",", rowParts));
            }

            // Add statistics rows
            lines.add("");
            lines.add("---Statistics---");

            int totalStudents = examScores.studentResults().size();
            Integer maxPts = examScores.maxPoints();
            Double maxPointsDouble = maxPts != null ? maxPts.doubleValue() : null;

            // Counts
            lines.add("Registered," + totalStudents);
            lines.add("Submitted," + formatCountWithPercentage(submittedCount, totalStudents));
            if (hasGrade) {
                lines.add("Passed," + formatCountWithPercentage(passedCount, totalStudents));
            }

            // Prepare data for statistics rows
            List<Long> exerciseGroupIds = examScores.exerciseGroups().stream().map(ExamScoresDTO.ExerciseGroupDTO::id).toList();
            Map<Long, Double> maxPointsByGroup = examScores.exerciseGroups().stream()
                    .collect(Collectors.toMap(ExamScoresDTO.ExerciseGroupDTO::id, eg -> eg.maxPoints() != null ? eg.maxPoints() : 0.0));

            // Max row
            lines.add(String.join(",", createExamMaxRow(examScores, points, course)));

            // Average (All) row
            lines.add(String.join(",", createStatisticsRow("Average (All)", exerciseGroupIds, pointsByExerciseGroup, maxPointsByGroup, StatisticsUtil::calculateMean,
                    allOverallPoints, maxPointsDouble, useAttemptScores ? allOverallScores : null, course)));

            // Average (Submitted) row
            if (!submittedOverallPoints.isEmpty()) {
                lines.add(String.join(",", createSimpleOverallStatRow("Average (Submitted)", examScores.exerciseGroups().size() * 3, submittedOverallPoints, maxPointsDouble,
                        useAttemptScores ? submittedOverallScores : null, course)));
            }

            // Average (Passed) row
            if (!passedOverallPoints.isEmpty()) {
                lines.add(String.join(",", createSimpleOverallStatRow("Average (Passed)", examScores.exerciseGroups().size() * 3, passedOverallPoints, maxPointsDouble,
                        useAttemptScores ? passedOverallScores : null, course)));
            }

            // Median row
            lines.add(String.join(",", createStatisticsRow("Median", exerciseGroupIds, pointsByExerciseGroup, maxPointsByGroup, StatisticsUtil::calculateMedian, allOverallPoints,
                    maxPointsDouble, useAttemptScores ? allOverallScores : null, course)));

            // Standard deviation row
            lines.add(String.join(",", createStatisticsRow("Std Dev", exerciseGroupIds, pointsByExerciseGroup, maxPointsByGroup, StatisticsUtil::calculateStandardDeviation,
                    allOverallPoints, maxPointsDouble, useAttemptScores ? allOverallScores : null, course)));

            String sanitizedExamTitle = examScores.title() != null ? UNSAFE_TITLE_CHARACTER.matcher(examScores.title()).replaceAll("_") : "unnamed";
            Path outputFile = outputDir.resolve("exam-scores-" + examId + "-" + sanitizedExamTitle + ".csv");
            exportedFiles.add(writeLinesToFile(lines, outputFile));

            // Export grade distribution for this exam
            exportExamGradeDistribution(examId, examScores, outputDir, errors).ifPresent(exportedFiles::add);
        }
        catch (Exception e) {
            String message = "Failed to export exam scores for exam " + examId;
            log.error(message, e);
            errors.add(message);
        }

        return exportedFiles;
    }

    /**
     * Creates the "Max" statistics row for the exam scores export.
     *
     * @param examScores the exam scores data
     * @param points     the max points string
     * @param course     the course for rounding precision
     * @return list of strings representing the max row
     */
    private List<String> createExamMaxRow(ExamScoresDTO examScores, String points, Course course) {
        List<String> maxRow = new ArrayList<>();
        maxRow.add("Max");
        maxRow.addAll(Collections.nCopies(4, ""));
        for (ExamScoresDTO.ExerciseGroupDTO exerciseGroup : examScores.exerciseGroups()) {
            maxRow.add("");
            maxRow.add(exerciseGroup.maxPoints() != null ? formatValue(exerciseGroup.maxPoints(), course) : "");
            maxRow.add(formatValue(100.0, course));
        }
        maxRow.add(points);
        maxRow.add(formatValue(100.0, course));
        maxRow.add("");
        return maxRow;
    }

    /**
     * Creates a simple statistics row that only shows overall statistics (used for subset averages like Submitted/Passed).
     *
     * @param label                   the row label
     * @param exerciseGroupEmptyCells number of empty cells for exercise group columns (3 per group)
     * @param overallPoints           list of overall points for the subset
     * @param maxPoints               max points for score calculation
     * @param overallScores           authoritative per-attempt percentages, or null for the real-exam calculation
     * @param course                  the course for rounding precision
     * @return the formatted row
     */
    private List<String> createSimpleOverallStatRow(String label, int exerciseGroupEmptyCells, List<Double> overallPoints, Double maxPoints, List<Double> overallScores,
            Course course) {
        List<String> row = new ArrayList<>();
        row.add(label);
        row.addAll(Collections.nCopies(4, ""));
        row.addAll(Collections.nCopies(exerciseGroupEmptyCells, ""));
        double avgPoints = StatisticsUtil.calculateMean(overallPoints);
        row.add(formatValue(avgPoints, course));
        if (overallScores != null) {
            row.add(overallScores.isEmpty() ? "" : formatValue(StatisticsUtil.calculateMean(overallScores), course));
        }
        else if (maxPoints != null && maxPoints > 0) {
            row.add(formatValue(avgPoints / maxPoints * 100.0, course));
        }
        row.add("");
        return row;
    }

    private Optional<Path> exportCourseGradeDistribution(CourseScoreData data, GradingScale gradingScale, Path outputDir, List<String> errors) {
        Course course = data.course();
        try {
            var exercises = data.exercises();
            double maxPoints = exercises.stream().mapToDouble(CourseScoreColumnDTO::maxPoints).sum();

            // Calculate overall scores
            List<Double> overallScores = new ArrayList<>();
            for (var studentScores : data.scores().values()) {
                double totalPoints = 0.0;
                for (CourseScoreColumnDTO exercise : exercises) {
                    Double score = studentScores.get(exercise.id());
                    if (score != null) {
                        totalPoints += roundScoreSpecifiedByCourseSettings(score * 0.01 * exercise.maxPoints(), course);
                    }
                }
                double overallScore = maxPoints > 0 ? roundScoreSpecifiedByCourseSettings(totalPoints / maxPoints * 100.0, course) : 0.0;
                overallScores.add(overallScore);
            }

            List<String> lines = new ArrayList<>();
            lines.add("Type,Value,LowerBound,UpperBound,IsPassingGrade,StudentCount,Percentage");

            // Count students per grade and write distribution
            int totalStudents = overallScores.size();
            Map<String, Integer> gradeCountMap = countStudentsPerGrade(gradingScale, overallScores);
            writeGradeDistributionRows(lines, gradingScale, gradeCountMap, totalStudents);

            // Score interval distribution
            writeIntervalDistributionRows(lines, overallScores, totalStudents);

            Path outputFile = outputDir.resolve("course-grade-distribution.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export course grade distribution for course " + course.getId();
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /** A non-null maximum identifies a test attempt, whose missing automatic score must not become a zero-valued result. */
    private static boolean isUnscoredTestAttempt(ExamScoresDTO.StudentResultDTO result) {
        return result.maxPoints() != null && (result.maxPoints() <= 0 || result.overallScoreAchieved() == null);
    }

    /**
     * Exports grade distribution for an exam.
     * Includes both grade step distribution (if grading scale exists) and score interval distribution.
     *
     * @param examId     the exam ID
     * @param examScores the pre-calculated exam scores DTO
     * @param outputDir  the directory to write to
     * @param errors     list to collect errors
     * @return path to the exported file, or empty if no grading scale exists
     */
    private Optional<Path> exportExamGradeDistribution(Long examId, ExamScoresDTO examScores, Path outputDir, List<String> errors) {
        try {
            Optional<GradingScale> gradingScaleOpt = gradingScaleRepository.findByExamId(examId);
            if (gradingScaleOpt.isEmpty()) {
                log.info("No grading scale found for exam {}, skipping grade distribution export", examId);
                return Optional.empty();
            }

            GradingScale gradingScale = gradingScaleOpt.get();

            // Match the main CSV: a pending build or manual-only attempt has no automatic score or grade to distribute.
            var scoredResults = examScores.studentResults().stream().filter(result -> !isUnscoredTestAttempt(result)).toList();
            List<Double> overallScores = scoredResults.stream().map(result -> result.overallScoreAchieved() != null ? result.overallScoreAchieved() : 0.0).toList();

            if (overallScores.isEmpty()) {
                return Optional.empty();
            }

            List<String> lines = new ArrayList<>();
            lines.add("Type,Value,LowerBound,UpperBound,IsPassingGrade,StudentCount,Percentage");

            // Count students per grade using the grade from the DTO (more accurate than recalculating)
            Map<String, Integer> gradeCountMap = new LinkedHashMap<>();
            gradingScale.getGradeSteps().forEach(step -> gradeCountMap.put(step.getGradeName(), 0));
            for (ExamScoresDTO.StudentResultDTO studentResult : scoredResults) {
                if (studentResult.overallGrade() != null && !studentResult.overallGrade().isEmpty()) {
                    gradeCountMap.merge(studentResult.overallGrade(), 1, Integer::sum);
                }
            }

            int totalStudents = overallScores.size();
            writeGradeDistributionRows(lines, gradingScale, gradeCountMap, totalStudents);

            // Score interval distribution
            writeIntervalDistributionRows(lines, overallScores, totalStudents);

            String sanitizedExamTitle = UNSAFE_TITLE_CHARACTER.matcher(examScores.title()).replaceAll("_");
            Path outputFile = outputDir.resolve("exam-" + examId + "-" + sanitizedExamTitle + "-grade-distribution.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export exam grade distribution for exam " + examId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    /**
     * Exports tutorial group registrations for the course.
     *
     * @param courseId  the course ID
     * @param outputDir the directory to write to
     * @param errors    list to collect errors
     * @return path to the exported file
     */
    private Optional<Path> exportTutorialGroupRegistrations(long courseId, Path outputDir, List<String> errors) {
        if (tutorialGroupApi.isEmpty()) {
            return Optional.empty();
        }

        try {
            var registrations = tutorialGroupApi.get().findRegistrationsForCourseExport(courseId);

            if (registrations.isEmpty()) {
                log.info("No tutorial group registrations found for course {}", courseId);
                return Optional.empty();
            }

            List<String> lines = new ArrayList<>();
            lines.add("TutorialGroupId,TutorialGroupTitle,StudentLogin,StudentName,RegistrationType");

            for (var registration : registrations) {
                String name = User.displayName(registration.firstName(), registration.lastName(), registration.login());
                lines.add(String.join(",", Objects.toString(registration.groupId(), ""), escapeCSV(registration.groupTitle()), Objects.toString(registration.login(), ""),
                        escapeCSV(name), registration.type() == null ? "" : registration.type().name()));
            }

            Path outputFile = outputDir.resolve("tutorial-group-registrations.csv");
            return Optional.of(writeLinesToFile(lines, outputFile));
        }
        catch (Exception e) {
            String message = "Failed to export tutorial group registrations for course " + courseId;
            log.error(message, e);
            errors.add(message);
            return Optional.empty();
        }
    }

    private Submission getLatestSubmission(Participation participation) {
        if (participation.getSubmissions() == null || participation.getSubmissions().isEmpty()) {
            return null;
        }
        return participation.getSubmissions().stream().filter(Objects::nonNull)
                .max(Comparator.comparing(Submission::getSubmissionDate, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
    }

    private Result getLatestResult(Submission submission) {
        if (submission.getResults() == null || submission.getResults().isEmpty()) {
            return null;
        }
        return submission.getResults().stream().filter(Objects::nonNull).max(Comparator.comparing(Result::getCompletionDate, Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
    }

    private String formatFeedbacks(Collection<Feedback> feedbacks) {
        // Sort by id (insertion order under IDENTITY) so the exported CSV is deterministic regardless of
        // the underlying Set iteration order.
        return feedbacks.stream().sorted(Comparator.comparing(Feedback::getId, Comparator.nullsLast(Comparator.naturalOrder()))).map(f -> {
            String text = f.getDetailText() != null ? f.getDetailText() : (f.getText() != null ? f.getText() : "");
            String credits = f.getCredits() != null ? " (" + f.getCredits() + " pts)" : "";
            return text + credits;
        }).collect(Collectors.joining(" | "));
    }

    private String escapeCSV(String value) {
        if (value == null) {
            return "";
        }
        // Escape quotes and wrap in quotes if contains comma, quote, or newline
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    /**
     * Formats a double value as a string with the number of decimal places specified by the course's accuracy setting.
     *
     * @param value  the value to format
     * @param course the course that specifies the accuracy
     * @return the formatted value as a string
     */
    private String formatValue(double value, Course course) {
        return String.valueOf(roundScoreSpecifiedByCourseSettings(value, course));
    }

    private Path writeLinesToFile(List<String> lines, Path outputFile) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(outputFile, StandardCharsets.UTF_8)) {
            for (String line : lines) {
                writer.write(line);
                writer.write(System.lineSeparator());
            }
        }
        return outputFile;
    }

    // ==================== Helper Methods for Statistics and Distribution ====================

    /**
     * Creates a statistics row with a label and values computed by applying a function to grouped data.
     *
     * @param label             the row label (e.g., "Average", "Median")
     * @param groups            the list of group identifiers (exercise IDs or exercise group IDs)
     * @param pointsByGroup     map of group ID to list of points
     * @param maxPointsByGroup  map of group ID to max points for score calculation
     * @param statisticFunction function to calculate the statistic (mean, median, stddev)
     * @param overallPoints     list of overall points for the summary columns
     * @param maxPoints         max points for overall score calculation (null to skip)
     * @param overallScores     authoritative per-attempt percentages, or null for the real-exam calculation
     * @param course            the course for rounding precision
     * @return the formatted statistics row
     */
    private List<String> createStatisticsRow(String label, List<Long> groups, Map<Long, List<Double>> pointsByGroup, Map<Long, Double> maxPointsByGroup,
            ToDoubleFunction<List<Double>> statisticFunction, List<Double> overallPoints, Double maxPoints, List<Double> overallScores, Course course) {
        List<String> row = new ArrayList<>();
        row.add(label);
        row.addAll(Collections.nCopies(4, ""));

        for (Long groupId : groups) {
            List<Double> groupPoints = pointsByGroup.getOrDefault(groupId, List.of());
            double statValue = statisticFunction.applyAsDouble(groupPoints);
            row.add(""); // Empty for exercise name column in exam export
            row.add(formatValue(statValue, course));
            Double groupMax = maxPointsByGroup.get(groupId);
            double scoreValue = groupMax != null && groupMax > 0 ? statValue / groupMax * 100.0 : 0.0;
            row.add(formatValue(scoreValue, course));
        }

        // Overall statistics
        double overallStat = statisticFunction.applyAsDouble(overallPoints);
        row.add(overallScores != null && overallPoints.isEmpty() ? "" : formatValue(overallStat, course));
        if (overallScores != null) {
            row.add(overallScores.isEmpty() ? "" : formatValue(statisticFunction.applyAsDouble(overallScores), course));
        }
        else if (maxPoints != null && maxPoints > 0) {
            row.add(formatValue(overallStat / maxPoints * 100.0, course));
        }
        row.addAll(Collections.nCopies(1, ""));

        return row;
    }

    /**
     * Writes grade distribution rows to the lines list.
     *
     * @param lines         the list of CSV lines to append to
     * @param gradingScale  the grading scale containing grade steps
     * @param gradeCountMap map of grade name to student count
     * @param totalStudents total number of students for percentage calculation
     */
    private void writeGradeDistributionRows(List<String> lines, GradingScale gradingScale, Map<String, Integer> gradeCountMap, int totalStudents) {
        Map<String, GradeStep> gradeStepMap = gradingScale.getGradeSteps().stream()
                .collect(Collectors.toMap(GradeStep::getGradeName, step -> step, (a, _) -> a, LinkedHashMap::new));

        // Sort by lower bound percentage (descending)
        List<String> sortedGrades = gradingScale.getGradeSteps().stream().sorted(Comparator.comparing(GradeStep::getLowerBoundPercentage).reversed()).map(GradeStep::getGradeName)
                .toList();

        for (String gradeName : sortedGrades) {
            GradeStep step = gradeStepMap.get(gradeName);
            int count = gradeCountMap.getOrDefault(gradeName, 0);
            double percentage = totalStudents > 0 ? (double) count / totalStudents * 100.0 : 0.0;
            lines.add(String.join(",", "GRADE", escapeCSV(gradeName), String.valueOf(step.getLowerBoundPercentage()), String.valueOf(step.getUpperBoundPercentage()),
                    String.valueOf(step.getIsPassingGrade()), String.valueOf(count), String.format(Locale.ROOT, "%.1f", percentage)));
        }
    }

    /**
     * Writes score interval distribution rows (0-10%, 10-20%, ..., 90-100%) to the lines list.
     *
     * @param lines         the list of CSV lines to append to
     * @param overallScores list of overall score percentages
     * @param totalStudents total number of students for percentage calculation
     */
    private void writeIntervalDistributionRows(List<String> lines, List<Double> overallScores, int totalStudents) {
        lines.add("");
        int[] intervalCounts = new int[10];
        for (Double score : overallScores) {
            int interval = Math.min(Math.max((int) (score / 10), 0), 9);
            intervalCounts[interval]++;
        }

        for (int i = 0; i < 10; i++) {
            int lowerBound = i * 10;
            int upperBound = (i + 1) * 10;
            String intervalName = lowerBound + "-" + upperBound + "%";
            double percentage = totalStudents > 0 ? (double) intervalCounts[i] / totalStudents * 100.0 : 0.0;
            lines.add(String.join(",", "INTERVAL", intervalName, String.valueOf(lowerBound), String.valueOf(upperBound), "", String.valueOf(intervalCounts[i]),
                    String.format(Locale.ROOT, "%.1f", percentage)));
        }
    }

    /**
     * Counts students per grade step based on their overall scores.
     *
     * @param gradingScale  the grading scale to match against
     * @param overallScores list of overall score percentages
     * @return map of grade name to student count
     */
    private Map<String, Integer> countStudentsPerGrade(GradingScale gradingScale, List<Double> overallScores) {
        Map<String, Integer> gradeCountMap = new LinkedHashMap<>();

        // Initialize all grades with 0
        gradingScale.getGradeSteps().forEach(step -> gradeCountMap.put(step.getGradeName(), 0));

        // Count students per grade
        for (Double score : overallScores) {
            try {
                GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(score, gradingScale);
                gradeCountMap.merge(gradeStep.getGradeName(), 1, Integer::sum);
            }
            catch (Exception e) {
                // Score doesn't match any grade step - skip
            }
        }

        return gradeCountMap;
    }

    /**
     * Formats a count with percentage for display.
     *
     * @param count the count value
     * @param total the total for percentage calculation
     * @return formatted string like "42 (84.0%)"
     */
    private String formatCountWithPercentage(int count, int total) {
        String percentage = total > 0 ? String.format(Locale.ROOT, "%.1f", (double) count / total * 100.0) : "0.0";
        return count + " (" + percentage + "%)";
    }

    /**
     * Creates the "Max" statistics row for course scores export.
     *
     * @param exercises             list of exercises
     * @param maxPoints             total max points
     * @param hasPresentationPoints whether presentation points are configured
     * @param course                the course for presentation score
     * @param hasGradingScale       whether a grading scale exists
     * @return the formatted max row
     */
    private List<String> createCourseMaxRow(List<CourseScoreColumnDTO> exercises, double maxPoints, boolean hasPresentationPoints, Course course, boolean hasGradingScale) {
        List<String> maxRow = new ArrayList<>();
        maxRow.add("Max");
        maxRow.addAll(Collections.nCopies(3, ""));
        for (CourseScoreColumnDTO exercise : exercises) {
            maxRow.add(formatValue(exercise.maxPoints(), course));
            maxRow.add(formatValue(100.0, course));
        }
        if (hasPresentationPoints) {
            maxRow.add(formatValue(course.getPresentationScore(), course));
        }
        maxRow.add(formatValue(maxPoints, course));
        maxRow.add(formatValue(100.0, course));
        maxRow.add(formatValue(maxPoints, course));
        if (hasGradingScale) {
            maxRow.addAll(Collections.nCopies(2, ""));
        }
        return maxRow;
    }

    /**
     * Creates a statistics row for course scores export.
     *
     * @param label                 the row label (e.g., "Average", "Median")
     * @param exercises             list of exercises
     * @param pointsByExercise      map of exercise ID to list of points
     * @param maxPointsByExercise   map of exercise ID to max points
     * @param statisticFunction     function to calculate the statistic
     * @param hasPresentationPoints whether presentation points are configured
     * @param allOverallPoints      list of all overall points
     * @param allOverallScores      list of all overall scores
     * @param suffixEmptyCells      number of empty cells to append
     * @param course                the course for rounding precision
     * @return the formatted statistics row
     */
    private List<String> createCourseStatisticsRow(String label, List<CourseScoreColumnDTO> exercises, Map<Long, List<Double>> pointsByExercise,
            Map<Long, Double> maxPointsByExercise, Function<List<Double>, Double> statisticFunction, boolean hasPresentationPoints, List<Double> allOverallPoints,
            List<Double> allOverallScores, int suffixEmptyCells, Course course) {
        List<String> row = new ArrayList<>();
        row.add(label);
        row.addAll(Collections.nCopies(3, ""));

        for (CourseScoreColumnDTO exercise : exercises) {
            List<Double> exercisePointsList = pointsByExercise.getOrDefault(exercise.id(), List.of());
            double statPoints = statisticFunction.apply(exercisePointsList);
            Double exerciseMax = maxPointsByExercise.get(exercise.id());
            double statScore = exerciseMax != null && exerciseMax > 0 ? statPoints / exerciseMax * 100.0 : 0.0;
            row.add(formatValue(statPoints, course));
            row.add(formatValue(statScore, course));
        }

        if (hasPresentationPoints) {
            row.add("");
        }

        row.add(formatValue(statisticFunction.apply(allOverallPoints), course));
        row.add(formatValue(statisticFunction.apply(allOverallScores), course));
        row.add("");

        row.addAll(Collections.nCopies(suffixEmptyCells, ""));

        return row;
    }
}

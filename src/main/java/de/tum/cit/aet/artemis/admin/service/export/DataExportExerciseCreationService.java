package de.tum.cit.aet.artemis.admin.service.export;

import static de.tum.cit.aet.artemis.admin.service.export.DataExportQuizExerciseCreationService.TXT_FILE_EXTENSION;
import static de.tum.cit.aet.artemis.admin.service.export.DataExportUtil.createDirectoryIfNotExistent;
import static de.tum.cit.aet.artemis.admin.service.export.DataExportUtil.retrieveCourseDirPath;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundToNDecimalPlaces;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.core.dto.RepositoryExportOptionsDTO;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.localvc.service.GitRepositoryExportService.RepositoryExportContent;
import de.tum.cit.aet.artemis.modeling.api.ModelingApollonApi;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismCaseApi;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.dto.StudentRepositoryExportDTO;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseExportService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * A service to create the data export for exercise participations of the user.
 * It is responsible for creating the export for programming exercises and modeling, text, and file upload exercises.
 * For quiz exercises it delegates the creation of the export to {@link DataExportQuizExerciseCreationService}.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class DataExportExerciseCreationService {

    private static final String PDF_FILE_EXTENSION = ".pdf";

    private static final String EXERCISE_PREFIX = "exercise_";

    static final String CSV_FILE_EXTENSION = ".csv";

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    private static final Logger log = LoggerFactory.getLogger(DataExportExerciseCreationService.class);

    private final ProgrammingExerciseExportService programmingExerciseExportService;

    private final DataExportQuizExerciseCreationService dataExportQuizExerciseCreationService;

    private final Optional<PlagiarismCaseApi> plagiarismCaseApi;

    // we define the field as optional to allow the application to start even if the apollon profile is not active
    private final Optional<ModelingApollonApi> modelingApollonApi;

    private final ComplaintRepository complaintRepository;

    private final ExerciseRepository exerciseRepository;

    private final ResultService resultService;

    private final AuthorizationCheckService authCheckService;

    public DataExportExerciseCreationService(ProgrammingExerciseExportService programmingExerciseExportService,
            DataExportQuizExerciseCreationService dataExportQuizExerciseCreationService, Optional<PlagiarismCaseApi> plagiarismCaseApi,
            Optional<ModelingApollonApi> modelingApollonApi, ComplaintRepository complaintRepository, ExerciseRepository exerciseRepository, ResultService resultService,
            AuthorizationCheckService authCheckService, ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        this.programmingExerciseExportService = programmingExerciseExportService;
        this.dataExportQuizExerciseCreationService = dataExportQuizExerciseCreationService;
        this.plagiarismCaseApi = plagiarismCaseApi;
        this.modelingApollonApi = modelingApollonApi;
        this.complaintRepository = complaintRepository;
        this.exerciseRepository = exerciseRepository;
        this.resultService = resultService;
        this.authCheckService = authCheckService;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * Creates the export for all exercises the user participated in.
     *
     * @param workingDirectory the directory the export should be created in
     * @param user             the user for which the export should be created
     * @throws IOException if an error occurs while accessing the file system
     */
    public void createExercisesExport(Path workingDirectory, User user) throws IOException {
        // retrieve all exercises as we cannot retrieve the exercises by course because a user might have participated in a course they are no longer a member of (they have
        // unenrolled)
        var allExerciseParticipations = exerciseRepository.getAllExercisesUserParticipatedInWithEagerParticipationsSubmissionsResultsFeedbacksTestCasesByUserId(user.getId());
        var exerciseParticipationsPerCourse = allExerciseParticipations.stream().collect(Collectors.groupingBy(Exercise::getCourseViaExerciseGroupOrCourseMember));
        for (var entry : exerciseParticipationsPerCourse.entrySet()) {
            var course = entry.getKey();
            Path courseDir = retrieveCourseDirPath(workingDirectory, course);
            var exercises = entry.getValue();
            Path exercisesDir = courseDir.resolve("exercises");
            if (!exercises.isEmpty()) {
                createDirectoryIfNotExistent(exercisesDir);
            }
            for (var exercise : exercises) {
                if (exercise instanceof ProgrammingExercise programmingExercise) {
                    createProgrammingExerciseExport(programmingExercise, exercisesDir, user);
                }
                else {
                    createNonProgrammingExerciseExport(exercise, exercisesDir, user);
                }
            }
        }
    }

    /**
     * Creates an export for a given programming exercise.
     * <p>
     * Includes submission information, the repository from the VCS and potential plagiarism cases.
     *
     * @param programmingExercise the programming exercise for which the export should be created
     * @param exercisesDir        the directory where all exercises of a course should be stored
     * @param user                the user for which the export should be created
     * @throws IOException if an error occurs while accessing the file system
     */
    public void createProgrammingExerciseExport(ProgrammingExercise programmingExercise, Path exercisesDir, User user) throws IOException {
        Path exerciseDir = exercisesDir.resolve(EXERCISE_PREFIX + programmingExercise.getSanitizedExerciseTitle());
        if (!Files.exists(exerciseDir)) {
            Files.createDirectory(exerciseDir);
        }
        createSubmissionsResultsExport(programmingExercise, exerciseDir, user);
        RepositoryExportOptionsDTO repositoryExportOptions = new RepositoryExportOptionsDTO();
        var listOfProgrammingExerciseParticipations = programmingExercise.getStudentParticipations().stream()
                .filter(studentParticipation -> studentParticipation instanceof ProgrammingExerciseStudentParticipation)
                .map(studentParticipation -> StudentRepositoryExportDTO.of((ProgrammingExerciseStudentParticipation) studentParticipation)).toList();

        // NOTE: repositoryExportOptions.filterLateSubmissions must be false here because we do not want to filter any submissions for the data export.
        // The export asks for the history: a data export is the student's own copy of their work, so their commits belong in it.
        List<String> repositoryExportErrors = Collections.synchronizedList(new ArrayList<>());
        programmingExerciseExportService.exportStudentRepositories(programmingExercise, listOfProgrammingExerciseParticipations, Map.of(), exerciseDir, repositoryExportErrors,
                repositoryExportOptions, RepositoryExportContent.WITH_HISTORY);
        reportMissingRepositories(programmingExercise, exerciseDir, repositoryExportErrors);

        createPlagiarismCaseInfoExport(programmingExercise, exerciseDir, user.getId());
    }

    /**
     * Records the repositories that could not be exported, next to the exercise they belong to.
     * <p>
     * {@code exportStudentRepositories} reports a repository it could not export by adding to the list it is handed
     * and carrying on with the others, which is the right behaviour: one unreachable repository should not cost the
     * student the rest of their data. What must not happen is what happened before, where the list was a throwaway
     * that nobody read: the export then looked complete while the student's own code was missing from it, and neither
     * they nor an administrator had any way of telling. The course archive already writes its failures into the
     * archive for the same reason, as {@code exportErrors.txt}.
     *
     * @param programmingExercise    the exercise being exported
     * @param exerciseDir            the directory holding that exercise
     * @param repositoryExportErrors what {@code exportStudentRepositories} could not export, empty when all of it worked
     * @throws IOException if the note cannot be written
     */
    private void reportMissingRepositories(ProgrammingExercise programmingExercise, Path exerciseDir, List<String> repositoryExportErrors) throws IOException {
        if (repositoryExportErrors.isEmpty()) {
            return;
        }

        log.error("Data export for programming exercise {} ('{}') is missing {} repository/repositories: {}", programmingExercise.getId(), programmingExercise.getTitle(),
                repositoryExportErrors.size(), String.join(" | ", repositoryExportErrors));

        List<String> note = new ArrayList<>();
        note.add("# Repositories missing from this export");
        note.add("");
        note.add("Your submitted code for this exercise could not be added to the export. The rest of your data for it,");
        note.add("such as your submissions and results, is present.");
        note.add("");
        note.add("Please request a new export. If it is missing again, contact your instructor or an administrator and");
        note.add("include this file, which records what went wrong:");
        note.add("");
        note.addAll(repositoryExportErrors.stream().map(error -> "* " + error).toList());
        FileUtils.writeLines(exerciseDir.resolve("REPOSITORIES_MISSING.md").toFile(), StandardCharsets.UTF_8.name(), note);
    }

    /**
     * Creates an export for a text, modeling, file upload or quiz exercise. Includes submission information and potential plagiarism cases.
     *
     * @param exercise  the exercise for which the export should be created
     * @param courseDir the directory that is used for the course the exercise belongs to
     * @param user      the user for which the export should be created
     * @throws IOException if an error occurs while accessing the file system
     */
    public void createNonProgrammingExerciseExport(Exercise exercise, Path courseDir, User user) throws IOException {
        Path exercisePath = courseDir.resolve(EXERCISE_PREFIX + exercise.getSanitizedExerciseTitle());
        if (!Files.exists(exercisePath)) {
            Files.createDirectory(exercisePath);
        }
        createSubmissionsResultsExport(exercise, exercisePath, user);
        createPlagiarismCaseInfoExport(exercise, exercisePath, user.getId());
    }

    /**
     * Creates the export for the submission of the user to the given exercise.
     * <p>
     * Includes the submission information and the submission content and the results if the results are
     * published.
     * For quiz exercises it delegates the creation of the export to {@link DataExportQuizExerciseCreationService}.
     *
     * @param exercise    the exercise for which the export should be created
     * @param exerciseDir the directory in which the export should be created
     * @param user        the user for which the export should be created
     */
    private void createSubmissionsResultsExport(Exercise exercise, Path exerciseDir, User user) throws IOException {
        // quizzes do not have an assessment due date, so we need to check if they have ended according to their due date
        boolean isInstructor = authCheckService.isAtLeastInstructorForExercise(exercise, user);
        boolean includeResults = (exercise.isExamExercise() && exercise.getExam().resultsPublished())
                || (exercise.isCourseExercise() && ExerciseDateService.isAfterAssessmentDueDate(exercise) && !(exercise instanceof QuizExercise))
                || (exercise.isCourseExercise() && exercise instanceof QuizExercise quizExercise && quizExercise.isQuizEnded()) || isInstructor;
        // loaded for all exported results at once - for programming exercises these are two grouped queries instead of two per result
        var allResults = exercise.getStudentParticipations().stream().flatMap(participation -> participation.getSubmissions().stream())
                .flatMap(submission -> submission.getResults().stream()).filter(Objects::nonNull).toList();
        Map<Long, List<FeedbackItemDTO>> feedbackByResultId = programmingFeedbackSynthesizerService.loadFeedbackItems(allResults);
        for (var participation : exercise.getStudentParticipations()) {
            for (var submission : participation.getSubmissions()) {
                createSubmissionCsvFile(submission, exerciseDir);
                if (submission instanceof FileUploadSubmission fileUploadSubmission) {
                    copyFileUploadSubmissionFile(exercise.getId(), exerciseDir, fileUploadSubmission);
                }
                else if (submission instanceof TextSubmission textSubmission) {
                    storeTextSubmissionContent(textSubmission, exerciseDir);
                }
                else if (submission instanceof ModelingSubmission modelingSubmission) {
                    storeModelingSubmissionContent(modelingSubmission, exerciseDir);
                }
                else if (submission instanceof QuizSubmission) {
                    dataExportQuizExerciseCreationService.createQuizAnswersExport((QuizExercise) exercise, participation, exerciseDir, includeResults);
                }
                // for a programming exercise, we want to include the results that are visible before the assessment due date; the results of a real exam follow their release date
                boolean programmingResultsVisibleEarly = exercise instanceof ProgrammingExercise && (exercise.isCourseExercise() || !exercise.getExam().getExamMode().isReal());
                if (includeResults || programmingResultsVisibleEarly) {
                    boolean programmingExerciseBeforeAssessmentDueDate = exercise instanceof ProgrammingExercise && !ExerciseDateService.isAfterAssessmentDueDate(exercise);
                    createResultsAndComplaintFiles(submission, feedbackByResultId, exerciseDir, user, programmingExerciseBeforeAssessmentDueDate, isInstructor);
                }
            }
        }
    }

    /**
     * Stores the modeling submission as pdf if the apollon profile is active and the apollon conversion service works, otherwise stores it as json file.
     *
     * @param modelingSubmission the modeling submission for which the content should be stored
     * @param outputDir          the directory in which the content should be stored
     * @throws IOException if the file cannot be written
     */
    private void storeModelingSubmissionContent(ModelingSubmission modelingSubmission, Path outputDir) throws IOException {
        if (modelingSubmission.getModel() == null) {
            log.warn("Cannot include modeling submission content in data export because content is null for submission with id: {}", modelingSubmission.getId());
            return;
        }
        var fileName = "submission_" + modelingSubmission.getId();
        if (modelingApollonApi.isEmpty()) {
            log.warn("Cannot include modeling submission content in data export as pdf because apollon profile is not active. Going to include the json file");
            addModelJsonWithExplanationHowToView(modelingSubmission.getModel(), outputDir, fileName);
            return;
        }

        try (var modelAsPdf = modelingApollonApi.get().convertModel(modelingSubmission.getModel())) {
            FileUtils.writeByteArrayToFile(outputDir.resolve(fileName + PDF_FILE_EXTENSION).toFile(), modelAsPdf.readAllBytes());
        }
        catch (Exception e) {
            log.warn("Failed to include the model as pdf, going to include it as plain JSON file.", e);
            addModelJsonWithExplanationHowToView(modelingSubmission.getModel(), outputDir, fileName);
        }
    }

    /**
     * Stores the given model as json file and adds a markdown file with an explanation how to view the model.
     * <p>
     * Used if the Apollon Conversion Service is not available or an error occurs while using it.
     *
     * @param model     the model belonging to the submission as JSON string
     * @param outputDir the directory in which the content should be stored
     * @param fileName  the file name of the JSON file
     * @throws IOException if the file cannot be written
     */
    private void addModelJsonWithExplanationHowToView(String model, Path outputDir, String fileName) throws IOException {
        FileUtils.writeStringToFile(outputDir.resolve(fileName + ".md").toFile(), model, StandardCharsets.UTF_8);
        String explanation = """
                You can view your model if you go to [Apollon Modeling Editor](https://www.apollon.ase.in.tum.de) and click on File --> Import and select the .json file.
                """;
        FileUtils.writeStringToFile(outputDir.resolve("view_model.md").toFile(), explanation, StandardCharsets.UTF_8);
    }

    /**
     * Stores the text submission content as txt file.
     *
     * @param textSubmission the text submission for which the content should be stored
     * @param outputDir      the directory in which the content should be stored
     * @throws IOException if the file cannot be written
     */
    private void storeTextSubmissionContent(TextSubmission textSubmission, Path outputDir) throws IOException {
        // text can be null which leads to an exception
        if (textSubmission.getText() != null) {
            FileUtils.writeStringToFile(outputDir.resolve("text_exercise_submission_" + textSubmission.getId() + "_text.txt").toFile(), textSubmission.getText(),
                    StandardCharsets.UTF_8);
        }
        else {
            log.warn("Cannot include text submission content in data export because content is null for submission with id: {}", textSubmission.getId());
        }
    }

    /**
     * Creates a txt file containing the results with the score, the number of passed test cases if it is a programming exercise
     * and the feedbacks (both manual and automatic).
     *
     * @param submission                                 the submission for which the results should be stored
     * @param feedbackByResultId                         all feedback items of the results
     * @param outputDir                                  the directory in which the results should be stored
     * @param user                                       the user for which the export should be created
     * @param programmingExerciseBeforeAssessmentDueDate whether the programming exercise is before the assessment due date
     * @param isInstructor                               whether the user is an instructor in the course the exercise belongs to
     * @throws IOException if the file cannot be written
     */
    private void createResultsAndComplaintFiles(Submission submission, Map<Long, List<FeedbackItemDTO>> feedbackByResultId, Path outputDir, User user,
            boolean programmingExerciseBeforeAssessmentDueDate, boolean isInstructor) throws IOException {
        StringBuilder resultScoreAndFeedbacks = new StringBuilder();
        for (var result : submission.getResults()) {
            if (result != null) {
                // Do not include the results if the assessment due date is in the future and the assessment is not automatic and the user is not an instructor
                // We only consider programming exercises here because for other exercises this method is not called if the assessment due date is in the future
                if (programmingExerciseBeforeAssessmentDueDate && result.getAssessmentType() != AssessmentType.AUTOMATIC && !isInstructor) {
                    continue;
                }
                var visibleFeedback = resultService.filterSensitiveInformation(submission.getParticipation(), List.of(result), feedbackByResultId, user);
                var score = result.getScore();
                if (score != null) {
                    resultScoreAndFeedbacks.append("Score of submission: ").append(score).append("%").append(" ")
                            .append(roundToNDecimalPlaces(score * submission.getParticipation().getExercise().getMaxPoints() / 100, 2)).append(" Points").append("\n");
                }
                if (submission instanceof ProgrammingSubmission && result.getPassedTestCaseCount() != null && result.getTestCaseCount() != null && result.getTestCaseCount() > 0) {
                    resultScoreAndFeedbacks.append("Passed test cases: ").append(result.getPassedTestCaseCount()).append("/").append(result.getTestCaseCount()).append("\n");
                }
                if (submission instanceof ProgrammingSubmission programmingSubmission && programmingSubmission.isBuildFailed()) {
                    resultScoreAndFeedbacks.append("Build failed").append("\n");
                }
                for (var feedback : visibleFeedback.feedbackByResultId().getOrDefault(result.getId(), List.of())) {
                    resultScoreAndFeedbacks.append("- Feedback: ");

                    // manual feedback has no test case, and the name of a test case is missing if it was filtered out above
                    if (feedback.testCase() != null && feedback.testCase().testName() != null) {
                        resultScoreAndFeedbacks.append(feedback.testCase().testName()).append("\t");
                    }
                    // text() contains, e.g., the file and line number for programming exercises
                    if (feedback.text() != null) {
                        resultScoreAndFeedbacks.append(feedback.text()).append("\t");
                    }
                    // detailText() contains the text message produced by the test case or written by the assessor.
                    // Usually null if the test case passes
                    if (feedback.detailText() != null) {
                        resultScoreAndFeedbacks.append(feedback.detailText()).append("\t");
                    }
                    if (feedback.credits() != null) {
                        resultScoreAndFeedbacks.append(feedback.credits());
                    }
                    resultScoreAndFeedbacks.append("\n");
                }
                FileUtils.writeStringToFile(outputDir.resolve("submission_" + submission.getId() + "_result_" + result.getId() + TXT_FILE_EXTENSION).toFile(),
                        resultScoreAndFeedbacks.toString(), StandardCharsets.UTF_8);
            }
            resultScoreAndFeedbacks = new StringBuilder();
        }
        var possibleComplaint = complaintRepository.findWithEagerComplaintResponseByResultSubmissionId(submission.getId());
        if (possibleComplaint.isPresent()) {
            addComplaintData(possibleComplaint.get(), outputDir);
        }
    }

    /**
     * Creates a CSV file containing the complaint data.
     * <p>
     * Complaint can be either a complaint or a more feedback request.
     *
     * @param complaint the complaint for which the data should be stored
     * @param outputDir the directory in which the data should be stored
     * @throws IOException if the file cannot be written
     */
    private void addComplaintData(Complaint complaint, Path outputDir) throws IOException {
        List<String> headers = new ArrayList<>();
        var dataStreamBuilder = Stream.builder();
        headers.add("id");
        dataStreamBuilder.add(complaint.getId());
        headers.add("submitted at");
        dataStreamBuilder.add(complaint.getSubmittedTime());
        headers.add("complaint type");
        dataStreamBuilder.add(complaint.getComplaintType());
        headers.add("complaint text");
        dataStreamBuilder.add(complaint.getComplaintText());

        if (complaint.getComplaintResponse() != null) {
            headers.add("complaint response");
            dataStreamBuilder.add(complaint.getComplaintResponse().getResponseText());
        }
        if (complaint.isAccepted() != null && ComplaintType.COMPLAINT == complaint.getComplaintType()) {
            headers.add("accepted");
            dataStreamBuilder.add(complaint.isAccepted());
        }
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(headers.toArray(String[]::new)).get();
        var prefix = complaint.getComplaintType() == ComplaintType.COMPLAINT ? "complaint_" : "more_feedback_";

        try (final var printer = new CSVPrinter(Files.newBufferedWriter(outputDir.resolve(prefix + complaint.getId() + CSV_FILE_EXTENSION)), csvFormat)) {
            printer.printRecord(dataStreamBuilder.build());
            printer.flush();
        }
    }

    /**
     * Creates a CSV file containing the plagiarism case information.
     *
     * @param exercise     the exercise for which the plagiarism case information should be stored
     * @param exercisePath the directory in which the plagiarism case information should be stored
     * @param userId       the id of the user that requested the export and that is involved in the plagiarism case
     * @throws IOException if the file cannot be written
     */
    private void createPlagiarismCaseInfoExport(Exercise exercise, Path exercisePath, long userId) throws IOException {
        if (plagiarismCaseApi.isEmpty()) {
            return;
        }

        var plagiarismCaseOptional = plagiarismCaseApi.get().findByStudentIdAndExerciseIdWithPostAndAnswerPost(userId, exercise.getId());
        if (plagiarismCaseOptional.isEmpty()) {
            return;
        }
        List<String> headers = new ArrayList<>();
        var dataStreamBuilder = Stream.builder();
        var plagiarismCase = plagiarismCaseOptional.get();
        if (plagiarismCase.getVerdict() != null) {
            headers.add("Verdict");
            headers.add("Verdict Date");
            dataStreamBuilder.add(plagiarismCase.getVerdict());
            dataStreamBuilder.add(plagiarismCase.getVerdictDate());
        }
        if (plagiarismCase.getPost() != null) {
            headers.add("Plagiarism case announcement");
            dataStreamBuilder.add(plagiarismCase.getPost().getContent());
        }
        if (!plagiarismCase.getPost().getAnswers().isEmpty()) {
            headers.add("Plagiarism case replies");
            dataStreamBuilder.add(plagiarismCase.getPost().getAnswers().stream().map(AnswerPost::getContent).collect(Collectors.joining("\n")));
        }
        if (plagiarismCase.getVerdict() == PlagiarismVerdict.POINT_DEDUCTION) {
            dataStreamBuilder.add(plagiarismCase.getVerdictPointDeduction());
        }
        else if (plagiarismCase.getVerdict() == PlagiarismVerdict.WARNING) {
            dataStreamBuilder.add(plagiarismCase.getVerdictMessage());
        }
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(headers.toArray(String[]::new)).get();

        try (final CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(exercisePath.resolve("plagiarism_case_" + plagiarismCase.getId() + CSV_FILE_EXTENSION)),
                csvFormat)) {
            printer.printRecord(dataStreamBuilder.build());
            printer.flush();
        }
    }

    /**
     * Copies the file upload submission file to the data export working directory if it still exists.
     *
     * @param exerciseId           the id of the exercise that owns the submission
     * @param outputDir            the directory to which the file should be copied
     * @param fileUploadSubmission the file upload submission for which the file should be copied
     * @throws IOException if the file cannot be copied
     */
    private void copyFileUploadSubmissionFile(long exerciseId, Path outputDir, FileUploadSubmission fileUploadSubmission) throws IOException {
        String storedFile = fileUploadSubmission.getFilePath();
        if (storedFile != null) {
            Path submissionFile = new FileSystemLocation.FileUploadSubmission(exerciseId, fileUploadSubmission.getId(), storedFile).path();
            if (Files.isRegularFile(submissionFile)) {
                try {
                    FileUtils.copyFileToDirectory(submissionFile.toFile(), outputDir.toFile());
                    return;
                }
                catch (IOException exception) {
                    log.info("Cannot include submitted file {} in data export", submissionFile, exception);
                }
            }
        }
        addInfoThatFileForFileUploadSubmissionNoLongerExists(outputDir, fileUploadSubmission);
    }

    /**
     * Adds a markdown file to the data export working directory that informs the user that the file for the file upload submission no longer exists.
     *
     * @param outputDir            the directory in which the file should be stored
     * @param fileUploadSubmission the file upload submission for which the file should be stored
     * @throws IOException if the file cannot be written
     */
    private void addInfoThatFileForFileUploadSubmissionNoLongerExists(Path outputDir, FileUploadSubmission fileUploadSubmission) throws IOException {
        var exercise = fileUploadSubmission.getParticipation().getExercise();
        FileUtils.writeStringToFile(outputDir.resolve("submission_file_no_longer_exists.md").toFile(),
                "Your submitted file for the exercise %s no longer exists on the file system.".formatted(exercise), StandardCharsets.UTF_8);
    }

    /**
     * Creates a CSV file containing the submission information.
     * <p>
     * This includes the id, the submission date and the commit hash if it is a programming exercise.
     *
     * @param submission the submission for which the information should be stored
     * @param outputPath the directory in which the information should be stored
     * @throws IOException if the file cannot be written
     */
    private void createSubmissionCsvFile(Submission submission, Path outputPath) throws IOException {
        List<String> headers = new ArrayList<>(List.of("id", "submissionDate"));
        if (submission instanceof ProgrammingSubmission) {
            headers.add("commitHash");
        }
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(headers.toArray(String[]::new)).get();

        try (final CSVPrinter printer = new CSVPrinter(
                Files.newBufferedWriter(outputPath.resolve("participation_" + submission.getParticipation().getId() + "_submission_" + submission.getId() + CSV_FILE_EXTENSION)),
                csvFormat)) {
            printer.printRecord(getSubmissionStreamToPrint(submission));
            printer.flush();
        }
    }

    /**
     * Returns a stream of the submission information that should be included in the CSV file.
     * <p>
     * This includes the id, the submission date and the commit hash if it is a programming exercise.
     *
     * @param submission the submission for which the information should be stored
     * @return a stream of the submission information that should be included in the CSV file
     */
    private Stream<?> getSubmissionStreamToPrint(Submission submission) {
        var builder = Stream.builder();
        builder.add(submission.getId()).add(submission.getSubmissionDate());
        if (submission instanceof ProgrammingSubmission programmingSubmission) {
            builder.add(programmingSubmission.getCommitHash());
        }
        return builder.build();
    }
}

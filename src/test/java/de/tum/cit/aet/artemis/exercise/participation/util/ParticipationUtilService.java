package de.tum.cit.aet.artemis.exercise.participation.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ExampleSubmission;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Rating;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.ScaFeedback;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.RatingRepository;
import de.tum.cit.aet.artemis.assessment.repository.ScaFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.service.FeedbackMessageService;
import de.tum.cit.aet.artemis.assessment.test_repository.ExampleSubmissionTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.assessment.util.GradingCriterionUtil;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.util.TestResourceUtils;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participant;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.StudentGitTokenService;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.localvc.util.LocalVCRepositoryTestService;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.test_repository.ModelingSubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisTool;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.UriService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseStudentParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingSubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.TemplateProgrammingExerciseParticipationTestRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.test_repository.TextSubmissionTestRepository;

/**
 * Service responsible for initializing the database with specific testdata related to participations, submissions and results.
 */
@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class ParticipationUtilService {

    @Autowired
    private ParticipationService participationServiceForEagerResults;

    /**
     * Finds a student's participation with its results, and fails the test if there is none.
     * <p>
     * Lives here rather than in {@code ParticipationService} because only tests want the throwing variant: production
     * code handles the empty case itself.
     *
     * @param exercise the exercise the participation belongs to
     * @param student  the student whose participation to find
     * @return the participation, with submissions and results
     * @throws EntityNotFoundException if the student has no participation in that exercise
     */
    public StudentParticipation findOneByExerciseAndStudentWithEagerResultsElseThrow(Exercise exercise, User student) {
        return participationServiceForEagerResults.findOneByExerciseAndStudentAnyStateWithEagerResults(exercise, student)
                .orElseThrow(() -> new EntityNotFoundException("Could not find a participation to exercise " + exercise.getId() + " and user " + student.getLogin() + "!"));
    }

    private static final ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(1);

    @Autowired
    private ProgrammingExerciseStudentParticipationTestRepository programmingExerciseStudentParticipationRepo;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepo;

    @Autowired
    private StudentGitTokenService studentGitTokenService;

    @Autowired
    private LocalVCRepositoryTestService localVCRepositoryTestService;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private TeamRepository teamRepo;

    @Autowired
    private ResultTestRepository resultRepo;

    @Autowired
    private FeedbackRepository feedbackRepo;

    @Autowired
    private TestCaseFeedbackRepository testCaseFeedbackRepository;

    @Autowired
    private ScaFeedbackRepository scaFeedbackRepository;

    @Autowired
    private FeedbackMessageService feedbackMessageService;

    @Autowired
    private RatingRepository ratingRepo;

    @Autowired
    private ModelingSubmissionTestRepository modelingSubmissionRepo;

    @Autowired
    private TextSubmissionTestRepository textSubmissionRepo;

    @Autowired
    private ProgrammingSubmissionTestRepository programmingSubmissionRepo;

    @Autowired
    private ExampleSubmissionTestRepository exampleSubmissionRepo;

    @Autowired
    private ParticipationService participationService;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository;

    @Autowired
    private TemplateProgrammingExerciseParticipationTestRepository templateProgrammingExerciseParticipationRepository;

    @Value("${artemis.version-control.url}")
    protected URI localVCBaseUri;

    @Autowired
    private ResultTestRepository resultRepository;

    /**
     * Creates and saves a Result for a ProgrammingExerciseStudentParticipation associated with the given ProgrammingExercise and login. If no corresponding
     * ProgrammingExerciseStudentParticipation exists, it will be created and saved as well.
     *
     * @param exercise The ProgrammingExercise the ProgrammingExerciseStudentParticipation belongs to
     * @param login    The login of the user the ProgrammingExerciseStudentParticipation belongs to
     * @return The created Result
     */
    public Result addProgrammingParticipationWithResultForExercise(ProgrammingExercise exercise, String login) {
        var storedParticipation = programmingExerciseStudentParticipationRepo.findByExerciseIdAndStudentLogin(exercise.getId(), login);
        final StudentParticipation studentParticipation;
        if (storedParticipation.isEmpty()) {
            final var user = userUtilService.getUserByLogin(login);
            final var participation = new ProgrammingExerciseStudentParticipation();
            final var buildPlanId = exercise.getProjectKey().toUpperCase(Locale.ROOT) + "-" + login.toUpperCase(Locale.ROOT);
            final var repoName = (exercise.getProjectKey() + "-" + login).toLowerCase(Locale.ROOT);
            participation.setInitializationDate(ZonedDateTime.now());
            participation.setParticipant(user);
            participation.setBuildPlanId(buildPlanId);
            participation.setProgrammingExercise(exercise);
            participation.setInitializationState(InitializationState.INITIALIZED);
            var localVcRepoUri = new LocalVCRepositoryUri(localVCBaseUri, exercise.getProjectKey(), repoName);
            participation.setRepositoryUri(localVcRepoUri.toString());
            ensureLocalVcRepositoryExists(localVcRepoUri);
            programmingExerciseStudentParticipationRepo.save(participation);
            storedParticipation = programmingExerciseStudentParticipationRepo.findByExerciseIdAndStudentLogin(exercise.getId(), login);
            assertThat(storedParticipation).isPresent();
            studentParticipation = studentParticipationRepo.findWithEagerSubmissionsAndResultsAssessorsById(storedParticipation.get().getId()).orElseThrow();
        }
        else {
            studentParticipation = storedParticipation.get();
        }
        var submission = this.addSubmission(studentParticipation, ParticipationFactory.generateProgrammingSubmission(true));
        return addResultToSubmission(null, null, submission);
    }

    /**
     * Creates and saves a StudentParticipation for the given exerciseId and Participant. Then creates and saves a Result and Submission for the StudentParticipation.
     *
     * @param exerciseId   The id of the Exercise the StudentParticipation belongs to
     * @param participant  The Participant the StudentParticipation belongs to
     * @param points       The maxPoints of the Exercise
     * @param bonusPoints  The bonusPoints of the Exercise
     * @param scoreAwarded The score awarded for the Result
     * @param rated        True, if the Result is rated
     * @return The created Result
     */
    public Result createParticipationSubmissionAndResult(long exerciseId, Participant participant, Double points, Double bonusPoints, long scoreAwarded, boolean rated) {
        Exercise exercise = exerciseRepository.findById(exerciseId).orElseThrow();
        if (!exercise.getMaxPoints().equals(points)) {
            exercise.setMaxPoints(points);
        }
        if (!exercise.getBonusPoints().equals(bonusPoints)) {
            exercise.setBonusPoints(bonusPoints);
        }
        exercise = exerciseRepository.saveAndFlush(exercise);
        StudentParticipation studentParticipation = participationService.startExercise(exercise, participant, false);
        return createSubmissionAndResult(studentParticipation, scoreAwarded, rated);
    }

    /**
     * Creates and saves a Result and Submission for the given StudentParticipation.
     *
     * @param studentParticipation The StudentParticipation the Result and Submission belong to
     * @param scoreAwarded         The score awarded for the Result
     * @param rated                True, if the Result is rated
     * @return The created Result
     */
    public Result createSubmissionAndResult(StudentParticipation studentParticipation, long scoreAwarded, boolean rated) {
        Exercise exercise = studentParticipation.getExercise();
        var submission = getSubmission(studentParticipation, exercise);
        submission.setSubmitted(true);
        submission.setSubmissionDate(ZonedDateTime.now().minusWeeks(1));
        submission = submissionRepository.save(submission);

        Result result = ParticipationFactory.generateResult(rated, scoreAwarded);
        result.setSubmission(submission);
        result.setExerciseId(exercise.getId());
        result.completionDate(ZonedDateTime.now());
        submission.addResult(result);
        resultRepository.save(result);
        submissionRepository.save(submission);
        return result;
    }

    @NonNull
    private static Submission getSubmission(StudentParticipation studentParticipation, Exercise exercise) {
        Submission submission = switch (exercise) {
            case ProgrammingExercise ignored -> new ProgrammingSubmission();
            case ModelingExercise ignored -> new ModelingSubmission();
            case TextExercise ignored -> new TextSubmission();
            case FileUploadExercise ignored -> new FileUploadSubmission();
            case QuizExercise ignored -> new QuizSubmission();
            case null, default -> throw new RuntimeException("Unsupported exercise type: " + exercise);
        };

        submission.setType(SubmissionType.MANUAL);
        submission.setParticipation(studentParticipation);
        return submission;
    }

    /**
     * Creates and saves a StudentParticipation for the given Exercise given the Participant's login.
     *
     * @param exercise The Exercise the StudentParticipation belongs to
     * @param login    The login of the Participant the StudentParticipation belongs to
     * @return The created StudentParticipation with eagerly loaded submissions, results and assessors
     */
    public StudentParticipation createAndSaveParticipationForExercise(Exercise exercise, String login) {
        Optional<StudentParticipation> storedParticipation = studentParticipationRepo.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(),
                userUtilService.getUserByLogin(login).getId(), false);
        if (storedParticipation.isEmpty()) {
            User user = userUtilService.getUserByLogin(login);
            StudentParticipation participation = new StudentParticipation();
            participation.setInitializationDate(ZonedDateTime.now());
            participation.setParticipant(user);
            participation.setExercise(exercise);
            studentParticipationRepo.save(participation);
            storedParticipation = studentParticipationRepo.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(),
                    userUtilService.getUserByLogin(login).getId(), false);
            assertThat(storedParticipation).isPresent();
        }
        return studentParticipationRepo.findWithEagerSubmissionsAndResultsAssessorsById(storedParticipation.get().getId()).orElseThrow();
    }

    /**
     * Creates and saves a practice StudentParticipation for the given Exercise given the Participant's login, in addition to any graded participation.
     *
     * @param exercise The Exercise the StudentParticipation belongs to
     * @param login    The login of the Participant the StudentParticipation belongs to
     * @return The created practice StudentParticipation
     */
    public StudentParticipation createAndSavePracticeParticipationForExercise(Exercise exercise, String login) {
        StudentParticipation participation = new StudentParticipation();
        participation.setInitializationDate(ZonedDateTime.now());
        participation.setParticipant(userUtilService.getUserByLogin(login));
        participation.setExercise(exercise);
        participation.setPracticeMode(true);
        participation.setAttempt(1);
        return studentParticipationRepo.save(participation);
    }

    /**
     * Creates and saves a StudentParticipation for the given Exercise given the Participant's login. The StudentParticipation's initializationDate is set to now + 2 days.
     *
     * @param exercise The Exercise the StudentParticipation belongs to
     * @param login    The login of the Participant the StudentParticipation belongs to
     * @return The created StudentParticipation with eagerly loaded submissions, results and assessors
     */
    public StudentParticipation createAndSaveParticipationForExerciseInTheFuture(Exercise exercise, String login) {
        Optional<StudentParticipation> storedParticipation = studentParticipationRepo.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(),
                userUtilService.getUserByLogin(login).getId(), false);
        storedParticipation.ifPresent(studentParticipation -> studentParticipationRepo.delete(studentParticipation));
        User user = userUtilService.getUserByLogin(login);
        StudentParticipation participation = new StudentParticipation();
        participation.setInitializationDate(ZonedDateTime.now().plusDays(2));
        participation.setParticipant(user);
        participation.setExercise(exercise);
        studentParticipationRepo.save(participation);
        storedParticipation = studentParticipationRepo.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), userUtilService.getUserByLogin(login).getId(),
                false);
        assertThat(storedParticipation).isPresent();
        return studentParticipationRepo.findWithEagerSubmissionsAndResultsAssessorsById(storedParticipation.get().getId()).orElseThrow();
    }

    /**
     * Creates and saves a StudentParticipation for the given Exercise for a team.
     *
     * @param exercise The Exercise the StudentParticipation belongs to
     * @param teamId   The id of the Team the StudentParticipation belongs to
     * @return The created StudentParticipation with eagerly loaded submissions, results and assessors
     */
    public StudentParticipation addTeamParticipationForExercise(Exercise exercise, long teamId) {
        Optional<StudentParticipation> storedParticipation = studentParticipationRepo.findWithEagerSubmissionsAndTeamStudentsByExerciseIdAndTeamId(exercise.getId(), teamId);
        if (storedParticipation.isEmpty()) {
            Team team = teamRepo.findById(teamId).orElseThrow();
            StudentParticipation participation = new StudentParticipation();
            participation.setInitializationDate(ZonedDateTime.now());
            participation.setParticipant(team);
            participation.setExercise(exercise);
            studentParticipationRepo.save(participation);
            storedParticipation = studentParticipationRepo.findWithEagerSubmissionsAndTeamStudentsByExerciseIdAndTeamId(exercise.getId(), teamId);
            assertThat(storedParticipation).isPresent();
        }
        return studentParticipationRepo.findWithEagerSubmissionsAndResultsAssessorsById(storedParticipation.get().getId()).orElseThrow();
    }

    /**
     * Creates and saves a ProgrammingExerciseStudentParticipation for the given ProgrammingExercise given the Participant's login. If an existing
     * ProgrammingExerciseStudentParticipation exists for the given ProgrammingExercise and Participant, it will be returned instead.
     *
     * @param exercise The ProgrammingExercise the ProgrammingExerciseStudentParticipation belongs to
     * @param login    The login of the Participant the ProgrammingExerciseStudentParticipation belongs to
     * @return The created or existing ProgrammingExerciseStudentParticipation with eagerly loaded submissions, results and assessors
     */
    public ProgrammingExerciseStudentParticipation addStudentParticipationForProgrammingExercise(ProgrammingExercise exercise, String login) {
        final var existingParticipation = programmingExerciseStudentParticipationRepo.findByExerciseIdAndStudentLogin(exercise.getId(), login);
        if (existingParticipation.isPresent()) {
            return existingParticipation.get();
        }
        ProgrammingExerciseStudentParticipation participation = ParticipationFactory.generateIndividualProgrammingExerciseStudentParticipation(exercise,
                userUtilService.getUserByLogin(login));
        final var repoName = (exercise.getProjectKey() + "-" + login).toLowerCase(Locale.ROOT);
        var localVcRepoUri = new LocalVCRepositoryUri(localVCBaseUri, exercise.getProjectKey(), repoName);
        participation.setRepositoryUri(localVcRepoUri.toString());
        participation = programmingExerciseStudentParticipationRepo.save(participation);
        studentGitTokenService.createStudentGitToken(userUtilService.getUserByLogin(login), participation);
        ensureLocalVcRepositoryExists(localVcRepoUri);
        return (ProgrammingExerciseStudentParticipation) studentParticipationRepo.findWithEagerSubmissionsAndResultsAssessorsById(participation.getId()).orElseThrow();
    }

    /**
     * Creates and saves a ProgrammingExerciseStudentParticipation for the given ProgrammingExercise for a team. If an existing
     * ProgrammingExerciseStudentParticipation exists for the given ProgrammingExercise and Team, it will be returned instead.
     *
     * @param exercise The ProgrammingExercise the ProgrammingExerciseStudentParticipation belongs to
     * @param team     The Team the ProgrammingExerciseStudentParticipation belongs to
     * @return The created or existing ProgrammingExerciseStudentParticipation with eagerly loaded submissions, results and assessors
     */
    public ProgrammingExerciseStudentParticipation addTeamParticipationForProgrammingExercise(ProgrammingExercise exercise, Team team) {

        final var existingParticipation = programmingExerciseStudentParticipationRepo.findByExerciseIdAndTeamId(exercise.getId(), team.getId());
        if (existingParticipation.isPresent()) {
            return existingParticipation.get();
        }
        ProgrammingExerciseStudentParticipation participation = ParticipationFactory.generateTeamProgrammingExerciseStudentParticipation(exercise, team);
        final var repoName = (exercise.getProjectKey() + "-" + team.getShortName()).toLowerCase(Locale.ROOT);
        var localVcRepoUri = new LocalVCRepositoryUri(localVCBaseUri, exercise.getProjectKey(), repoName);
        participation.setRepositoryUri(localVcRepoUri.toString());
        ensureLocalVcRepositoryExists(localVcRepoUri);
        participation = programmingExerciseStudentParticipationRepo.save(participation);

        return (ProgrammingExerciseStudentParticipation) studentParticipationRepo.findWithEagerSubmissionsAndResultsAssessorsById(participation.getId()).orElseThrow();
    }

    /**
     * Creates and saves a ProgrammingExerciseStudentParticipation for the given ProgrammingExercise given the Participant's login. If an existing
     * ProgrammingExerciseStudentParticipation exists for the given ProgrammingExercise and Participant, it will be returned instead. The
     * ProgrammingExerciseStudentParticipation's repositoryUri is set to the given localRepoPath.
     *
     * @param exercise      The ProgrammingExercise the ProgrammingExerciseStudentParticipation belongs to
     * @param login         The login of the Participant the ProgrammingExerciseStudentParticipation belongs to
     * @param localRepoPath The repositoryUri of the ProgrammingExerciseStudentParticipation
     * @return The created or existing ProgrammingExerciseStudentParticipation with eagerly loaded submissions, results and assessors
     */
    public ProgrammingExerciseStudentParticipation addStudentParticipationForProgrammingExerciseForLocalRepo(ProgrammingExercise exercise, String login, URI localRepoPath) {
        final var existingParticipation = programmingExerciseStudentParticipationRepo.findByExerciseIdAndStudentLogin(exercise.getId(), login);
        if (existingParticipation.isPresent()) {
            return existingParticipation.get();
        }
        ProgrammingExerciseStudentParticipation participation = ParticipationFactory.generateIndividualProgrammingExerciseStudentParticipation(exercise,
                userUtilService.getUserByLogin(login));
        final var repoName = (exercise.getProjectKey() + "-" + login).toLowerCase(Locale.ROOT);
        participation.setRepositoryUri(localRepoPath.toString());
        ensureLocalVcRepositoryExists(localRepoPath);
        participation = programmingExerciseStudentParticipationRepo.save(participation);

        return (ProgrammingExerciseStudentParticipation) studentParticipationRepo.findWithEagerSubmissionsAndResultsAssessorsById(participation.getId()).orElseThrow();
    }

    /**
     * Creates and saves a Result with the given arguments.
     *
     * @param type           The AssessmentType of the Result
     * @param completionDate The completionDate of the Result
     * @param submission     The submission the Result belongs to
     * @param successful     True, if the Result is successful
     * @param rated          True, if the Result is rated
     * @param score          The score of the Result
     * @return The created Result
     */
    public Result addResultToSubmission(AssessmentType type, ZonedDateTime completionDate, Submission submission, boolean successful, boolean rated, double score) {
        Result result = new Result().submission(submission).successful(successful).rated(rated).score(score).assessmentType(type).completionDate(completionDate);
        result.setExerciseId(submission.getParticipation().getExercise().getId());
        return resultRepo.save(withCorrectionRound(result));
    }

    /**
     * Creates and saves a Result with the given arguments. The Result is successful and rated. The Result's score is 100.
     *
     * @param assessmentType The AssessmentType of the Result
     * @param completionDate The completionDate of the Result
     * @param submission     The submission the Result belongs to
     * @return The created Result
     */
    public Result addResultToSubmission(AssessmentType assessmentType, ZonedDateTime completionDate, Submission submission) {
        Result result = new Result().submission(submission).successful(true).rated(true).score(100D).assessmentType(assessmentType).completionDate(completionDate);
        result.setExerciseId(submission.getParticipation().getExercise().getId());
        submission.addResult(result);
        result = resultRepo.save(withCorrectionRound(result));
        submissionRepository.save(submission);
        return result;
    }

    /**
     * Creates and saves a Result with the given arguments.
     *
     * @param assessmentType The AssessmentType of the Result
     * @param completionDate The completionDate of the Result
     * @param submission     The submission the Result belongs to
     * @param assessorLogin  The login of the assessor of the Result
     * @param feedbacks      The Feedbacks of the Result
     * @return The created Result
     */
    public Result addResultToSubmission(AssessmentType assessmentType, ZonedDateTime completionDate, Submission submission, String assessorLogin, List<Feedback> feedbacks) {
        Result result = new Result().submission(submission).assessmentType(assessmentType).completionDate(completionDate).feedbacks(feedbacks);
        result.setAssessor(userUtilService.getUserByLogin(assessorLogin));
        result.setExerciseId(submission.getParticipation().getExercise().getId());
        return resultRepo.save(withCorrectionRound(result));
    }

    /**
     * Creates and saves a Result for the given Participation and Submission. The Result is successful and rated. The Result's score is 100.
     *
     * @param participation The Participation the Result belongs to
     * @return The created Result
     */
    public Result addResultToSubmission(Participation participation, Submission submission) {
        Result result = new Result().submission(submission).successful(true).score(100D).rated(true).completionDate(ZonedDateTime.now());
        result.setSubmission(submission);
        result.setExerciseId(participation.getExercise().getId());
        result = resultRepo.save(withCorrectionRound(result));
        submission.addResult(result);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        return result;
    }

    /**
     * Creates and saves 2 Feedbacks for the given Result.
     *
     * @param result The Result the Feedbacks belong to
     * @return The updated Result
     */
    public Result addSampleFeedbackToResults(Result result) {
        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().detailText("detail1"));
        feedbacks.add(new Feedback().detailText("detail2"));
        result.addFeedbacks(feedbacks);
        feedbackRepo.saveAll(feedbacks);
        return resultRepo.save(withCorrectionRound(result));
    }

    /**
     * Creates and saves 4 Feedbacks for the given Result.
     * The Feedbacks are of type MANUAL, MANUAL_UNREFERENCED, AUTOMATIC_ADAPTED and AUTOMATIC.
     *
     * @param result The Result the Feedbacks belong to
     * @return The updated Result
     */
    // @formatter:off
    public Result addVariousFeedbackTypeFeedbacksToResult(Result result) {
        // The order of declaration here should be the same order as in FeedbackType for each enum type
        List<Feedback> feedbacks = Arrays.asList(
            new Feedback().detailText("manual").type(FeedbackType.MANUAL),
            new Feedback().detailText("manual_unreferenced").type(FeedbackType.MANUAL_UNREFERENCED),
            new Feedback().detailText("automatic_adapted").type(FeedbackType.AUTOMATIC_ADAPTED),
            new Feedback().detailText("automatic").type(FeedbackType.AUTOMATIC)
        );

        result.addFeedbacks(feedbacks);
        feedbackRepo.saveAll(feedbacks);
        return resultRepo.save(withCorrectionRound(result));
    }

    /**
     * Creates and saves 3 Feedbacks for the given Result.
     * The Feedbacks have the visibility AFTER_DUE_DATE, NEVER and ALWAYS.
     *
     * @param result The Result the Feedbacks belong to
     * @return The updated Result
     */
    public Result addVariousVisibilityFeedbackToResult(Result result) {
        List<Feedback> feedbacks = Arrays.asList(
            new Feedback().detailText("afterDueDate1").visibility(Visibility.AFTER_DUE_DATE),
            new Feedback().detailText("never1").visibility(Visibility.NEVER),
            new Feedback().detailText("always1").visibility(Visibility.ALWAYS)
        );

        result.addFeedbacks(feedbacks);
        feedbackRepo.saveAll(feedbacks);
        return resultRepo.save(withCorrectionRound(result));
    }
    // @formatter:on

    /**
     * Saves the given Feedback and adds it to the given Result.
     *
     * @param feedback The Feedback to save
     * @param result   The Result the Feedback belongs to
     * @return The updated Result
     */
    public Result addFeedbackToResult(Feedback feedback, Result result) {
        result.addFeedback(feedback);
        feedbackRepo.save(feedback);
        return resultRepo.save(withCorrectionRound(result));
    }

    /**
     * Creates and saves an automatic test-case feedback row (typed table) for the given Result.
     *
     * @param result      The Result the feedback belongs to
     * @param testCase    The test case the feedback belongs to
     * @param positive    Whether the test passed (null = not executed)
     * @param messageText The (deduplicated) message text, may be null for pass markers
     * @return The saved test-case feedback row
     */
    public TestCaseFeedback addTestCaseFeedbackToResult(Result result, ProgrammingExerciseTestCase testCase, Boolean positive, String messageText) {
        TestCaseFeedback feedback = new TestCaseFeedback();
        feedback.setTestCase(testCase);
        feedback.setPositive(positive);
        if (messageText != null && !messageText.isEmpty()) {
            feedback.setMessage(feedbackMessageService.getOrCreate(messageText));
        }
        feedback.setResult(result);
        // insert the row directly instead of re-saving the possibly stale parent
        return testCaseFeedbackRepository.save(feedback);
    }

    /**
     * Creates and saves an automatic SCA feedback row (typed table) for the given Result.
     *
     * @param result       The Result the feedback belongs to
     * @param tool         The static code analysis tool that reported the issue
     * @param category     The Artemis grading category name
     * @param toolCategory The category as reported by the tool (exposed in the synthesized issue JSON)
     * @param messageText  The (deduplicated) message text, may be null
     * @return The saved SCA feedback row
     */
    public ScaFeedback addScaFeedbackToResult(Result result, StaticCodeAnalysisTool tool, String category, String toolCategory, String messageText) {
        ScaFeedback feedback = new ScaFeedback();
        feedback.setTool(tool);
        feedback.setCategory(category);
        feedback.setToolCategory(toolCategory);
        if (messageText != null && !messageText.isEmpty()) {
            feedback.setMessage(feedbackMessageService.getOrCreate(messageText));
        }
        feedback.setResult(result);
        return scaFeedbackRepository.save(feedback);
    }

    /**
     * Creates and saves 5 SCA Feedbacks (1p each) and 3 Feedbacks (2p, 1p and -1p) for the given Result.
     *
     * @param result The Result the Feedbacks belong to
     * @return The updated Result
     */
    public Result addFeedbackToResults(Result result) {
        List<Feedback> feedback = ParticipationFactory.generateStaticCodeAnalysisFeedbackList(5);
        feedback.addAll(ParticipationFactory.generateFeedback());
        result.addFeedbacks(feedback);
        feedbackRepo.saveAll(feedback);
        return resultRepo.save(withCorrectionRound(result));
    }

    /**
     * Creates and saves a Result for the given Submission.
     *
     * @param submission     The Submission the Result belongs to
     * @param assessmentType The AssessmentType of the Result
     * @param user           The assessor of the Result
     * @param score          The score of the Result
     * @param rated          True, if the Result is rated
     * @param completionDate The completionDate of the Result
     * @return The updated Submission with eagerly loaded results and assessor
     */
    public Submission addResultToSubmission(final Submission submission, AssessmentType assessmentType, User user, Double score, boolean rated, ZonedDateTime completionDate) {
        return addResultToSubmission(submission, assessmentType, user, score, rated, completionDate, submission.getParticipation().getExercise().getId());
    }

    public Submission addResultToSubmission(final Submission submission, AssessmentType assessmentType, User user, Double score, boolean rated, ZonedDateTime completionDate,
            long exerciseId) {
        Result result = new Result().submission(submission).assessmentType(assessmentType).score(score).rated(rated).completionDate(completionDate);
        result.setAssessor(user);
        result.setSubmission(submission);
        result.setExerciseId(exerciseId);
        result = resultRepo.save(withCorrectionRound(result));
        submission.addResult(result);
        var savedSubmission = submissionRepository.save(submission);
        return submissionRepository.findWithEagerResultsAndAssessorById(savedSubmission.getId()).orElseThrow();
    }

    /**
     * Creates and saves a Result for the given Submission. The Result is rated, the score is 100, the assessor and completionDate are unset.
     *
     * @param submission     The Submission the Result belongs to
     * @param assessmentType The AssessmentType of the Result
     * @return The updated Submission with eagerly loaded results and assessor
     */
    public Submission addResultToSubmission(Submission submission, AssessmentType assessmentType) {
        return addResultToSubmission(submission, assessmentType, null, 100D, true, null);
    }

    public Submission addResultToSubmission(Submission submission, AssessmentType assessmentType, long exerciseId) {
        return addResultToSubmission(submission, assessmentType, null, 100D, true, null, exerciseId);
    }

    /**
     * Creates and saves a Result for the given Submission. The Result is rated, the score is 100, the completionDate is set to now.
     *
     * @param submission     The Submission the Result belongs to
     * @param assessmentType The AssessmentType of the Result
     * @param user           The assessor of the Result
     * @return The updated Submission with eagerly loaded results and assessor
     */
    public Submission addResultToSubmission(Submission submission, AssessmentType assessmentType, User user) {
        return addResultToSubmission(submission, assessmentType, user, 100D, true, ZonedDateTime.now());
    }

    /**
     * Creates and saves a Result for the given Submission. The Result's completionDate is set to now.
     *
     * @param submission     The Submission the Result belongs to
     * @param assessmentType The AssessmentType of the Result
     * @param user           The assessor of the Result
     * @param score          The score of the Result
     * @param rated          True, if the Result is rated
     * @return The updated Submission with eagerly loaded results and assessor
     */
    public Submission addResultToSubmission(Submission submission, AssessmentType assessmentType, User user, Double score, boolean rated) {
        return addResultToSubmission(submission, assessmentType, user, score, rated, ZonedDateTime.now());
    }

    /**
     * Creates and saves a Rating for the given Result.
     *
     * @param result The Result the Rating belongs to
     * @param score  The score of the Rating
     */
    public void addRatingToResult(Result result, int score) {
        var rating = new Rating();
        rating.setResult(result);
        rating.setRating(score);
        ratingRepo.save(rating);
    }

    /**
     * Creates and saves a List of Submissions for each StudentParticipation associated with the given Exercise.
     *
     * @param exercise The Exercise the Submissions belong to
     * @return The List of created Submissions
     */
    public List<Submission> getAllSubmissionsOfExercise(Exercise exercise) {
        var participations = studentParticipationRepo.findByExerciseId(exercise.getId());
        var allSubmissions = new ArrayList<Submission>();
        participations.forEach(participation -> {
            Submission submission = submissionRepository.findAllByParticipationId(participation.getId()).getFirst();
            allSubmissions.add(submissionRepository.findWithEagerResultAndFeedbackAndAssessmentNoteById(submission.getId()).orElseThrow());
        });
        return allSubmissions;
    }

    /**
     * Updates and saves the Submission's StudentParticipation by adding the given Result to it.
     *
     * @param submission The Submission to update
     * @param result     The Result to add to the Submission's StudentParticipation
     */
    public void saveResultInParticipation(Submission submission, Result result) {
        submission.addResult(result);
        StudentParticipation participation = (StudentParticipation) submission.getParticipation();
        studentParticipationRepo.save(participation);
    }

    /**
     * Creates and saves a Result for the given Submission. The Result's completionDate is set to now - 1 day, the assessmentType is SEMI_AUTOMATIC and the Result is rated.
     *
     * @param submission The Submission the Result belongs to
     * @param assessor   The assessor of the Result
     * @return The created Result
     */
    public Result generateResult(Submission submission, User assessor) {
        Result result = new Result();
        result.setSubmission(submission);
        result.setExerciseId(submission.getParticipation().getExercise().getId());
        result.completionDate(pastTimestamp);
        result.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        result.setAssessor(assessor);
        result.setRated(true);
        result = resultRepo.save(withCorrectionRound(result));
        return result;
    }

    /**
     * Creates and saves a Result for the given Submission. The Result's completionDate is set to now - 1 day, the assessmentType is SEMI_AUTOMATIC and the Result is rated.
     *
     * @param submission The Submission the Result belongs to
     * @param assessor   The assessor of the Result
     * @param score      The score of the Result
     * @return The created Result
     */
    public Result generateResultWithScore(Submission submission, User assessor, Double score) {
        Result result = generateResult(submission, assessor);
        result.setScore(score);
        return result;
    }

    /**
     * Creates and saves a StudentParticipation for the given Exercise and Submission. Updates and saves the Submission accordingly.
     *
     * @param exercise   The Exercise the StudentParticipation belongs to
     * @param submission The Submission to update
     * @param login      The login of the Participant the StudentParticipation belongs to
     * @return The updated submission.
     */
    public Submission addSubmission(Exercise exercise, Submission submission, String login) {
        StudentParticipation participation = createAndSaveParticipationForExercise(exercise, login);
        participation.addSubmission(submission);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        studentParticipationRepo.save(participation);
        return submission;
    }

    /**
     * Updates and saves the given Submission by adding it to the given Participation.
     *
     * @param participation The Participation the Submission belongs to
     * @param submission    The Submission to add and update
     * @return The updated Submission
     */
    public Submission addSubmission(StudentParticipation participation, Submission submission) {
        participation.addSubmission(submission);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        studentParticipationRepo.save(participation);
        return submission;
    }

    /**
     * Updates and saves the given Submission by adding it to the given Participation.
     *
     * @param participation The Participation the Submission belongs to
     * @param submission    The Submission to add and update
     * @return The updated Submission
     */
    public Submission addSubmission(SolutionProgrammingExerciseParticipation participation, Submission submission) {
        participation.addSubmission(submission);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        solutionProgrammingExerciseParticipationRepository.save(participation);
        return submission;
    }

    /**
     * Updates and saves the given Submission by adding it to the given Participation.
     *
     * @param participation The Participation the Submission belongs to
     * @param submission    The Submission to add and update
     * @return The updated Submission
     */
    public Submission addSubmission(TemplateProgrammingExerciseParticipation participation, Submission submission) {
        participation.addSubmission(submission);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        templateProgrammingExerciseParticipationRepository.save(participation);
        return submission;
    }

    public Submission addSubmissionWithTwoFinishedResultsWithAssessor(Exercise exercise, Submission submission, String login, String assessorLogin) {
        StudentParticipation participation = createAndSaveParticipationForExercise(exercise, login);
        submission = addSubmissionWithFinishedResultsWithAssessor(participation, submission, assessorLogin);
        submission = addSubmissionWithFinishedResultsWithAssessor(participation, submission, assessorLogin);
        return submission;
    }

    /**
     * Creates and saves a Result. Updates the Submission by adding the result to it and updates the StudentParticipation by adding the result to it.
     *
     * @param participation The StudentParticipation the Result belongs to
     * @param submission    The Submission the Result belongs to
     * @param assessorLogin The login of the assessor of the Result
     * @return The updated Submission
     */
    public Submission addSubmissionWithFinishedResultsWithAssessor(StudentParticipation participation, Submission submission, String assessorLogin) {
        Result result = new Result();
        result.setAssessor(userUtilService.getUserByLogin(assessorLogin));
        result.setCompletionDate(ZonedDateTime.now());
        result.setSubmission(submission);
        result.setExerciseId(participation.getExercise().getId());
        submission.setParticipation(participation);
        submission.addResult(result);
        submission = saveSubmissionToRepo(submission);
        studentParticipationRepo.save(participation);
        return submission;
    }

    /**
     * Saves the given Submission to the corresponding repository.
     *
     * @param submission The Submission to save
     * @return The saved Submission
     */
    private Submission saveSubmissionToRepo(Submission submission) {
        if (submission instanceof ModelingSubmission) {
            return modelingSubmissionRepo.save((ModelingSubmission) submission);
        }
        else if (submission instanceof TextSubmission) {
            return textSubmissionRepo.save((TextSubmission) submission);
        }
        else if (submission instanceof ProgrammingSubmission) {
            return programmingSubmissionRepo.save((ProgrammingSubmission) submission);
        }
        return null;
    }

    /**
     * Saves the given ExampleSubmission to the corresponding repository.
     *
     * @param exampleSubmission The ExampleSubmission to save
     * @return The saved ExampleSubmission
     */
    public ExampleSubmission addExampleSubmission(ExampleSubmission exampleSubmission) {
        Submission submission;
        if (exampleSubmission.getSubmission() instanceof ModelingSubmission) {
            submission = modelingSubmissionRepo.save((ModelingSubmission) exampleSubmission.getSubmission());
        }
        else {
            submission = textSubmissionRepo.save((TextSubmission) exampleSubmission.getSubmission());
        }
        exampleSubmission.setSubmission(submission);
        return exampleSubmissionRepo.save(exampleSubmission);
    }

    /**
     * Persists an example with a manual assessment and a single feedback item.
     *
     * @param exercise the source text or modeling exercise
     * @param content  the example text or model
     * @param credits  the points awarded by the feedback
     * @return the example submission with its result
     */
    public ExampleSubmission addAssessedExampleSubmission(Exercise exercise, String content, double credits) {
        var example = addExampleSubmission(generateExampleSubmission(content, exercise, true));
        addResultToSubmission(example.getSubmission(), AssessmentType.MANUAL, exercise.getId());
        var submission = submissionRepository.findWithEagerResultAndFeedbackAndAssessmentNoteById(example.getSubmission().getId()).orElseThrow();
        var result = submission.getLatestResult();
        result.setExampleResult(true);
        result.setScore(credits, exercise.getMaxPoints(), exercise.getCourseViaExerciseGroupOrCourseMember());
        addFeedbackToResult(new Feedback().credits(credits), result);
        example.setSubmission(submission);
        return example;
    }

    /**
     * Creates a list of Feedbacks from the given file.
     *
     * @param path The path to the file
     * @return The created list of Feedbacks
     * @throws Exception If the file cannot be read
     */
    public List<Feedback> loadAssessmentFomResources(String path) throws Exception {
        String fileContent = TestResourceUtils.loadFileFromResources(path);
        return mapper.readValue(fileContent, mapper.getTypeFactory().constructCollectionType(List.class, Feedback.class));
    }

    /**
     * Generates an ExampleSubmission for a given model or Text and the corresponding Modeling- or TextExercise. Creates and saves a TextSubmission for the ExampleSubmission if
     * the Exercise is a TextExercise.
     *
     * @param modelOrText             The uml model or text for the ExampleSubmission
     * @param exercise                The Exercise for which the ExampleSubmission is created
     * @param flagAsExampleSubmission True, if the submission is an ExampleSubmission
     * @return The generated ExampleSubmission
     */
    public ExampleSubmission generateExampleSubmission(String modelOrText, Exercise exercise, boolean flagAsExampleSubmission) {
        return generateExampleSubmission(modelOrText, exercise, flagAsExampleSubmission, false);
    }

    /**
     * Generates an ExampleSubmission for a given model or Text and the corresponding Modeling- or TextExercise. Creates and saves a TextSubmission for the ExampleSubmission if
     * the Exercise is a TextExercise.
     *
     * @param modelOrText             The uml model for the ExampleSubmission
     * @param exercise                The Exercise for which the ExampleSubmission is created
     * @param flagAsExampleSubmission True, if the submission is an ExampleSubmission
     * @param usedForTutorial         True, if the ExampleSubmission is used for a tutorial
     * @return The generated ExampleSubmission
     */
    public ExampleSubmission generateExampleSubmission(String modelOrText, Exercise exercise, boolean flagAsExampleSubmission, boolean usedForTutorial) {
        Submission submission;
        if (exercise instanceof ModelingExercise) {
            submission = ParticipationFactory.generateModelingSubmission(modelOrText, false);
        }
        else {
            submission = ParticipationFactory.generateTextSubmission(modelOrText, Language.ENGLISH, false);
            submission = saveSubmissionToRepo(submission);
        }
        submission.setExampleSubmission(flagAsExampleSubmission);
        return ParticipationFactory.generateExampleSubmission(submission, exercise, usedForTutorial);
    }

    /**
     * Checks if the sent Feedback is correctly stored.
     *
     * @param sentFeedback   The List of Feedbacks sent to the server
     * @param storedFeedback The List of Feedback stored in the database
     * @param feedbackType   The FeedbackType of the Feedback
     */
    public void checkFeedbackCorrectlyStored(Collection<Feedback> sentFeedback, Collection<Feedback> storedFeedback, FeedbackType feedbackType) {
        assertThat(sentFeedback).as("contains the same amount of feedback").hasSize(storedFeedback.size());
        Result storedFeedbackResult = new Result();
        Result sentFeedbackResult = new Result();
        storedFeedbackResult.setFeedbacks(storedFeedback);
        sentFeedbackResult.setFeedbacks(sentFeedback);

        Course course = new Course();
        course.setAccuracyOfScores(1);
        var programmingSubmission = new ProgrammingSubmission();
        var programmingSubmission2 = new ProgrammingSubmission();
        programmingSubmission.addResult(storedFeedbackResult);
        storedFeedbackResult.setSubmission(programmingSubmission);
        programmingSubmission2.addResult(sentFeedbackResult);
        sentFeedbackResult.setSubmission(programmingSubmission2);

        double calculatedTotalPoints = resultRepo.calculateTotalPoints(storedFeedback);
        double totalPoints = resultRepo.constrainToRange(calculatedTotalPoints, 20.0);
        storedFeedbackResult.setScore(100.0 * totalPoints / 20.0);

        double calculatedTotalPoints2 = resultRepo.calculateTotalPoints(sentFeedback);
        double totalPoints2 = resultRepo.constrainToRange(calculatedTotalPoints2, 20.0);
        sentFeedbackResult.setScore(100.0 * totalPoints2 / 20.0);

        assertThat(storedFeedbackResult.getScore()).as("stored feedback evaluates to the same score as sent feedback").isEqualTo(sentFeedbackResult.getScore());
        storedFeedback.forEach(feedback -> assertThat(feedback.getType()).as("type has been set correctly").isEqualTo(feedbackType));
    }

    /**
     * Creates and saves a StudentParticipation for the given Exercise given the Participant's login. Also creates and saves a Submission and a Result with Feedback for the
     * StudentParticipation.
     *
     * @param exercise The Exercise the StudentParticipation belongs to
     * @param login    The login of the Participant the StudentParticipation belongs to
     * @return The created StudentParticipation with eagerly loaded submissions, results and assessors
     */
    public StudentParticipation addAssessmentWithFeedbackWithGradingInstructionsForExercise(Exercise exercise, String login) {
        // add participation and submission for exercise
        StudentParticipation studentParticipation = createAndSaveParticipationForExercise(exercise, login);
        Submission submission = null;
        if (exercise instanceof TextExercise) {
            submission = ParticipationFactory.generateTextSubmission("test", Language.ENGLISH, true);
        }
        if (exercise instanceof FileUploadExercise) {
            submission = ParticipationFactory.generateFileUploadSubmission(true);
        }
        if (exercise instanceof ModelingExercise) {
            submission = ParticipationFactory.generateModelingSubmission(null, true);
        }
        if (exercise instanceof ProgrammingExercise) {
            submission = ParticipationFactory.generateProgrammingSubmission(true);
        }
        Submission submissionWithParticipation = addSubmission(studentParticipation, submission);
        Result result = addResultToSubmission(studentParticipation, submissionWithParticipation);
        result.setExerciseId(exercise.getId());
        resultRepo.save(withCorrectionRound(result));

        assertThat(exercise.getGradingCriteria()).isNotNull();
        assertThat(exercise.getGradingCriteria()).allMatch(gradingCriterion -> gradingCriterion.getStructuredGradingInstructions() != null);

        // add feedback which is associated with structured grading instructions
        GradingInstruction anyInstruction = GradingCriterionUtil.findAnyInstructionWhere(exercise.getGradingCriteria(), gradingInstruction -> true).orElseThrow();
        Feedback feedback = new Feedback();
        feedback.setGradingInstruction(anyInstruction);
        addFeedbackToResult(feedback, result);

        return studentParticipation;
    }

    /**
     * Gets all Results for the given Exercise.
     *
     * @param exercise The Exercise the Results belong to
     * @return A List of Results with eagerly loaded submissions and feedbacks
     */
    public List<Result> getResultsForExercise(Exercise exercise) {
        return resultRepo.findWithEagerSubmissionAndFeedbackByExerciseId(exercise.getId());
    }

    public void mockCreationOfExerciseParticipation(boolean useGradedParticipationOfResult, Result gradedResult, ProgrammingExercise programmingExercise, UriService uriService,
            VersionControlService versionControlService, ContinuousIntegrationService continuousIntegrationService) throws URISyntaxException {
        String templateRepoName;
        if (useGradedParticipationOfResult) {
            templateRepoName = uriService
                    .getRepositorySlugFromRepositoryUri(((ProgrammingExerciseStudentParticipation) gradedResult.getSubmission().getParticipation()).getVcsRepositoryUri());
        }
        else {
            templateRepoName = uriService.getRepositorySlugFromRepositoryUri(programmingExercise.getVcsTemplateRepositoryUri());
        }
        mockCreationOfExerciseParticipation(templateRepoName, versionControlService, continuousIntegrationService);
    }

    /**
     * Mocks methods in VC and CI system needed for the creation of a StudentParticipation given the ProgrammingExercise. The StudentParticipation's repositoryUri is set to a fake
     * URL.
     *
     * @param templateRepoName             The expected sourceRepositoryName when calling the LocalVC service
     * @param versionControlService        The VersionControlService (real LocalVC service)
     * @param continuousIntegrationService The mocked ContinuousIntegrationService
     */
    public void mockCreationOfExerciseParticipation(String templateRepoName, VersionControlService versionControlService,
            ContinuousIntegrationService continuousIntegrationService) {
        mockCreationOfExerciseParticipationInternal(continuousIntegrationService);
    }

    /**
     * Mocks methods in VC and CI system needed for the creation of a StudentParticipation given the ProgrammingExercise. The StudentParticipation's repositoryUri is set to a fake
     * URL.
     *
     * @param versionControlService        The VersionControlService (real LocalVC service)
     * @param continuousIntegrationService The mocked ContinuousIntegrationService
     */
    public void mockCreationOfExerciseParticipation(VersionControlService versionControlService, ContinuousIntegrationService continuousIntegrationService) {
        mockCreationOfExerciseParticipationInternal(continuousIntegrationService);
    }

    /**
     * Mocks methods in VC and CI system needed for the creation of a StudentParticipation given the ProgrammingExercise.
     *
     * @param continuousIntegrationService The mocked ContinuousIntegrationService
     */
    private void mockCreationOfExerciseParticipationInternal(ContinuousIntegrationService continuousIntegrationService) {
        doReturn("buildPlanId").when(continuousIntegrationService).copyBuildPlan(any(), any(), any(), any(), any(), anyBoolean());
        doNothing().when(continuousIntegrationService).configureBuildPlan(any());
    }

    /**
     * Gets all Results of all submissions for the given Participation.
     *
     * @return A Set of Results that belong to the Participation's submissions
     */
    public Set<Result> getResultsForParticipation(Participation participation) {
        return Stream.ofNullable(participation.getSubmissions()).flatMap(Collection::stream)
                .flatMap(submission -> Stream.ofNullable(submission.getResults()).flatMap(Collection::stream)).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    /**
     * Sets up a programming submission with two results: one completed and one draft.
     *
     * @param programmingExercise The programming exercise
     * @param student             The student
     */
    public void setupSubmissionWithTwoResults(ProgrammingExercise programmingExercise, User student) {
        // Create student participation and submission
        StudentParticipation participation = addStudentParticipationForProgrammingExercise(programmingExercise, student.getLogin());
        ProgrammingSubmission submission = new ProgrammingSubmission();
        submission.setParticipation(participation);
        submission.setSubmitted(true);
        submission.setSubmissionDate(ZonedDateTime.now().minusHours(1).minusMinutes(30));
        submission = submissionRepository.save(submission);
        participation.addSubmission(submission);
        addSubmission(participation, submission);

        // Create results for both correction rounds
        Result firstResult = generateResultWithScore(submission, student, 80.0);
        firstResult.setRated(true);
        firstResult.setCompletionDate(ZonedDateTime.now().minusMinutes(45));
        firstResult = resultRepository.save(firstResult);
        submission.addResult(firstResult);

        Result secondResult = generateResult(submission, student);
        secondResult.setRated(false); // Second correction not completed
        secondResult.setCompletionDate(null);
        secondResult.setScore(null); // Draft results should have null score
        secondResult = resultRepository.save(secondResult);
        submission.addResult(secondResult);
        submission = submissionRepository.save(submission);

        // Verify submission has both results: one completed, one draft
        assertThat(submission.getResults()).hasSize(2);

    }

    /**
     * Creates the LocalVC repository a fabricated participation points at, so that the participation refers to a repository that actually exists.
     *
     * @param repositoryUri the LocalVC URI the participation was given
     */
    private void ensureLocalVcRepositoryExists(LocalVCRepositoryUri repositoryUri) {
        localVCRepositoryTestService.ensureRepositoryExists(repositoryUri);
    }

    private void ensureLocalVcRepositoryExists(URI repositoryUri) {
        if (repositoryUri == null) {
            return;
        }
        try {
            ensureLocalVcRepositoryExists(new LocalVCRepositoryUri(repositoryUri.toString()));
        }
        catch (RuntimeException ignored) {
            // ignore non-LocalVC URIs
        }
    }

    /**
     * @param one   a result
     * @param other another result
     * @return whether both are persisted and refer to the same database row
     */
    private static boolean isSameRow(Result one, Result other) {
        return one.getId() != null && one.getId().equals(other.getId());
    }

    /**
     * Assigns the correction round a manual result would get if it were added through {@link Submission#addResult}, so
     * that results created directly through the repository carry the same value as results created through the
     * production code path: the round after the highest one the submission's manual results already hold, or 0 if
     * there is none. Automatic and Athena results are not correction rounds and keep a null round.
     * <p>
     * The already existing results are read from the database rather than from {@code submission.getResults()}, because
     * the submissions handed to these helpers usually come straight out of a repository and are detached, which makes
     * their result collection unreadable.
     *
     * @param result the result about to be saved
     * @return the same result, with the correction round set when it is a manual one
     */
    private Result withCorrectionRound(Result result) {
        boolean manual = result.getAssessmentType() != null && !result.isAutomatic() && !result.isAthenaBased();
        Submission submission = result.getSubmission();
        if (!manual || result.getCorrectionRound() != null || submission == null) {
            return result;
        }
        Stream<Result> existing;
        if (submission.getId() == null) {
            // A submission that was never saved cannot have persisted results, and its collection is a plain one, so reading it is safe.
            existing = submission.getResults().stream();
        }
        else {
            existing = submissionRepository.findWithEagerResultsAndAssessorById(submission.getId()).map(Submission::getResults).orElse(Set.of()).stream();
        }
        // Excluded by reference and by id: a result that is not saved yet has no id to match on, and a caller can also
        // hand in a persisted result, which the query above returns as a different object for the same row.
        result.setCorrectionRound(Submission.nextCorrectionRound(existing.filter(
                other -> other != null && other != result && !isSameRow(other, result) && other.getAssessmentType() != null && !other.isAutomatic() && !other.isAthenaBased())));
        return result;
    }
}

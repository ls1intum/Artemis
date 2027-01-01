package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.eclipse.jgit.lib.PersonIdent;
import org.hibernate.Hibernate;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository.ManagementResult;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.exam.dto.ExamSubmissionGateDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.ParticipationFilter;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participant;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CorrectionRoundResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.DetailedParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.DetailedResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.DetailedSubmissionDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO;
import de.tum.cit.aet.artemis.exercise.dto.LatestSubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipantTeamDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDueDateUpdateDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationManagementDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationNameExportDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.PracticeExamAttemptDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDetailRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDetailRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamMemberRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamParticipationNameRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository.VisibleResult;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.hyperion.api.HyperionExerciseMutationApi;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.StudentGitTokenService;
import de.tum.cit.aet.artemis.localvc.service.vcs.SetupCommit;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.programming.domain.OnlineIdeExperienceLevel;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPlanType;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseStudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionWithResultsDTO;
import de.tum.cit.aet.artemis.programming.exception.ContinuousIntegrationException;
import de.tum.cit.aet.artemis.programming.exception.VersionControlException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.TemplateProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.UriService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Service Implementation for managing Participation.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ParticipationService {

    // The MySQL attempt column is an unsigned TINYINT.
    private static final int MAX_ATTEMPT = 255;

    private static final Logger log = LoggerFactory.getLogger(ParticipationService.class);

    @Value("${artemis.version-control.default-branch:main}")
    protected String defaultBranch;

    private final Optional<ContinuousIntegrationService> continuousIntegrationService;

    private final Optional<VersionControlService> versionControlService;

    private final ParticipationRepository participationRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final SubmissionRepository submissionRepository;

    private final TeamRepository teamRepository;

    private final UriService uriService;

    private final StudentGitTokenService studentGitTokenService;

    private final ResultRepository resultRepository;

    private final TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository;

    private final ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    private final Optional<HyperionExerciseMutationApi> liveSaveApi;

    private final CourseConfigurationRepository courseConfigurationRepository;

    private final GitService gitService;

    public ParticipationService(Optional<ContinuousIntegrationService> continuousIntegrationService, Optional<VersionControlService> versionControlService,
            ParticipationRepository participationRepository, StudentParticipationRepository studentParticipationRepository,
            ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            SubmissionRepository submissionRepository, TeamRepository teamRepository, UriService uriService, StudentGitTokenService studentGitTokenService,
            ResultRepository resultRepository, TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository,
            ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository, Optional<HyperionExerciseMutationApi> liveSaveApi,
            CourseConfigurationRepository courseConfigurationRepository, GitService gitService) {
        this.courseConfigurationRepository = courseConfigurationRepository;
        this.gitService = gitService;
        this.liveSaveApi = liveSaveApi;
        this.continuousIntegrationService = continuousIntegrationService;
        this.versionControlService = versionControlService;
        this.participationRepository = participationRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.programmingExerciseStudentParticipationRepository = programmingExerciseStudentParticipationRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.submissionRepository = submissionRepository;
        this.teamRepository = teamRepository;
        this.uriService = uriService;
        this.studentGitTokenService = studentGitTokenService;
        this.resultRepository = resultRepository;
        this.templateProgrammingExerciseParticipationRepository = templateProgrammingExerciseParticipationRepository;
        this.programmingExerciseBuildConfigRepository = programmingExerciseBuildConfigRepository;
    }

    /**
     * This method is triggered when a student or participant starts an exercise. It creates a `StudentParticipation` which connects the corresponding participant
     * (either a user or team) and exercise. Additionally, for programming exercises, it configures related repository and build plan setup.
     * For other exercise types such as modeling, text, quiz, or file-upload exercises, it also initializes and stores the corresponding submission if necessary.
     * <p>
     * The method handles different scenarios based on whether the exercise is part of a practice exam, course exercise, or a regular exam.
     * In the case of a practice exam, previous participations are marked as finished, and a new participation is created. For regular exercises,
     * the method ensures that either a new participation is created or an existing one is reused.
     * <p>
     * For programming exercises, additional steps like repository setup are handled by the `startProgrammingExercise` method.
     * For other exercises (e.g., modeling, text, file-upload, or quiz), the participation is initialized accordingly, and, if required,
     * an initial submission is created.
     *
     * @param exercise                the exercise that is being started. For programming exercises, template and solution participations should be eagerly loaded.
     * @param participant             the user or team starting the exercise
     * @param createInitialSubmission whether an initial empty submission should be created for non-programming exercises such as text, modeling, quiz, or file-upload
     * @return the `StudentParticipation` connecting the given exercise and participant
     */
    public StudentParticipation startExercise(Exercise exercise, Participant participant, boolean createInitialSubmission) {
        return startExercise(exercise, participant, createInitialSubmission, false);
    }

    /**
     * Starts the exercise on one side of the test run divide, see {@link #startExercise(Exercise, Participant, boolean)}.
     * <p>
     * A test run and a graded attempt keep separate participations for the same exercise and participant, and each side
     * only ever reads back its own. The requested side therefore has to reach both the lookup and the creation: looking
     * up the graded participation while preparing a test run would hand back the graded row, and writing to it would
     * relabel the graded attempt together with its submissions.
     *
     * @param exercise                the exercise that is being started. For programming exercises, template and solution participations should be eagerly loaded.
     * @param participant             the user or team starting the exercise
     * @param createInitialSubmission whether an initial empty submission should be created for non-programming exercises such as text, modeling, quiz, or file-upload
     * @param testRun                 whether the participation belongs to a test run rather than to a graded attempt
     * @return the `StudentParticipation` connecting the given exercise and participant
     */
    public StudentParticipation startExercise(Exercise exercise, Participant participant, boolean createInitialSubmission, boolean testRun) {
        return startExercise(exercise, participant, createInitialSubmission, testRun, null);
    }

    /**
     * Start an exercise with the prior attempts loaded for this student and exercise during exam preparation.
     *
     * @param exercise                the exercise to start
     * @param participant             the user or team
     * @param createInitialSubmission whether to attach an empty submission
     * @param testRun                 whether to start a test run
     * @param previousAttempts        prior participations for a practice exercise, or null for a standalone start
     * @return the initialized participation
     */
    public StudentParticipation startExercise(Exercise exercise, Participant participant, boolean createInitialSubmission, boolean testRun,
            @Nullable List<PracticeExamAttemptDTO> previousAttempts) {
        return startExercise(exercise, participant, createInitialSubmission, testRun, null, previousAttempts);
    }

    /**
     * Repeated preparation of the same student exam must reach the same participation, even on different nodes.
     * A different retake can compete for the same attempt number. Re-read the occupied numbers after a collision.
     *
     * @param exercise         the exercise of the practice exam
     * @param student          the student who practices
     * @param studentExamId    the id of the practice student exam
     * @param previousAttempts prior participations of the student in this exercise, newest first
     * @return the participation of the student in this practice attempt
     */
    public StudentParticipation startPracticeExamExercise(Exercise exercise, User student, long studentExamId, List<PracticeExamAttemptDTO> previousAttempts) {
        try {
            return startExercise(exercise, student, true, false, studentExamId, previousAttempts);
        }
        catch (DataIntegrityViolationException conflict) {
            if (!isPracticeAttemptConflict(conflict)) {
                throw conflict;
            }
            return startExercise(exercise, student, true, false, studentExamId, null);
        }
    }

    private static boolean isPracticeAttemptConflict(DataIntegrityViolationException conflict) {
        for (Throwable cause = conflict; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                String name = violation.getConstraintName();
                // MySQL may qualify the index with the table name.
                String key = name.substring(name.lastIndexOf('.') + 1);
                return "uq_participation_student_exercise_attempt".equalsIgnoreCase(key) || "uq_practice_student_exam_exercise".equalsIgnoreCase(key);
            }
        }
        return false;
    }

    private StudentParticipation startExercise(Exercise exercise, Participant participant, boolean createInitialSubmission, boolean testRun, @Nullable Long studentExamId,
            @Nullable List<PracticeExamAttemptDTO> previousAttempts) {
        StudentParticipation participation;
        Optional<StudentParticipation> optionalStudentParticipation = Optional.empty();
        // Remember the persisted state so the terminal save below can be skipped when this call changed nothing, and
        // whether the participation came from a load that fetched its submissions, which decides whether the instance
        // can be handed back without a merge.
        InitializationState persistedState = null;
        ZonedDateTime persistedInitializationDate = null;
        boolean loadedWithSubmissions = false;
        // Set when a concurrent request won the race to create the participation and this call only re-read it. Such a
        // participation can already carry an initial submission, so it must not be treated as freshly created below.
        boolean participationCreatedConcurrently = false;

        // Each practice exam start owns a new attempt. Its initial submission is stored together with the participation.
        // Programming setup writes each checkpoint by id.
        if (exercise.isPracticeExamExercise()) {
            var prior = previousAttempts != null ? previousAttempts : studentParticipationRepository.findPracticeExamAttempts(List.of(exercise.getId()), participant.getId());
            var own = prior.stream().filter(previous -> studentExamId != null && studentExamId.equals(previous.practiceStudentExamId())).findFirst();
            if (own.isPresent()) {
                participation = studentParticipationRepository.findByIdElseThrow(own.get().participationId());
                if (participation.isAtLeastInitialized()) {
                    if (!own.get().equals(prior.getFirst())) {
                        // Autosave targets the newest participation. This attempt has not started yet, so make its prepared participation the newest again.
                        participation.setInitializationState(InitializationState.INITIALIZED);
                        participation.setInitializationDate(ZonedDateTime.now());
                        studentParticipationRepository.updateInitializationStateAndDate(participation.getId(), participation.getInitializationState(),
                                participation.getInitializationDate());
                    }
                    return participation;
                }
                participation.setExercise(exercise);
                participationCreatedConcurrently = true;
            }
            else {
                participation = createPracticeExamParticipation(exercise, participant, createInitialSubmission, testRun, studentExamId, prior);
                if (!(exercise instanceof ProgrammingExercise)) {
                    return participation;
                }
                loadedWithSubmissions = true;
            }
        }
        // All other cases, i.e. normal exercises, and regular exam exercises
        else {
            optionalStudentParticipation = findOneByExerciseAndParticipantAndTestRun(exercise, participant, testRun);
            persistedState = optionalStudentParticipation.map(StudentParticipation::getInitializationState).orElse(null);
            persistedInitializationDate = optionalStudentParticipation.map(StudentParticipation::getInitializationDate).orElse(null);
            loadedWithSubmissions = optionalStudentParticipation.isPresent();
            if (optionalStudentParticipation.isPresent() && optionalStudentParticipation.get().isPracticeMode() && exercise.isCourseExercise()) {
                // In case there is already a practice participation, set it to inactive
                optionalStudentParticipation.get().setInitializationState(InitializationState.INACTIVE);
                studentParticipationRepository.updateInitializationState(optionalStudentParticipation.get().getId(), InitializationState.INACTIVE);

                optionalStudentParticipation = findOneByExerciseAndParticipantAndTestRun(exercise, participant, testRun);
            }
            // Check if participation already exists
            if (optionalStudentParticipation.isEmpty()) {
                StartedParticipation started = createParticipationOrFetchConcurrentlyCreatedOne(exercise, participant, testRun, 0);
                participation = started.participation();
                participationCreatedConcurrently = !started.createdHere();
            }
            else {
                // make sure participation and exercise are connected
                participation = optionalStudentParticipation.get();
                participation.setExercise(exercise);
            }
        }

        if (exercise instanceof ProgrammingExercise programmingExercise) {
            participation = startProgrammingExercise(programmingExercise, (ProgrammingExerciseStudentParticipation) participation);
        }
        // for all other exercises: QuizExercise, ModelingExercise, TextExercise, FileUploadExercise
        else {
            if (participation.getInitializationState() == null || participation.getInitializationState() == InitializationState.UNINITIALIZED
                    || participation.getInitializationState() == InitializationState.FINISHED && !(exercise instanceof QuizExercise)) {
                // in case the participation was finished before, we set it to initialized again so that the user sees the correct button "Open modeling editor" on the client side.
                // Only for quiz exercises, the participation status FINISHED should not be overwritten since the user must not change their submission once submitted
                participation.setInitializationState(InitializationState.INITIALIZED);
            }
            // TODO: load submission with exercise for exam edge case:
            // clients creates missing participation for exercise, call on server succeeds, but response to client is lost
            // -> client tries to create participation again. In this case the submission is not loaded from db -> client errors
            // Only a participation this call created is certain to have no submission yet. One that a concurrent
            // request created has to be checked, or the initial submission would be written a second time.
            if ((optionalStudentParticipation.isEmpty() && !participationCreatedConcurrently) || !submissionRepository.existsByParticipationId(participation.getId())) {
                // initialize a modeling, text, file upload or quiz submission
                if (createInitialSubmission) {
                    initializeSubmissionUnlessCreatedConcurrently(participation, exercise);
                }
            }
        }
        if (Optional.ofNullable(participation.getInitializationDate()).isEmpty()) {
            participation.setInitializationDate(ZonedDateTime.now());
        }
        // Starting an exercise whose participation already exists and is fully set up is the normal case in an exam: the
        // participations are generated up front, and the client posts to this endpoint on every (re)entry. Saving then
        // writes back the values just read, and because the entity is detached (there is no transaction spanning the load
        // and the save) Spring Data routes it through merge, which is a SELECT followed by an UPDATE. Skip both when this
        // call did not actually change anything.
        boolean unchanged = participation.getId() != null && participation.getInitializationState() == persistedState
                && Objects.equals(participation.getInitializationDate(), persistedInitializationDate);
        if (unchanged) {
            return participation;
        }
        // Only the initialization state and the initialization date can differ from the persisted row here: every other
        // field written above (repository uri, branch, build plan id) was persisted by the step that set it. Writing
        // those two columns directly avoids the read that saving a detached entity performs before its write.
        //
        // Only return a participation with initialized submissions. This includes a freshly persisted
        // programming attempt of a practice exam.
        if (loadedWithSubmissions && participation.getId() != null) {
            studentParticipationRepository.updateInitializationStateAndDate(participation.getId(), participation.getInitializationState(), participation.getInitializationDate());
            return participation;
        }
        return studentParticipationRepository.saveAndFlush(participation);
    }

    /**
     * Creates both rows for a first visit to the waiting room. Returning students and overlapping starts use
     * the regular start flow, which restores existing submissions, answers and results.
     *
     * @param exercise the synchronized course quiz before its start
     * @param student  the student joining it
     * @return the new participation with its empty submission, or empty if either row already existed
     */
    public Optional<StudentParticipation> tryStartWaitingQuiz(QuizExercise exercise, User student) {
        if (!studentParticipationRepository.findAttemptsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), student.getId(), false).isEmpty()) {
            return Optional.empty();
        }
        var started = createParticipationOrFetchConcurrentlyCreatedOne(exercise, student, false, 0);
        var participation = started.participation();
        if (!started.createdHere() || !initializeSubmissionUnlessCreatedConcurrently(participation, exercise)) {
            return Optional.empty();
        }
        return Optional.of(participation);
    }

    /**
     * Creates the initial submission of the participation, or accepts the one a concurrent start created a moment earlier.
     * <p>
     * The check for an existing submission and the insert are not atomic, so two starts of the same participation can both pass the check. A client that posts
     * the start twice on a page load does exactly that. For a quiz, PostgreSQL lets only one of them insert an open submission (see the changelog of
     * {@code uq_submission_open_quiz_participation}); the other receives a constraint violation. That start only wanted the participation to have a submission,
     * which the first one has created, so it reads it instead of failing. Where there is no such index, MySQL, both inserts succeed, and every request of the
     * student resolves to the oldest submission.
     *
     * @param participation the participation that needs an initial submission
     * @param exercise      the exercise of the participation
     * @return whether this call inserted the submission
     */
    private boolean initializeSubmissionUnlessCreatedConcurrently(StudentParticipation participation, Exercise exercise) {
        try {
            submissionRepository.initializeSubmission(participation, exercise, null);
            return true;
        }
        catch (DataIntegrityViolationException concurrentStart) {
            // Only a quiz has the constraint, and a violation of anything else has another cause that has to reach the caller. The same goes for a violation while
            // there is still no submission, because then it was not the one of the other start that was in the way.
            if (!(exercise instanceof QuizExercise) || !submissionRepository.existsByParticipationId(participation.getId())) {
                throw concurrentStart;
            }
            // The participation was read before the other start inserted, so its submissions are empty or incomplete. Callers read them off the instance returned.
            submissionRepository.findAllByParticipationId(participation.getId()).forEach(participation::addSubmission);
            return false;
        }
    }

    /**
     * Creates the participation, or returns the one a concurrent request created a moment earlier.
     * <p>
     * The emptiness check above and the insert in {@link #createNewParticipation} are not atomic, so two requests for
     * the same participant can both pass the check. For a team exercise that is the ordinary case rather than a corner
     * one: two teammates opening the exercise at the same time is exactly how a team starts. The loser then violates
     * the unique constraint on (team_id, exercise_id) - or (student_id, exercise_id, attempt) - and
     * received a 500, while the winner's request succeeded. Handing the loser the team's participation is what it was
     * asking for anyway.
     *
     * @param exercise         the exercise the participation belongs to
     * @param participant      the student or team starting it
     * @param testRun          whether the participation is for practice or an instructor test run
     * @param preferredAttempt the number to reserve if free, normally zero or one for course practice
     * @return the newly created participation, or the one a concurrent request created, together with which of the two
     *         it is
     */
    private StartedParticipation createParticipationOrFetchConcurrentlyCreatedOne(Exercise exercise, Participant participant, boolean testRun, int preferredAttempt) {
        for (int attempt = 1;; attempt++) {
            try {
                int number = firstFreeAttempt(exercise, participant, testRun, preferredAttempt);
                return new StartedParticipation(createNewParticipation(exercise, participant, testRun, number), true);
            }
            catch (DataIntegrityViolationException concurrentStart) {
                // A lost race explains this: re-read what the other request created.
                Optional<StudentParticipation> concurrentlyCreated = findOneByExerciseAndParticipantAndTestRun(exercise, participant, testRun);
                if (concurrentlyCreated.isPresent()) {
                    return new StartedParticipation(concurrentlyCreated.get(), false);
                }
                // Nothing of this side is there, so the attempt was taken, by a start of the other side that inserted between the moment this one read the attempts
                // and its own insert. The attempt is picked once more, and the row of the other side is in the way of the same pick now. A violation that has another
                // cause occurs again, and then has to reach the caller rather than be reported as a participation that could not be found.
                if (attempt == 2) {
                    throw concurrentStart;
                }
            }
        }
    }

    /**
     * A participation to start with, and whether this call is the one that created it.
     *
     * @param participation the participation for the exercise and participant
     * @param createdHere   {@code true} when this call created the participation, so it cannot have a submission yet;
     *                          {@code false} when a concurrent request created it and this call only re-read it
     */
    private record StartedParticipation(StudentParticipation participation, boolean createdHere) {
    }

    /**
     * Creates a participation with its final attempt number and provisions its student Git token for programming exercises.
     *
     * @param exercise    the exercise for which a participation should be created
     * @param participant the participant for the participation
     * @param testRun     whether the participation belongs to a test run. It is stored with the first insert, so that a setup which fails
     *                        halfway leaves a row that the lookup of the same side finds again on retry
     * @param attempt     the attempt to reserve for this participant and exercise
     * @return the persisted participation
     */
    private StudentParticipation createNewParticipation(Exercise exercise, Participant participant, boolean testRun, int attempt) {
        var participation = studentParticipationRepository.saveAndFlush(buildParticipation(exercise, participant, testRun, attempt));
        provisionGitToken(participation, participant);
        return participation;
    }

    /**
     * Creates a new attempt of a practice exam exercise above all previous ones and finishes those.
     *
     * @param exercise                the exercise of the practice exam
     * @param participant             the student
     * @param createInitialSubmission whether to attach an empty submission to a non-programming exercise
     * @param testRun                 whether the participation belongs to a test run
     * @param studentExamId           the practice attempt that owns this participation, if applicable
     * @param previousAttempts        prior participations of the same student and exercise
     * @return the persisted participation, which is ready to use unless a programming repository still has to be set up
     */
    private StudentParticipation createPracticeExamParticipation(Exercise exercise, Participant participant, boolean createInitialSubmission, boolean testRun,
            @Nullable Long studentExamId, List<PracticeExamAttemptDTO> previousAttempts) {
        // A deleted attempt can leave a repository behind. Never recover that repository for a different retake.
        Set<Integer> occupied = previousAttempts.stream().map(PracticeExamAttemptDTO::attempt).collect(Collectors.toSet());
        int highest = occupied.stream().mapToInt(Integer::intValue).max().orElse(-1);
        int attempt = firstFreeAttempt(highest + 1, number -> occupied.contains(number) || exercise instanceof ProgrammingExercise programming
                && versionControlService.orElseThrow().repositoryExistsForAttempt(programming.getProjectKey(), participant.getParticipantIdentifier(), number));
        var participation = buildParticipation(exercise, participant, testRun, attempt);
        participation.setPracticeStudentExamId(studentExamId);
        if (!(exercise instanceof ProgrammingExercise)) {
            participation.setInitializationState(InitializationState.INITIALIZED);
            participation.setInitializationDate(ZonedDateTime.now());
        }
        // An incomplete participation is not finished, so that a retry does not mistake it for a completed setup.
        var previousIds = previousAttempts.stream().filter(PracticeExamAttemptDTO::isAtLeastInitialized).map(PracticeExamAttemptDTO::participationId).toList();
        return studentParticipationRepository.insertPracticeExamAttempt(participation, previousIds, inserted -> {
            if (exercise instanceof ProgrammingExercise) {
                provisionGitToken(inserted, participant);
            }
            else if (createInitialSubmission) {
                submissionRepository.initializeSubmission(inserted, exercise, null);
            }
        });
    }

    private StudentParticipation buildParticipation(Exercise exercise, Participant participant, boolean testRun, int attempt) {
        StudentParticipation participation;
        // create a new participation only if no participation can be found
        if (exercise instanceof ProgrammingExercise) {
            participation = new ProgrammingExerciseStudentParticipation(defaultBranch);
        }
        else {
            participation = new StudentParticipation();
        }
        participation.setInitializationState(InitializationState.UNINITIALIZED);
        participation.setExercise(exercise);
        participation.setParticipant(participant);
        participation.setTestRun(testRun);
        participation.setAttempt(attempt);
        // Programming exercises still need a repository, and the exam preparation repeats a failed start only while the state is not yet final.
        if (exercise.isCourseExercise() && !(exercise instanceof ProgrammingExercise)) {
            participation.setInitializationState(InitializationState.INITIALIZED);
            participation.setInitializationDate(ZonedDateTime.now());
        }
        return participation;
    }

    private void provisionGitToken(StudentParticipation participation, Participant participant) {
        if (participation instanceof ProgrammingExerciseStudentParticipation && participant instanceof User user) {
            studentGitTokenService.createStudentGitToken(user, participation);
        }
    }

    /**
     * Start a programming exercise participation (which does not exist yet) by creating and configuring a student git repository (step 1) and a student build plan (step 2)
     * based on the templates in the given programming exercise
     *
     * @param exercise      the programming exercise that the currently active user (student) wants to start
     * @param participation inactive participation
     * @return started participation
     */
    private StudentParticipation startProgrammingExercise(ProgrammingExercise exercise, ProgrammingExerciseStudentParticipation participation) {
        // The template participation and the branch are only needed to resolve the source repository, and copyRepository
        // skips both entirely once the participation has its own repository. Loading them lazily keeps the common path
        // free of queries it never reads: exam participations are prepared up front, so every student who (re)starts an
        // exam exercise takes the already-copied branch.
        Supplier<ProgrammingExercise> exerciseWithTemplateParticipation = memoize(() -> programmingExerciseRepository.findByIdWithTemplateParticipationElseThrow(exercise.getId()));
        Supplier<String> branch = memoize(() -> programmingExerciseRepository.findBranchByExerciseId(exercise.getId()));
        // Step 1a) create the student repository (based on the template repository).
        participation = copyRepository(exercise, () -> resolveTemplateRepositoryUri(exerciseWithTemplateParticipation.get()), branch::get, () -> getOnlineIdeFiles(exercise),
                participation);
        return startProgrammingParticipation(participation);
    }

    /**
     * Wraps a supplier so that it is evaluated at most once. Used where a lazily loaded entity is read more than once
     * inside the same branch and must not turn into two queries.
     *
     * @param delegate the supplier to evaluate at most once
     * @param <T>      the supplied type
     * @return a supplier that caches the first result
     */
    private static <T> Supplier<T> memoize(Supplier<T> delegate) {
        return new Supplier<>() {

            private T value;

            @Override
            public T get() {
                if (value == null) {
                    value = delegate.get();
                }
                return value;
            }
        };
    }

    /**
     * Resolves the template repository URI of the given programming exercise and repairs it if necessary.
     * <p>
     * For old exercises, the stored template repository URI might be missing or stored in a legacy format (e.g. from before the migration to the integrated code lifecycle or
     * with a repository slug that does not follow the current naming conventions) that {@link ProgrammingExercise#getVcsTemplateRepositoryUri()} cannot parse, in which case it
     * returns null. Without repair, starting the exercise would fail with an internal server error that students cannot resolve themselves. This method reconstructs the
     * canonical local VC URI from the project key and the repository slug (taken from the stored URI if present, otherwise derived from the naming convention), verifies that
     * a valid git repository actually exists for it, and persists the repaired URI so that subsequent operations (e.g. exports, plagiarism checks) work again as well.
     * <p>
     * Candidates are always built with the project key of the exercise, never with the project encoded in the stored URI, because the copy that follows uses the exercise
     * project key as well. A stored URI is therefore only accepted when it is already the canonical one.
     *
     * @param exercise the programming exercise with an initialized template participation
     * @return the resolved template repository URI, never null
     * @throws VersionControlException if the template repository URI cannot be repaired, i.e. the exercise is misconfigured and an instructor or admin needs to fix it
     */
    private LocalVCRepositoryUri resolveTemplateRepositoryUri(ProgrammingExercise exercise) {
        VersionControlService versionControl = versionControlService.orElseThrow();
        String storedUri = exercise.getTemplateRepositoryUri();
        // Every candidate is rebuilt with the project key of this exercise before it is validated. Validating the stored URI as it is would accept a repository that
        // lives in a different project, while copyRepository always copies from exercise.getProjectKey(). That combination would skip the repair below and then fail
        // on a repository that does not exist (issue #12840).
        for (String repositorySlug : candidateTemplateRepositorySlugs(exercise, storedUri)) {
            LocalVCRepositoryUri candidateUri = versionControl.getCloneRepositoryUri(exercise.getProjectKey(), repositorySlug);
            if (!versionControl.isValidGitRepository(candidateUri)) {
                continue;
            }
            if (!candidateUri.toString().equals(storedUri)) {
                log.warn("Repaired the template repository URI of exercise {} from '{}' to '{}'", exercise.getId(), storedUri, candidateUri);
                exercise.setTemplateRepositoryUri(candidateUri.toString());
                templateProgrammingExerciseParticipationRepository.save(exercise.getTemplateParticipation());
            }
            return candidateUri;
        }
        log.error("Cannot repair the template repository URI '{}' of exercise {}: no matching repository exists in the local VC", storedUri, exercise.getId());
        throw new VersionControlException("The template repository of this exercise is not accessible. Please contact your instructor.");
    }

    /**
     * Determines the candidate repository slugs for repairing a broken template repository URI: first the slug taken from the stored URI (if it can be extracted),
     * then the slug derived from the naming convention. The caller picks the first candidate for which a repository actually exists.
     *
     * @param exercise  the programming exercise
     * @param storedUri the raw template repository URI stored in the database, may be null or malformed
     * @return the list of candidate repository slugs, never empty
     */
    private List<String> candidateTemplateRepositorySlugs(ProgrammingExercise exercise, String storedUri) {
        List<String> candidateSlugs = new ArrayList<>();
        if (storedUri != null) {
            try {
                candidateSlugs.add(uriService.getRepositorySlugFromRepositoryUriString(storedUri));
            }
            catch (VersionControlException e) {
                log.debug("Cannot extract a repository slug from the stored template repository URI '{}' of exercise {}", storedUri, exercise.getId());
            }
        }
        String conventionSlug = exercise.generateRepositoryName(RepositoryType.TEMPLATE);
        if (!candidateSlugs.contains(conventionSlug)) {
            candidateSlugs.add(conventionSlug);
        }
        return candidateSlugs;
    }

    /**
     * Start a programming exercise participation (which does not exist yet) by creating and configuring a student git repository (step 1) and a student build plan (step 2)
     * based on the templates in the given programming exercise
     *
     * @param exercise                           the programming exercise that the currently active user (student) wants to start
     * @param participation                      inactive participation
     * @param optionalGradedStudentParticipation the graded participation of that student, if present
     * @param useGradedParticipation             flag if the graded student participation should be used as baseline for the new repository
     * @return started participation
     */
    private StudentParticipation startPracticeMode(ProgrammingExercise exercise, ProgrammingExerciseStudentParticipation participation,
            Optional<StudentParticipation> optionalGradedStudentParticipation, boolean useGradedParticipation) {
        // Step 1a) create the student repository (based on the template repository or graded participation)
        if (useGradedParticipation && optionalGradedStudentParticipation.isPresent()
                && optionalGradedStudentParticipation.get() instanceof ProgrammingExerciseStudentParticipation programmingExerciseStudentParticipation) {
            // the graded repository already carries the online IDE configuration, and the student may have changed it since
            participation = copyRepository(exercise, programmingExerciseStudentParticipation::getVcsRepositoryUri,
                    () -> programmingExerciseRepository.findBranchByExerciseId(exercise.getId()), Map::of, participation);
        }
        else {
            participation = copyRepository(exercise, () -> resolveTemplateRepositoryUri(exercise), () -> programmingExerciseRepository.findBranchByExerciseId(exercise.getId()),
                    () -> getOnlineIdeFiles(exercise), participation);
        }

        return startProgrammingParticipation(participation);
    }

    private StudentParticipation startProgrammingParticipation(ProgrammingExerciseStudentParticipation participation) {
        // Step 1c) configure the student repository (e.g. access right, etc.)
        participation = configureRepository(participation);
        // Step 2a) create the build plan (based on the BASE build plan)
        participation = copyBuildPlan(participation);
        // Step 2b) configure the build plan (e.g. access right, hooks, etc.)
        participation = configureBuildPlan(participation);
        // Step 3a) Set the InitializationState to initialized to indicate, the programming exercise is ready
        participation.setInitializationState(InitializationState.INITIALIZED);
        // after saving, we need to make sure the object that is used after the if statement is the right one
        return participation;
    }

    /**
     * This method is triggered when a student starts the practice mode of an exercise. It creates or reuses a separate StudentParticipation (marked as practiceMode=true)
     * connecting the corresponding participant and exercise. For programming exercises, it additionally configures a new repository and build plan (copied from template or
     * graded).
     * For quiz exercises, it performs simple initialization without VCS or build setup, allowing multiple submissions (no state lock to FINISHED).
     * This method finishes any provided graded participation and prefers attempt 1 for practice when available.
     * <p>
     * Practice is always individual: the participation belongs to the student, also for a team exercise, where the team's graded participation is neither passed nor changed.
     *
     * @param exercise                           the exercise to start in practice mode; for programming, template and solution participations should be eagerly loaded
     * @param participant                        the student starting practice
     * @param optionalGradedStudentParticipation the optional graded (live) participation of the student to finish before starting practice
     * @param useGradedParticipation             flag if the graded participation's repository should be used as baseline (programming only)
     * @return the practice participation connecting the given exercise and participant
     */
    public StudentParticipation startPracticeMode(Exercise exercise, User participant, Optional<StudentParticipation> optionalGradedStudentParticipation,
            boolean useGradedParticipation) {
        if (exercise instanceof FileUploadExercise) {
            throw new IllegalStateException("File upload exercises do not support practice mode.");
        }
        optionalGradedStudentParticipation.ifPresent(participation -> {
            participation.setInitializationState(InitializationState.FINISHED);
            participationRepository.save(participation);
        });
        Optional<StudentParticipation> optionalStudentParticipation = findOnePracticeByExerciseAndParticipant(exercise, participant);
        StudentParticipation participation;
        if (optionalStudentParticipation.isEmpty()) {
            participation = createParticipationOrFetchConcurrentlyCreatedOne(exercise, participant, true, 1).participation();
        }
        else {
            // make sure participation and exercise are connected
            participation = optionalStudentParticipation.get();
            participation.setExercise(exercise);
        }

        if (exercise instanceof ProgrammingExercise) {
            ProgrammingExercise programmingExercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exercise.getId());
            participation = startPracticeMode(programmingExercise, (ProgrammingExerciseStudentParticipation) participation, optionalGradedStudentParticipation,
                    useGradedParticipation);
        }
        else {
            if (participation.getInitializationState() != InitializationState.INITIALIZED) {
                participation.setInitializationState(InitializationState.INITIALIZED);
            }
            if (participation.getInitializationDate() == null) {
                participation.setInitializationDate(ZonedDateTime.now());
            }

            boolean isTextOrModelingExercise = exercise instanceof TextExercise || exercise instanceof ModelingExercise;
            if (isTextOrModelingExercise && !submissionRepository.existsByParticipationId(participation.getId())) {
                submissionRepository.initializeSubmission(participation, exercise, null);
            }
        }

        return studentParticipationRepository.saveAndFlush(participation);
    }

    /**
     * This method checks whether a participation exists for a given exercise and user. If not, it creates such a participation with initialization state FINISHED.
     * If the participation had to be newly created or there were no submissions yet for the existing participation, a new submission is created with the given submission type.
     * For external submissions, the submission is assumed to be submitted immediately upon creation.
     *
     * @param exercise       the exercise for which to create a participation and submission
     * @param participant    the user/team for which to create a participation and submission
     * @param submissionType the type of submission to create if none exist yet
     * @return the participation connecting the given exercise and user
     */
    public StudentParticipation createParticipationWithEmptySubmissionIfNotExisting(Exercise exercise, Participant participant, SubmissionType submissionType) {
        Optional<StudentParticipation> optionalStudentParticipation = findOneGradedByExerciseAndParticipant(exercise, participant);
        StudentParticipation participation;
        if (optionalStudentParticipation.isEmpty()) {
            // create a new participation only if no participation can be found
            if (exercise instanceof ProgrammingExercise) {
                participation = new ProgrammingExerciseStudentParticipation(defaultBranch);
            }
            else {
                participation = new StudentParticipation();
            }
            participation.setAttempt(firstFreeAttempt(exercise, participant, false, 0));
            participation.setInitializationState(InitializationState.UNINITIALIZED);
            participation.setInitializationDate(ZonedDateTime.now());
            participation.setExercise(exercise);
            participation.setParticipant(participant);

            participation = studentParticipationRepository.saveAndFlush(participation);
        }
        else {
            participation = optionalStudentParticipation.get();
        }

        // setup repository in case of programming exercise
        if (exercise instanceof ProgrammingExercise) {
            // fetch again to get additional objects
            ProgrammingExercise programmingExercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exercise.getId());
            ProgrammingExerciseStudentParticipation programmingParticipation = (ProgrammingExerciseStudentParticipation) participation;
            // Note: we make sure to use the correct programming exercises here to avoid org.hibernate.LazyInitializationException later
            programmingParticipation.setProgrammingExercise(programmingExercise);
            // Note: we need a repository, otherwise the student would not be possible to click resume (in case they want to further participate after the due date)
            programmingParticipation = copyRepository(programmingExercise, () -> resolveTemplateRepositoryUri(programmingExercise),
                    () -> programmingExerciseRepository.findBranchByExerciseId(programmingExercise.getId()), () -> getOnlineIdeFiles(programmingExercise),
                    programmingParticipation);
            programmingParticipation = configureRepository(programmingParticipation);
            participation = programmingParticipation;
        }

        participation.setInitializationState(InitializationState.FINISHED);
        participation = studentParticipationRepository.saveAndFlush(participation);

        // Take the latest submission or initialize a new empty submission
        var studentParticipation = studentParticipationRepository.findByIdWithSubmissionsElseThrow(participation.getId());
        var submission = studentParticipation.findLatestSubmission().orElseGet(() -> submissionRepository.initializeSubmission(studentParticipation, exercise, submissionType));

        // If the submission has not yet been submitted, submit it now
        if (!submission.isSubmitted()) {
            submission.setSubmitted(true);
            submission.setSubmissionDate(ZonedDateTime.now());
            submissionRepository.save(submission);
        }

        return studentParticipation;
    }

    /**
     * Resume an inactive programming exercise participation (with previously deleted build plan) by creating and configuring a student build plan (step 2)
     * based on the template (BASE) in the corresponding programming exercise, also compare {@link #startProgrammingExercise}
     *
     * @param participation inactive participation
     * @return resumed participation
     */
    public ProgrammingExerciseStudentParticipation resumeProgrammingExercise(ProgrammingExerciseStudentParticipation participation) {
        // this method assumes that the student git repository already exists (compare startProgrammingExercise) so steps 1, 2 and 5 are not necessary
        // Step 2a) create the build plan (based on the BASE build plan)
        participation = copyBuildPlan(participation);
        // Step 2b) configure the build plan (e.g. access right, hooks, etc.)
        participation = configureBuildPlan(participation);
        // Note: the repository webhook (step 1c) already exists, so we don't need to set it up again, the empty commit hook (step 2c) is also not necessary here
        // and must be handled by the calling method in case it would be necessary

        // If a graded participation gets reset after the due date set the state back to finished. Otherwise, the participation is initialized
        var dueDate = ExerciseDateService.getDueDate(participation);
        if (!participation.isPracticeMode() && dueDate.isPresent() && ZonedDateTime.now().isAfter(dueDate.get())) {
            participation.setInitializationState(InitializationState.FINISHED);
        }
        else {
            participation.setInitializationState(InitializationState.INITIALIZED);
        }
        if (participation.getInitializationDate() == null) {
            // only set the date if it was not set before (which should NOT be the case)
            participation.setInitializationDate(ZonedDateTime.now());
        }
        // Set both fields before persisting: saving twice in a row wrote the same detached entity through merge twice,
        // which cost two SELECTs and two UPDATEs for what is one row change.
        return programmingExerciseStudentParticipationRepository.saveAndFlush(participation);
    }

    /**
     * Copies the repository behind the source URI to create the repository of the given participation, unless the participation already has a repository.
     * The source URI, the branch and the additional files are provided as suppliers, so that they are only resolved when the repository actually needs to be
     * copied: resolving the source URI might involve repairing a broken template repository URI (see {@link #resolveTemplateRepositoryUri}), and the branch
     * and the online IDE configuration each need a query.
     *
     * @param programmingExercise     the programming exercise the participation belongs to
     * @param sourceUriSupplier       supplies the URI of the repository to copy from, only evaluated if the copy is actually performed
     * @param templateBranchSupplier  supplies the branch of the repository to copy from, only evaluated if the copy is actually performed
     * @param additionalFilesSupplier supplies files to add to the copy, such as the online IDE configuration, only evaluated if the copy is actually performed
     * @param participation           the participation for which the repository should be created
     * @return the updated participation
     */
    private ProgrammingExerciseStudentParticipation copyRepository(ProgrammingExercise programmingExercise, Supplier<LocalVCRepositoryUri> sourceUriSupplier,
            Supplier<String> templateBranchSupplier, Supplier<Map<String, byte[]>> additionalFilesSupplier, ProgrammingExerciseStudentParticipation participation) {
        // only execute this step if it has not yet been completed yet or if the repository uri is missing for some reason
        if (!participation.getInitializationState().hasCompletedState(InitializationState.REPO_COPIED) || participation.getVcsRepositoryUri() == null) {
            try (var reservation = programmingExercise.isExamExercise() ? null : liveSaveApi.map(api -> api.reserveParticipation(programmingExercise.getId())).orElse(null)) {
                LocalVCRepositoryUri sourceUri = sourceUriSupplier.get();
                if (sourceUri == null) {
                    // fail fast with a meaningful message instead of a NullPointerException deep in the git checkout (see issue #12840)
                    throw new VersionControlException("The source repository URI for copying the repository of participation " + participation.getId() + " of exercise "
                            + programmingExercise.getId() + " is missing");
                }
                final var projectKey = programmingExercise.getProjectKey();
                // An exam test run is flagged from its first insert, but its repository never carried the practice prefix. Its slug is told apart from the
                // graded one by the attempt instead, which copyRepositoryWithoutHistory appends. The build plan name has no attempt, so it keeps the prefix.
                // Course practice repositories already have a practice prefix. Keep their existing names without an attempt suffix.
                int repositoryAttempt = programmingExercise.isCourseExercise() && participation.isPracticeMode() ? 0 : participation.getAttempt();
                final var repoName = programmingExercise.isExamExercise() ? participation.getParticipantIdentifier()
                        : participation.addPracticePrefixIfTestRun(participation.getParticipantIdentifier());
                // NOTE: we have to get the repository slug of the template participation here, because not all exercises (in particular old ones) follow the naming conventions
                final var templateRepoName = uriService.getRepositorySlugFromRepositoryUri(sourceUri);
                VersionControlService vcs = versionControlService.orElseThrow();
                // old exercises may have no stored branch, their repositories use the default branch
                String templateBranch = StringUtils.defaultIfBlank(templateBranchSupplier.get(), defaultBranch);
                // the next action includes recovery, which means if the repository has already been copied, we simply retrieve the repository uri and do not copy it again
                // The course decides who authors the setup commit. Without a choice the author of the template's first commit is kept.
                PersonIdent setupCommitAuthor = courseConfigurationRepository.findInitialCommitAuthorByExerciseId(programmingExercise.getId())
                        .map(setting -> setting.toIdentity(gitService.getPlaceholderIdentity(), null)).orElse(null);
                var newRepoUri = vcs.copyRepositoryWithoutHistory(projectKey, templateRepoName, templateBranch, projectKey, repoName, repositoryAttempt,
                        new SetupCommit(additionalFilesSupplier.get(), setupCommitAuthor));
                // add the userInfo part to the repoUri only if the participation belongs to a single student (and not a team of students)
                if (participation.getStudent().isPresent()) {
                    newRepoUri = newRepoUri.withUser(participation.getParticipantIdentifier());
                }
                // After copying the repository, the new participation uses the default branch
                participation.setBranch(defaultBranch);
                participation.setRepositoryUri(newRepoUri.toString());
                participation.setInitializationState(InitializationState.REPO_COPIED);

                return saveProvisioningStep(participation);
            }
        }
        else {
            return participation;
        }
    }

    /**
     * Gets the files that configure the online IDE (EduIDE) for a student repository created from the template of the given exercise.
     * <p>
     * EduIDE only applies the level in the file to students who have not chosen a level themselves, so it sets where a student starts, not
     * where they have to stay.
     *
     * @param programmingExercise the exercise the student repository belongs to
     * @return the files by repository-relative path; empty unless the online IDE is allowed and an experience level was selected
     */
    private Map<String, byte[]> getOnlineIdeFiles(ProgrammingExercise programmingExercise) {
        if (!programmingExercise.isAllowOnlineIde()) {
            return Map.of();
        }
        OnlineIdeExperienceLevel level = programmingExerciseBuildConfigRepository.getOnlineIdeExperienceLevelByProgrammingExerciseId(programmingExercise.getId());
        if (level == null) {
            return Map.of();
        }
        return Map.of(OnlineIdeExperienceLevel.EDU_IDE_CONFIGURATION_PATH, level.toEduIdeConfiguration());
    }

    private ProgrammingExerciseStudentParticipation configureRepository(ProgrammingExerciseStudentParticipation participation) {
        if (!participation.getInitializationState().hasCompletedState(InitializationState.REPO_CONFIGURED)) {
            // do not allow the student to access the repository if this is an exam exercise that has not started yet
            if (participation.getParticipant() instanceof Team team && !Hibernate.isInitialized(team.getStudents())) {
                // eager load the team with students so their information can be used for the repository configuration
                participation.setParticipant(teamRepository.findWithStudentsByIdElseThrow(team.getId()));
            }
            participation.setInitializationState(InitializationState.REPO_CONFIGURED);
            return saveProvisioningStep(participation);
        }
        else {
            return participation;
        }
    }

    private ProgrammingExerciseStudentParticipation copyBuildPlan(ProgrammingExerciseStudentParticipation participation) {
        // only execute this step if it has not yet been completed yet or if the build plan id is missing for some reason
        if (!participation.getInitializationState().hasCompletedState(InitializationState.BUILD_PLAN_COPIED) || participation.getBuildPlanId() == null) {
            final var exercise = participation.getProgrammingExercise();
            final var planName = BuildPlanType.TEMPLATE.getName();
            final var username = participation.getParticipantIdentifier();
            final var buildProjectName = participation.getExercise().getCourseViaExerciseGroupOrCourseMember().getShortName().toUpperCase(Locale.ROOT) + " "
                    + participation.getExercise().getTitle();
            final var targetPlanName = participation.addPracticePrefixIfTestRun(username.toUpperCase(Locale.ROOT));
            // the next action includes recovery, which means if the build plan has already been copied, we simply retrieve the build plan id and do not copy it again
            final var buildPlanId = continuousIntegrationService.orElseThrow().copyBuildPlan(exercise, planName, exercise, buildProjectName, targetPlanName, true);
            participation.setBuildPlanId(buildPlanId);
            participation.setInitializationState(InitializationState.BUILD_PLAN_COPIED);
            return saveProvisioningStep(participation);
        }
        else {
            return participation;
        }
    }

    private ProgrammingExerciseStudentParticipation configureBuildPlan(ProgrammingExerciseStudentParticipation participation) {
        if (!participation.getInitializationState().hasCompletedState(InitializationState.BUILD_PLAN_CONFIGURED)) {
            try {
                continuousIntegrationService.orElseThrow().configureBuildPlan(participation);
            }
            catch (ContinuousIntegrationException ex) {
                // this means something with the configuration of the build plan is wrong.
                // we try to recover from typical edge cases by setting the initialization state back, so that the previous action (copy build plan) is tried again, when
                // the user again clicks on the start / resume exercise button.
                participation.setInitializationState(InitializationState.REPO_CONFIGURED);
                saveProvisioningStep(participation);
                // rethrow
                throw ex;
            }
            participation.setInitializationState(InitializationState.BUILD_PLAN_CONFIGURED);
            return saveProvisioningStep(participation);
        }
        else {
            return participation;
        }
    }

    /**
     * Ensures that all team students of a list of team participations are loaded from the database. If not, one database call for all participations is made to load the students.
     *
     * @param participations the team participations to load the students for
     */
    public void initializeTeamParticipations(List<StudentParticipation> participations) {
        List<Long> teamIds = new ArrayList<>();
        participations.forEach(participation -> {
            if (participation.getParticipant() instanceof Team team && !Hibernate.isInitialized(team.getStudents())) {
                teamIds.add(team.getId());
            }
        });
        if (teamIds.isEmpty()) {
            return;
        }
        Map<Long, Team> teamMap = teamRepository.findAllWithStudentsByIdIn(teamIds).stream().collect(Collectors.toMap(Team::getId, team -> team));
        participations.forEach(participation -> {
            if (participation.getParticipant() instanceof Team team) {
                team.setStudents(teamMap.get(team.getId()).getStudents());
            }
        });
    }

    /**
     * Get one participation (in any state) by its student and exercise.
     *
     * @param exercise the exercise for which to find a participation
     * @param student  the student whose participation to find
     * @return the participation of the given student and exercise in any state
     */
    public Optional<StudentParticipation> findOneByExerciseAndStudentAnyState(Exercise exercise, User student) {
        if (exercise.isTeamMode()) {
            Optional<Team> optionalTeam = teamRepository.findOneByExerciseIdAndUserId(exercise.getId(), student.getId());
            return optionalTeam.flatMap(team -> studentParticipationRepository.findOneByExerciseIdAndTeamId(exercise.getId(), team.getId()));
        }

        if (exercise.isPracticeExamExercise()) {
            return studentParticipationRepository.findFirstByExerciseIdAndStudentIdOrderByIdDesc(exercise.getId(), student.getId());
        }

        return studentParticipationRepository.findWithEagerExerciseContextByExerciseIdAndStudentId(exercise.getId(), student.getId());
    }

    /**
     * Get one graded participation (in any state) by its participant and exercise.
     *
     * @param exercise    the exercise for which to find a participation
     * @param participant the participant for which to find a participation
     * @return the graded participation of the given participant and exercise in any state
     */
    public Optional<StudentParticipation> findOneGradedByExerciseAndParticipant(Exercise exercise, Participant participant) {
        return findOneByExerciseAndParticipantAndTestRun(exercise, participant, false);
    }

    /**
     * Get one participation (in any state) by its participant and exercise, on the given side of the test run divide.
     * <p>
     * A team owns its participation rather than a user does, and a test run is always conducted by a single instructor,
     * so a team exercise only ever has the one participation and the flag does not narrow it further.
     *
     * @param exercise    the exercise for which to find a participation
     * @param participant the participant for which to find a participation
     * @param testRun     whether to look for the test run participation or for the graded one
     * @return the participation of the given participant and exercise in any state
     */
    public Optional<StudentParticipation> findOneByExerciseAndParticipantAndTestRun(Exercise exercise, Participant participant, boolean testRun) {
        if (participant instanceof User user) {
            return studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), user.getId(), testRun);
        }
        else if (participant instanceof Team team) {
            return studentParticipationRepository.findWithEagerSubmissionsAndTeamStudentsByExerciseIdAndTeamId(exercise.getId(), team.getId());
        }
        else {
            throw new Error("Unknown Participant type");
        }
    }

    /**
     * The attempt a new participation for this exercise and participant may take.
     * <p>
     * A test run and a graded participation need distinct attempts regardless of initialization state.
     * Prefer zero when available so the first exam repository keeps its original name without an attempt suffix.
     * <p>
     * Only the attempts of the other side are looked at. A participation of the requested side that already exists is found
     * by the lookup before this is called, so two overlapping starts of one side compute the same attempt here and the
     * second insert still violates the unique constraint, which hands it the row the first one created. Avoiding the
     * attempts of the same side as well would let the second start take the next free attempt and insert a duplicate.
     *
     * @param exercise         the exercise the participation belongs to
     * @param participant      the participant it belongs to
     * @param testRun          whether the new participation belongs to a test run
     * @param preferredAttempt the usual number for this kind of participation
     * @return the attempt to set on the new participation
     */
    private int firstFreeAttempt(Exercise exercise, Participant participant, boolean testRun, int preferredAttempt) {
        if (!(participant instanceof User user)) {
            // A team exercise has the one participation per team, and the constraint it is unique on names the team.
            return 0;
        }
        Set<Integer> attemptsInUse = studentParticipationRepository.findAttemptsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), user.getId(), !testRun);
        return attemptsInUse.contains(preferredAttempt) ? firstFreeAttempt(0, attemptsInUse::contains) : preferredAttempt;
    }

    private static int firstFreeAttempt(int start, IntPredicate occupied) {
        // Only wrap around to gaps after reaching the column limit.
        for (int offset = 0; offset <= MAX_ATTEMPT; offset++) {
            int attempt = (start + offset) % (MAX_ATTEMPT + 1);
            if (!occupied.test(attempt)) {
                return attempt;
            }
        }
        throw new IllegalStateException("No free participation attempt remains for this exercise");
    }

    /**
     * Get one practice participation (in any state) by its student and exercise. A practice participation always belongs to a single student, also in a team exercise.
     *
     * @param exercise the exercise for which to find a participation
     * @param student  the student for which to find a participation
     * @return the practice participation of the given student and exercise in any state
     */
    public Optional<StudentParticipation> findOnePracticeByExerciseAndParticipant(Exercise exercise, User student) {
        return studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), student.getId(), true);
    }

    /**
     * Get one participation (in any state) by its student and exercise with eager submissions.
     *
     * @param exercise the exercise for which to find a participation
     * @param student  the student whose participation to find
     * @return the participation of the given student and exercise with eager submissions in any state
     */
    public Optional<StudentParticipation> findOneByExerciseAndStudentWithEagerSubmissionsAnyState(Exercise exercise, User student) {
        if (exercise.isTeamMode()) {
            Optional<Team> optionalTeam = teamRepository.findOneByExerciseIdAndUserId(exercise.getId(), student.getId());
            return optionalTeam.flatMap(team -> studentParticipationRepository.findWithEagerSubmissionsAndTeamStudentsByExerciseIdAndTeamId(exercise.getId(), team.getId()));
        }
        // If exercise is a practice exam exercise we load the last participation, since there are multiple participations
        if (exercise.isPracticeExamExercise()) {
            return studentParticipationRepository.findLatestWithEagerSubmissionsByExerciseIdAndStudentId(exercise.getId(), student.getId());
        }
        // After the effective due date (respecting individual extensions), prefer the practice participation
        Optional<StudentParticipation> gradedParticipation = studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(),
                student.getId(), false);
        ZonedDateTime effectiveDueDate = gradedParticipation.filter(p -> p.getIndividualDueDate() != null).map(Participation::getIndividualDueDate).orElse(exercise.getDueDate());
        if (effectiveDueDate != null && ZonedDateTime.now().isAfter(effectiveDueDate)) {
            Optional<StudentParticipation> practiceParticipation = studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(),
                    student.getId(), true);
            if (practiceParticipation.isPresent()) {
                return practiceParticipation;
            }
        }
        // For regular exam exercises (not practice exams), if no graded participation was found,
        // fall back to looking for a test run participation. This handles the case where an
        // instructor performs a test run on a regular exam — their participation has testRun=true
        // but the exercise is not a practice exam exercise, so it isn't caught by the check above.
        // Without this fallback, submissions during test runs fail with a "no participation found" error.
        // We use findLatest... to deterministically return the most recent participation when
        // multiple test runs exist for the same exercise.
        if (gradedParticipation.isEmpty() && exercise.isExamExercise() && !exercise.isPracticeExamExercise()) {
            return studentParticipationRepository.findLatestWithEagerSubmissionsByExerciseIdAndStudentId(exercise.getId(), student.getId());
        }
        return gradedParticipation;
    }

    /**
     * The participation a submission should be saved against, as a projection rather than an entity.
     * <p>
     * Resolves as {@link #findOneByExerciseAndStudentWithEagerSubmissionsAnyState} does - team, practice exam, practice
     * after the effective due date, instructor test run - with one difference: for a team exercise, once the effective
     * due date has passed, this prefers the student's own practice participation over the team's, which that method
     * does not. It reads six columns instead of the participation
     * with its eager exercise, that exercise's course, and for an exam exercise the exercise group, its exam and the
     * exam's course. Nothing is turned back into an entity: the save writes the foreign key from the id, and the
     * response is mapped from these columns. A caller that needs the participation's submissions cannot use this.
     *
     * @param exercise the exercise the submission belongs to
     * @param student  the student submitting
     * @return the projected participation, or empty when the student has none
     */
    public Optional<StudentParticipationSubmitTargetDTO> findSubmitTargetByExerciseAndStudent(Exercise exercise, User student) {
        if (exercise.isTeamMode()) {
            Optional<StudentParticipationSubmitTargetDTO> teamParticipation = teamRepository.findOneByExerciseIdAndUserId(exercise.getId(), student.getId())
                    .flatMap(team -> studentParticipationRepository.findSubmitTargetByExerciseIdAndTeamId(exercise.getId(), team.getId()));
            return preferPracticeSubmitTargetAfterDueDate(exercise, student, teamParticipation);
        }
        return findSubmitTargetOfStudent(exercise, student);
    }

    /**
     * The participant a submit target belongs to, for the response that reports it.
     *
     * @param exercise the exercise the submission belongs to
     * @param student  the student submitting
     * @return the team for a team exercise, otherwise the student
     */
    public Participant findSubmitParticipant(Exercise exercise, User student) {
        if (exercise.isTeamMode()) {
            return teamRepository.findOneWithStudentsByExerciseIdAndUserId(exercise.getId(), student.getId()).orElse(null);
        }
        return student;
    }

    /**
     * The participant the participation behind a submit target belongs to, for the response that reports it.
     * <p>
     * A practice participation belongs to the student even in a team exercise, so only the graded one is reported with the team.
     *
     * @param exercise the exercise the submission belongs to
     * @param student  the student submitting
     * @param target   the projected participation the submission is saved against
     * @return the student for a practice participation, otherwise as {@link #findSubmitParticipant(Exercise, User)}
     */
    public Participant findSubmitParticipant(Exercise exercise, User student, StudentParticipationSubmitTargetDTO target) {
        return target.testRun() ? student : findSubmitParticipant(exercise, student);
    }

    /**
     * The projected participation of an individual student, before it is rebuilt.
     *
     * @param exercise the exercise the submission belongs to
     * @param student  the student submitting
     * @return the projection, or empty when the student has none
     */
    private Optional<StudentParticipationSubmitTargetDTO> findSubmitTargetOfStudent(Exercise exercise, User student) {
        if (exercise.isPracticeExamExercise()) {
            return studentParticipationRepository.findLatestSubmitTargetByExerciseIdAndStudentId(exercise.getId(), student.getId());
        }
        Optional<StudentParticipationSubmitTargetDTO> gradedParticipation = studentParticipationRepository.findSubmitTargetByExerciseIdAndStudentIdAndTestRun(exercise.getId(),
                student.getId(), false);
        Optional<StudentParticipationSubmitTargetDTO> selectedParticipation = preferPracticeSubmitTargetAfterDueDate(exercise, student, gradedParticipation);
        if (selectedParticipation.isEmpty() && exercise.isExamExercise() && !exercise.isPracticeExamExercise()) {
            return studentParticipationRepository.findLatestSubmitTargetByExerciseIdAndStudentId(exercise.getId(), student.getId());
        }
        return selectedParticipation;
    }

    /** Prefers the student's own practice target after the effective deadline, including for a graded team target. */
    private Optional<StudentParticipationSubmitTargetDTO> preferPracticeSubmitTargetAfterDueDate(Exercise exercise, User student,
            Optional<StudentParticipationSubmitTargetDTO> gradedParticipation) {
        ZonedDateTime effectiveDueDate = gradedParticipation.map(StudentParticipationSubmitTargetDTO::individualDueDate).orElse(exercise.getDueDate());
        if (effectiveDueDate != null && ZonedDateTime.now().isAfter(effectiveDueDate)) {
            Optional<StudentParticipationSubmitTargetDTO> practiceParticipation = studentParticipationRepository
                    .findSubmitTargetByExerciseIdAndStudentIdAndTestRun(exercise.getId(), student.getId(), true);
            if (practiceParticipation.isPresent()) {
                return practiceParticipation;
            }
        }
        return gradedParticipation;
    }

    /**
     * Get all exercise participations belonging to exercise and student.
     *
     * @param exercise  the exercise
     * @param studentId the id of student
     * @return the list of exercise participations belonging to exercise and student
     */
    public List<DetailedParticipationDTO> findStudentDetails(ExerciseFieldsDTO exercise, Long studentId) {
        List<StudentDetailRowDTO> rows = studentParticipationRepository.findDetailRowsByExerciseIdAndStudentId(exercise.id(), studentId, exercise.isTeamMode());
        Set<Long> submissionIds = rows.stream().map(StudentDetailRowDTO::submissionId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, List<DetailedResultDTO>> results = visibleResults(exercise, submissionIds).stream()
                .collect(Collectors.groupingBy(VisibleResult::submissionId, Collectors.mapping(VisibleResult::result, Collectors.toUnmodifiableList())));

        return groupByParticipation(rows).stream().map(rowsOfParticipation -> {
            StudentDetailRowDTO first = rowsOfParticipation.getFirst();
            ParticipantTeamDTO team = first.team() == null ? null : ParticipantTeamDTO.of(first.team(), first.viewer(), first.teamOwner());
            List<DetailedSubmissionDTO> submissions = rowsOfParticipation.stream().map(StudentDetailRowDTO::submission).filter(Objects::nonNull)
                    .map(submission -> DetailedSubmissionDTO.of(submission, first.row().participation().initializationDate(), null,
                            results.getOrDefault(submission.submission().id(), List.of())))
                    .toList();
            return DetailedParticipationDTO.withSubmissions(first.row(), first.viewer(), team, submissions);
        }).toList();
    }

    private static Collection<List<StudentDetailRowDTO>> groupByParticipation(List<StudentDetailRowDTO> rows) {
        Map<Long, List<StudentDetailRowDTO>> rowsByParticipation = rows.stream()
                .collect(Collectors.groupingBy(row -> row.row().participation().id(), LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        return rowsByParticipation.values();
    }

    /**
     * Finds the graded participations of a user in a programming exercise with the latest result.
     * <p>
     * Only the submission of the latest result and the submissions without any result are reported.
     *
     * @param exerciseId the id of the programming exercise
     * @param userId     the id of the user
     * @return the participation of the user, or an empty list
     */
    public List<ProgrammingExerciseStudentParticipationDTO> findProgrammingParticipationsWithLatestResult(long exerciseId, long userId) {
        List<StudentDetailRowDTO> rows = studentParticipationRepository.findDetailRowsByExerciseIdAndStudentId(exerciseId, userId, false).stream()
                .filter(row -> !row.row().participation().testRun()).toList();
        return groupByParticipation(rows).stream().map(rowsOfParticipation -> {
            List<SubmissionRowDTO> submissions = rowsOfParticipation.stream().map(StudentDetailRowDTO::submission).filter(Objects::nonNull).map(SubmissionDetailRowDTO::submission)
                    .toList();
            List<SubmissionResultRowDTO> results = submissions.isEmpty() ? List.of()
                    : submissionRepository.findResultRowsBySubmissionIds(submissions.stream().map(SubmissionRowDTO::id).toList());
            Set<Long> assessedSubmissionIds = results.stream().map(SubmissionResultRowDTO::submissionId).collect(Collectors.toSet());
            // the results are ordered by id
            List<SubmissionResultRowDTO> latestResult = results.isEmpty() ? List.of() : List.of(results.getLast());
            List<ProgrammingSubmissionWithResultsDTO> submissionDTOs = submissions.stream()
                    .filter(submission -> !assessedSubmissionIds.contains(submission.id()) || submission.id() == latestResult.getFirst().submissionId())
                    .map(submission -> ProgrammingSubmissionWithResultsDTO.of(submission, assessedSubmissionIds.contains(submission.id()) ? latestResult : List.of())).toList();
            return ProgrammingExerciseStudentParticipationDTO.of(rowsOfParticipation.getFirst().row().participation(), null, submissionDTOs);
        }).toList();
    }

    // Match Exercise.filterResultsForStudents and the quiz and programming overrides. Never select assessors.
    private List<VisibleResult> visibleResults(ExerciseFieldsDTO exercise, Set<Long> submissionIds) {
        if (submissionIds.isEmpty()) {
            return List.of();
        }
        if (exercise.type() == ExerciseType.QUIZ) {
            return QuizExercise.isQuizEnded(exercise.dueDate()) ? studentParticipationRepository.findVisibleResults(submissionIds, true, false, false, false) : List.of();
        }
        boolean completed = ExerciseDateService.isAfterAssessmentDueDate(exercise.assessmentDueDate());
        boolean automatic = !completed && exercise.type() == ExerciseType.PROGRAMMING;
        boolean athena = !completed && (exercise.type() == ExerciseType.TEXT || exercise.type() == ExerciseType.MODELING);
        return completed || automatic || athena ? studentParticipationRepository.findVisibleResults(submissionIds, false, completed, automatic, athena) : List.of();
    }

    /**
     * What the exam submission gate needs to know about a student's participations in an exercise, without loading the
     * participation entity and the whole exercise graph that hangs off it.
     *
     * @param exercise  the exercise
     * @param studentId the id of the student
     * @return one row per participation of that student, or of their team for a team exercise
     */
    public List<ExamSubmissionGateDTO> findExamSubmissionGate(Exercise exercise, long studentId) {
        if (exercise.isTeamMode()) {
            return teamRepository.findOneByExerciseIdAndUserId(exercise.getId(), studentId)
                    .map(team -> studentParticipationRepository.findExamSubmissionGateByExerciseIdAndTeamId(exercise.getId(), team.getId())).orElse(List.of());
        }
        return studentParticipationRepository.findExamSubmissionGateByExerciseIdAndStudentId(exercise.getId(), studentId);
    }

    /**
     * Retrieves a StudentParticipation with its latest Submission and associated Result.
     *
     * @param participationId The unique identifier of the participation to retrieve.
     * @return A StudentParticipation object containing the latest submission and result.
     * @throws EntityNotFoundException If no StudentParticipation is found with the given ID.
     */
    public StudentParticipation findExerciseParticipationWithLatestSubmissionAndResultElseThrow(Long participationId) throws EntityNotFoundException {
        Optional<Participation> participation = participationRepository.findByIdWithLatestSubmissionAndResult(participationId);
        if (participation.isEmpty() || !(participation.get() instanceof StudentParticipation studentParticipation)) {
            throw new EntityNotFoundException("No exercise participation found with id " + participationId);
        }
        return studentParticipation;
    }

    /**
     * Updates the individual due date for each given participation.
     * <p>
     * Only sets individual due dates if the exercise has a due date and the
     * individual due date is after this regular due date.
     *
     * @param exercise       the {@code participations} belong to.
     * @param participations for which the individual due date should be updated.
     * @return all participations where the individual due date actually changed.
     */
    public List<StudentParticipation> updateIndividualDueDates(final Exercise exercise, final List<StudentParticipation> participations) {
        final List<StudentParticipation> changedParticipations = new ArrayList<>();

        for (final StudentParticipation toBeUpdated : participations) {
            final Optional<StudentParticipation> optionalOriginalParticipation = studentParticipationRepository.findById(toBeUpdated.getId());
            if (optionalOriginalParticipation.isEmpty()) {
                continue;
            }
            final StudentParticipation originalParticipation = optionalOriginalParticipation.get();

            // individual due dates can only exist if the exercise has a due date
            // they also have to be after the exercise due date
            final ZonedDateTime newIndividualDueDate;
            if (exercise.getDueDate() == null || (toBeUpdated.getIndividualDueDate() != null && toBeUpdated.getIndividualDueDate().isBefore(exercise.getDueDate()))) {
                newIndividualDueDate = null;
            }
            else {
                newIndividualDueDate = toBeUpdated.getIndividualDueDate();
            }

            if (!Objects.equals(originalParticipation.getIndividualDueDate(), newIndividualDueDate)) {
                originalParticipation.setIndividualDueDate(newIndividualDueDate);
                changedParticipations.add(originalParticipation);
            }
        }

        return changedParticipations;
    }

    /**
     * Updates individual due dates for participations based on DTOs.
     * Similar to updateIndividualDueDates but accepts DTOs instead of entities.
     *
     * @param exercise       the exercise the participations belong to.
     * @param dueDateUpdates the DTOs containing participation IDs and new individual due dates.
     * @return all participations where the individual due date actually changed.
     */
    public List<StudentParticipation> updateIndividualDueDatesFromDTOs(final Exercise exercise, final List<ParticipationDueDateUpdateDTO> dueDateUpdates) {
        final List<StudentParticipation> changedParticipations = new ArrayList<>();

        for (final ParticipationDueDateUpdateDTO dto : dueDateUpdates) {
            final Optional<StudentParticipation> optionalOriginalParticipation = studentParticipationRepository.findById(dto.id());
            if (optionalOriginalParticipation.isEmpty()) {
                continue;
            }
            final StudentParticipation originalParticipation = optionalOriginalParticipation.get();
            // the exercise id of the DTO is only compared with the path, so the participation itself must belong to the exercise
            if (!exercise.getId().equals(originalParticipation.getExercise().getId())) {
                continue;
            }

            final ZonedDateTime newIndividualDueDate;
            if (exercise.getDueDate() == null || (dto.individualDueDate() != null && dto.individualDueDate().isBefore(exercise.getDueDate()))) {
                newIndividualDueDate = null;
            }
            else {
                newIndividualDueDate = dto.individualDueDate();
            }

            if (!Objects.equals(originalParticipation.getIndividualDueDate(), newIndividualDueDate)) {
                originalParticipation.setIndividualDueDate(newIndividualDueDate);
                changedParticipations.add(originalParticipation);
            }
        }

        return changedParticipations;
    }

    /**
     * Returns a paginated list of {@link ParticipationManagementDTO} for the participation management view.
     * <p>
     * This method performs a three-step query:
     * 1. ID query — paginated, filtered participation IDs via Criteria API (no expensive LEFT JOINs)
     * 2. Data query — loads full entity data and the newest results for the page-sized set of IDs (FETCH JOINs, bounded)
     * 3. DTO mapping — maps entities to flat DTOs for the REST response
     *
     * @param exercise        the exercise to query
     * @param search          search parameters including pagination, sorting, search term, and filter
     * @param filters         validated filter selections
     * @param scoreRangeLower the optional lower bound of the score range in percent
     * @param scoreRangeUpper the optional upper bound of the score range in percent
     * @return a page of ParticipationManagementDTO
     */
    public Page<ParticipationManagementDTO> findParticipationsForExercise(Exercise exercise, PagedSearchDTO search, Set<ParticipationFilter> filters,
            @Nullable Integer scoreRangeLower, @Nullable Integer scoreRangeUpper) {
        Pageable pageable = PageRequest.of(search.page(), search.pageSize());
        boolean teamMode = exercise.isTeamMode();

        ZonedDateTime stuckBuildCutoff = null;
        if (filters.contains(ParticipationFilter.FAILED) && exercise instanceof ProgrammingExercise) {
            int timeoutSeconds = programmingExerciseRepository.findBuildTimeoutSecondsByExerciseId(exercise.getId()).filter(t -> t > 0).orElse(120);
            stuckBuildCutoff = ZonedDateTime.now().minusSeconds(timeoutSeconds);
        }

        Page<Long> idPage = studentParticipationRepository.findParticipationIdsForManagement(exercise.getId(), teamMode, search, filters, scoreRangeLower, scoreRangeUpper,
                stuckBuildCutoff, pageable);

        List<Long> ids = idPage.getContent();
        if (ids.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, idPage.getTotalElements());
        }

        Map<Long, ParticipationRowDTO> participationById = studentParticipationRepository.findRowsByIds(ids).stream()
                .collect(Collectors.toMap(ParticipationRowDTO::id, Function.identity()));
        Set<Long> teamIds = participationById.values().stream().map(ParticipationRowDTO::teamId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, List<UserNameAndLoginDTO>> membersByTeamId = teamIds.isEmpty() ? Map.of()
                : teamRepository.findMembersByTeamIds(teamIds).stream().collect(Collectors.groupingBy(TeamMemberRowDTO::teamId,
                        Collectors.mapping(member -> new UserNameAndLoginDTO(member.login(), member.firstName(), member.lastName()), Collectors.toCollection(ArrayList::new))));
        Map<Long, LatestSubmissionRowDTO> latestSubmissions = studentParticipationRepository.findLatestSubmissionRowsByIds(ids).stream()
                .collect(Collectors.toMap(LatestSubmissionRowDTO::participationId, Function.identity()));

        Set<Long> submissionIds = latestSubmissions.values().stream().map(LatestSubmissionRowDTO::id).collect(Collectors.toSet());
        Map<Long, ManagementResult> resultBySubmissionId = Map.of();
        // The assessment actions are rendered per correction round, so they need one entry per round on top of the
        // newest result the score columns are built from.
        Map<Long, List<CorrectionRoundResultDTO>> correctionRoundResultsBySubmissionId = Map.of();
        if (!submissionIds.isEmpty()) {
            var results = resultRepository.findLatestResultsWithAssessmentNoteBySubmissionIds(submissionIds);
            resultBySubmissionId = results.stream().collect(Collectors.toMap(ManagementResult::submissionId, Function.identity()));
            correctionRoundResultsBySubmissionId = resultRepository.findCorrectionRoundResultsBySubmissionIds(submissionIds).stream()
                    .collect(Collectors.groupingBy(CorrectionRoundResultDTO::submissionId));
        }

        Map<Long, Integer> submissionCountMap = studentParticipationRepository.countSubmissionsPerParticipationByIdsAsMap(ids);

        final Map<Long, ManagementResult> finalResultMap = resultBySubmissionId;
        final Map<Long, List<CorrectionRoundResultDTO>> finalCorrectionRoundResults = correctionRoundResultsBySubmissionId;
        List<ParticipationManagementDTO> dtos = ids.stream().map(participationById::get).filter(Objects::nonNull)
                .map(participation -> mapToManagementDTO(participation, exercise.getExerciseType(), latestSubmissions.get(participation.id()),
                        participation.teamId() == null ? null : membersByTeamId.getOrDefault(participation.teamId(), List.of()), submissionCountMap, finalResultMap,
                        finalCorrectionRoundResults))
                .toList();

        return new PageImpl<>(dtos, pageable, idPage.getTotalElements());
    }

    private ParticipationManagementDTO mapToManagementDTO(ParticipationRowDTO participation, ExerciseType exerciseType, @Nullable LatestSubmissionRowDTO latestSubmission,
            @Nullable List<UserNameAndLoginDTO> teamStudents, Map<Long, Integer> submissionCountMap, Map<Long, ManagementResult> resultBySubmissionId,
            Map<Long, List<CorrectionRoundResultDTO>> correctionRoundResultsBySubmissionId) {
        Long submissionId = latestSubmission != null ? latestSubmission.id() : null;
        Boolean buildFailed = latestSubmission != null && exerciseType == ExerciseType.PROGRAMMING ? Boolean.TRUE.equals(latestSubmission.buildFailed()) : null;

        // A draft manual assessment still needs the instructor's confirmation before a rebuild, even while a new build is running.
        Boolean lastResultIsManual = null;
        if (latestSubmission != null && latestSubmission.latestResultType() != null) {
            lastResultIsManual = latestSubmission.latestResultType() != AssessmentType.AUTOMATIC && latestSubmission.latestResultType() != AssessmentType.AUTOMATIC_ATHENA;
        }

        // Newest completed non-Athena result of the latest submission, which the score columns describe
        ManagementResult latestResult = submissionId != null ? resultBySubmissionId.get(submissionId) : null;
        ZonedDateTime completionDate = latestResult != null ? latestResult.completionDate() : null;
        Long durationInSeconds = null;
        boolean durationUnknown = exerciseType == ExerciseType.QUIZ && participation.testRun();
        if (!durationUnknown && completionDate != null && participation.initializationDate() != null) {
            durationInSeconds = Duration.between(participation.initializationDate(), completionDate).getSeconds();
        }

        int submissionCount = submissionCountMap.getOrDefault(participation.id(), 0);
        List<CorrectionRoundResultDTO> correctionRoundResults = submissionId != null ? correctionRoundResultsBySubmissionId.getOrDefault(submissionId, List.of()) : List.of();

        return new ParticipationManagementDTO(participation.id(), participation.initializationState(), participation.initializationDate(), submissionCount,
                participation.participantName(), participation.participantIdentifier(), participation.studentId(), participation.studentLogin(), participation.teamId(),
                teamStudents, participation.testRun(), participation.presentationScore(), participation.individualDueDate(), participation.buildPlanId(),
                participation.repositoryUri(), buildFailed, lastResultIsManual, submissionId, latestResult != null ? latestResult.id() : null,
                latestResult != null ? latestResult.score() : null, latestResult != null ? latestResult.successful() : null, completionDate,
                latestResult != null ? latestResult.assessmentType() : null, latestResult != null ? latestResult.note() : null, durationInSeconds,
                latestResult != null ? latestResult.testCaseCount() : null, latestResult != null ? latestResult.passedTestCaseCount() : null,
                latestResult != null ? latestResult.codeIssueCount() : null, correctionRoundResults);
    }

    /**
     * Returns participant identity data for all participations in the given exercise.
     *
     * @param exercise the exercise to query
     * @return list of {@link ParticipationNameExportDTO}, one per participation
     */
    public List<ParticipationNameExportDTO> getParticipationNamesForExport(Exercise exercise) {
        if (!exercise.isTeamMode()) {
            return studentParticipationRepository.findStudentNamesByExerciseId(exercise.getId()).stream()
                    .map(student -> new ParticipationNameExportDTO(student.name(), student.login(), null)).toList();
        }

        var rowsByParticipation = studentParticipationRepository.findTeamNamesByExerciseId(exercise.getId()).stream()
                .collect(Collectors.groupingBy(TeamParticipationNameRowDTO::participationId));
        return rowsByParticipation.values().stream().map(rows -> {
            var team = rows.getFirst();
            List<String> studentNames = rows.stream().map(TeamParticipationNameRowDTO::studentName).filter(Objects::nonNull).sorted().toList();
            return new ParticipationNameExportDTO(team.teamName(), team.teamShortName(), studentNames);
        }).toList();
    }

    private ProgrammingExerciseStudentParticipation saveProvisioningStep(ProgrammingExerciseStudentParticipation participation) {
        // A new practice attempt has no earlier submissions. Keep its instance and persist the fields changed by
        // provisioning without merging its exercise, exam and course again at every Git and build-plan step.
        if (participation.getInitializationDate() == null && participation.getExercise().isPracticeExamExercise()) {
            int updated = programmingExerciseStudentParticipationRepository.updatePracticeProvisioning(participation.getId(), participation.getRepositoryUri(),
                    participation.getBranch(), participation.getBuildPlanId(), participation.getInitializationState());
            if (updated != 1) {
                throw new IllegalStateException("Practice participation disappeared during setup: " + participation.getId());
            }
            return participation;
        }
        return programmingExerciseStudentParticipationRepository.saveAndFlush(participation);
    }
}

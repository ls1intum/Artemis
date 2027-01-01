package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;

import org.eclipse.jgit.api.errors.GitAPIException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

/**
 * Service for managing programming exercise repositories and participations
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class RepositoryParticipationService {

    private static final Logger log = LoggerFactory.getLogger(RepositoryParticipationService.class);

    private final ParticipationRepository participationRepository;

    private final GitService gitService;

    private final UserRepository userRepository;

    private final RepositoryAccessService repositoryAccessService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final RepositoryService repositoryService;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final RateLimitService rateLimitService;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ExerciseDateService exerciseDateService;

    /**
     * Constructor for the RepositoryParticipationService.
     *
     * @param participationRepository         the participation repository
     * @param gitService                      the git service
     * @param userRepository                  the user repository
     * @param repositoryAccessService         the repository access service
     * @param programmingExerciseRepository   the programming exercise repository
     * @param repositoryService               the repository service used to read file contents
     * @param programmingSubmissionRepository the programming submission repository
     * @param rateLimitService                the service that counts the commits of a user
     * @param studentParticipationRepository  the student participation repository
     * @param exerciseDateService             the service that checks the due dates of participations
     */
    public RepositoryParticipationService(ParticipationRepository participationRepository, GitService gitService, UserRepository userRepository,
            RepositoryAccessService repositoryAccessService, ProgrammingExerciseRepository programmingExerciseRepository, RepositoryService repositoryService,
            ProgrammingSubmissionRepository programmingSubmissionRepository, RateLimitService rateLimitService, StudentParticipationRepository studentParticipationRepository,
            ExerciseDateService exerciseDateService) {
        this.rateLimitService = rateLimitService;
        this.participationRepository = participationRepository;
        this.gitService = gitService;
        this.userRepository = userRepository;
        this.repositoryAccessService = repositoryAccessService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.repositoryService = repositoryService;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.exerciseDateService = exerciseDateService;
    }

    /**
     * Returns the files of the participation's repository as they are in its latest commit, read directly from the bare
     * repository.
     * <p>
     * Reading the bare repository in place is what makes this cheap. Checking the working copy out on the server
     * instead costs a clone, a pull and disk space on every single request, which is only worth paying when
     * uncommitted changes made through the online editor have to be visible.
     * <p>
     * Binary files are never included, because the content is returned as a {@link String}.
     *
     * @param participation the participation whose repository files are requested
     * @return a map of file path to file content, empty if the repository has no commit yet
     */
    public Map<String, String> getFilesContentFromLastCommit(ProgrammingExerciseParticipation participation) {
        try {
            return repositoryService.getFilesContentFromBareRepositoryForLastCommit(participation.getVcsRepositoryUri());
        }
        catch (IOException e) {
            // Log the cause before it is replaced by a generic 500, otherwise the JGit or filesystem stack trace is lost.
            log.error("Could not read the repository files of participation {} from the bare repository", participation.getId(), e);
            throw new InternalServerErrorException("Could not retrieve the repository files content for participation " + participation.getId());
        }
    }

    /**
     * What the plagiarism view shows for a participation: the participation and the compared commit, or no commit if the live repository is shown.
     *
     * @param participation the participation whose repository is shown
     * @param commitHash    the hash of the compared commit, null for the live repository
     */
    public record PlagiarismViewTarget(ProgrammingExerciseParticipation participation, @Nullable String commitHash) {
    }

    /**
     * Checks the access to the plagiarism view of the given participation and determines which state of the repository is shown.
     *
     * @param participationId        the id of the participation to retrieve the repository for
     * @param plagiarismSubmissionId the id of the compared submission the student looks at, so that the state of that comparison is shown; null considers all
     *                                   comparisons of the case of the student
     * @return the participation and the compared commit, the commit is null if the live repository is shown
     * @throws AccessForbiddenException if the user does not have access to the repository
     */
    public PlagiarismViewTarget resolvePlagiarismViewTarget(Long participationId, @Nullable Long plagiarismSubmissionId) throws AccessForbiddenException {
        Participation participation = participationRepository.findByIdElseThrow(participationId);

        if (!(participation instanceof ProgrammingExerciseParticipation programmingParticipation)) {
            throw new IllegalArgumentException("Participation is not a programming exercise participation");
        }

        User user = userRepository.getUserWithAuthorities();
        boolean liveAccess = repositoryAccessService.checkHasAccessToPlagiarismSubmission(programmingParticipation, user, RepositoryActionType.READ);
        if (liveAccess) {
            return new PlagiarismViewTarget(programmingParticipation, null);
        }
        if (isRepositoryOfOtherStudent(participation, user) && isOwnSubmissionPeriodOpen(participation.getExercise(), user)) {
            throw new AccessForbiddenException("The submission period of the student for this exercise is not over yet.");
        }
        String comparedCommitHash = findComparedCommitHash(programmingParticipation, user.getLogin(), plagiarismSubmissionId)
                .orElseThrow(() -> new AccessForbiddenException("The compared state of this repository is not available."));
        return new PlagiarismViewTarget(programmingParticipation, comparedCommitHash);
    }

    private static boolean isRepositoryOfOtherStudent(Participation participation, User user) {
        return !(participation instanceof StudentParticipation studentParticipation) || !studentParticipation.isOwnedBy(user);
    }

    /**
     * Whether the student may still submit to the exercise. The access check only looks at the due date of the compared participation, but a student with an
     * individual due date must not see the code of another student before the own submission period is over.
     */
    private boolean isOwnSubmissionPeriodOpen(Exercise exercise, User student) {
        return studentParticipationRepository.findLatestSubmitTargetsByExerciseIdAndStudentId(exercise.getId(), student.getId(), Pageable.unpaged()).stream()
                .anyMatch(ownParticipation -> !ownParticipation.testRun() && !exerciseDateService.isAfterDueDate(exercise, ownParticipation, student));
    }

    /**
     * Finds the commit that was compared for the participation. Results created before the commit was stored fall back to the latest commit that was submitted
     * not later than the creation of the result, both dates are recorded by the server. Only the comparisons of the plagiarism case of the student are considered.
     */
    private Optional<String> findComparedCommitHash(ProgrammingExerciseParticipation programmingParticipation, String studentLogin, @Nullable Long plagiarismSubmissionId) {
        Optional<String> stored = repositoryAccessService.findStoredComparedCommitHash(programmingParticipation, studentLogin, plagiarismSubmissionId);
        if (stored.isPresent()) {
            return stored;
        }
        return repositoryAccessService.findComparisonCreatedDate(programmingParticipation, studentLogin, plagiarismSubmissionId)
                .flatMap(createdDate -> programmingSubmissionRepository
                        .findCommitHashesSubmittedUntil(programmingParticipation.getId(), ZonedDateTime.ofInstant(createdDate, ZoneId.systemDefault()), Pageable.ofSize(1)).stream()
                        .findFirst());
    }

    /**
     * Get the repository for the given participation from the git service.
     *
     * @param pullOnGet                whether to pull the repository before returning it
     * @param programmingParticipation the participation to retrieve the repository for
     * @return the repository for the given participation
     * @throws GitAPIException if the repository could not be accessed
     */
    public Repository getRepositoryFromGitService(boolean pullOnGet, ProgrammingExerciseParticipation programmingParticipation) throws GitAPIException {
        var repositoryUri = programmingParticipation.getVcsRepositoryUri();
        String branch = programmingParticipation instanceof ProgrammingExerciseStudentParticipation studentParticipation ? studentParticipation.getBranch()
                : programmingExerciseRepository.findBranchByExerciseId(programmingParticipation.getExercise().getId());
        return gitService.getOrCheckoutRepository(repositoryUri, pullOnGet, branch, false);
    }

    /**
     * Every commit of the online editor starts a build, so commits into a student repository share the budget of the manual build per signed-in user.
     * Commits into the template and solution repositories are not counted.
     *
     * @param participationId the id of the participation whose repository receives the commit
     */
    public void checkCommitBudgetElseThrow(long participationId) {
        if (participationRepository.findById(participationId).filter(participation -> !(participation instanceof ProgrammingExerciseStudentParticipation)).isPresent()) {
            return;
        }
        rateLimitService.enforceBudgetOfUser(userRepository.getCurrentUserLogin(), RateLimitType.PROGRAMMING_BUILD_TRIGGER);
    }
}

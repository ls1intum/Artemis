package de.tum.cit.aet.artemis.programming.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.util.TestEntityStore;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.util.LocalVCRepositoryTestService;
import de.tum.cit.aet.artemis.programming.domain.AbstractBaseProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPlanType;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseStudentParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.TemplateProgrammingExerciseParticipationTestRepository;

@Service
@Profile(SPRING_PROFILE_TEST)
@Lazy
public class ProgrammingExerciseParticipationUtilService {

    @Autowired
    private ProgrammingExerciseStudentParticipationTestRepository programmingExerciseStudentParticipationTestRepository;

    @Autowired
    private TeamRepository teamRepositoryForParticipationLookup;

    @Autowired
    private UserTestRepository userRepositoryForParticipationLookup;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Autowired
    private TemplateProgrammingExerciseParticipationTestRepository templateProgrammingExerciseParticipationTestRepo;

    @Autowired
    private SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepo;

    @Autowired
    private LocalVCRepositoryTestService localVCRepositoryTestService;

    @Autowired
    private ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    @Autowired
    private TestEntityStore testEntityStore;

    @Value("${artemis.version-control.url}")
    protected URI localVCBaseUri;

    /**
     * Finds the participation a student has in a programming exercise, by their login.
     * <p>
     * Lives here rather than in {@code ProgrammingExerciseParticipationService} because only tests look a
     * participation up by login: the server always has the student's id by the time it needs one, and selecting on the
     * joined user row makes the database read every participation of the exercise.
     *
     * @param exercise the exercise the participation belongs to
     * @param username the student's login
     * @return the participation
     * @throws EntityNotFoundException if the student has no participation in that exercise
     */
    @NonNull
    public ProgrammingExerciseStudentParticipation findStudentParticipationByExerciseAndStudentLogin(Exercise exercise, String username) {
        Optional<ProgrammingExerciseStudentParticipation> participation;
        if (exercise.isTeamMode()) {
            // The team lookup is by id, like everywhere else; only this helper starts from a login, so it resolves one.
            Optional<Team> optionalTeam = userRepositoryForParticipationLookup.findOneByLogin(username)
                    .flatMap(student -> teamRepositoryForParticipationLookup.findOneByExerciseIdAndUserId(exercise.getId(), student.getId()));
            participation = optionalTeam.flatMap(team -> programmingExerciseStudentParticipationTestRepository.findByExerciseIdAndTeamId(exercise.getId(), team.getId()));
        }
        else {
            participation = programmingExerciseStudentParticipationTestRepository.findByExerciseIdAndStudentLogin(exercise.getId(), username);
        }
        if (participation.isEmpty()) {
            throw new EntityNotFoundException("participation could not be found by exerciseId " + exercise.getId() + " and user " + username);
        }
        return participation.get();
    }

    /**
     * @param exercise the exercise the participations belong to
     * @param username the student's login
     * @return every participation the student has in that exercise, graded and practice
     */
    @NonNull
    public List<ProgrammingExerciseStudentParticipation> findStudentParticipationsByExerciseAndStudentLogin(Exercise exercise, String username) {
        return programmingExerciseStudentParticipationTestRepository.findAllByExerciseIdAndStudentLogin(exercise.getId(), username);
    }

    /**
     * Adds a template participation and its repository to a stored programming exercise.
     *
     * @param exercise The exercise to which the template participation should be added.
     * @return The programming exercise to which a participation was added.
     */
    public ProgrammingExercise addTemplateParticipationForProgrammingExercise(ProgrammingExercise exercise) {
        return testEntityStore.inOneTransaction(() -> {
            var participation = storeTemplateParticipation(exercise, findOrCreateTemplateParticipation(exercise));
            ProgrammingExercise storedExercise = programmingExerciseRepository.save(exercise);
            participation.setProgrammingExercise(storedExercise);
            return storedExercise;
        });
    }

    /**
     * Adds a solution participation and its repository to a stored programming exercise. The tests repository is created as well: it has no participation of its own, but the
     * exercise points at it.
     *
     * @param exercise The exercise to which the solution participation should be added.
     * @return The programming exercise to which a participation was added.
     */
    public ProgrammingExercise addSolutionParticipationForProgrammingExercise(ProgrammingExercise exercise) {
        return testEntityStore.inOneTransaction(() -> {
            var participation = storeSolutionParticipation(exercise, findOrCreateSolutionParticipation(exercise));
            ProgrammingExercise storedExercise = programmingExerciseRepository.save(exercise);
            participation.setProgrammingExercise(storedExercise);
            return storedExercise;
        });
    }

    /**
     * Adds the template and the solution participation with their repositories to a stored programming exercise. This saves the exercise only once, which matters because saving a
     * stored exercise first reads all of its collections.
     *
     * @param exercise The exercise to which the participations should be added.
     * @return The programming exercise to which the participations were added.
     */
    public ProgrammingExercise addTemplateAndSolutionParticipation(ProgrammingExercise exercise) {
        return testEntityStore.inOneTransaction(() -> {
            var templateParticipation = storeTemplateParticipation(exercise, findOrCreateTemplateParticipation(exercise));
            var solutionParticipation = storeSolutionParticipation(exercise, findOrCreateSolutionParticipation(exercise));
            ProgrammingExercise storedExercise = programmingExerciseRepository.save(exercise);
            templateParticipation.setProgrammingExercise(storedExercise);
            solutionParticipation.setProgrammingExercise(storedExercise);
            return storedExercise;
        });
    }

    /**
     * Stores a new programming exercise with its settings, its build configuration, its template and solution participation and their repositories. The participations name
     * their exercise, so the exercise is stored first and does not have to be saved again.
     *
     * @param newExercise The exercise, which must not be stored yet.
     * @param buildConfig The build configuration of the exercise, which must not be stored yet either.
     * @return The given exercise, which is stored now.
     */
    public ProgrammingExercise storeWithParticipations(ProgrammingExercise newExercise, ProgrammingExerciseBuildConfig buildConfig) {
        return testEntityStore.inOneTransaction(() -> {
            ProgrammingExercise storedExercise = testEntityStore.store(newExercise);
            storeTemplateParticipation(storedExercise, new TemplateProgrammingExerciseParticipation());
            storeSolutionParticipation(storedExercise, new SolutionProgrammingExerciseParticipation());
            programmingExerciseBuildConfigRepository.saveForExercise(buildConfig, storedExercise);
            return storedExercise;
        });
    }

    /** An exercise has at most one template participation, so adding it a second time updates it. */
    private TemplateProgrammingExerciseParticipation findOrCreateTemplateParticipation(ProgrammingExercise exercise) {
        return templateProgrammingExerciseParticipationTestRepo.findWithEagerResultsAndSubmissionsByProgrammingExerciseId(exercise.getId())
                .orElseGet(TemplateProgrammingExerciseParticipation::new);
    }

    /** An exercise has at most one solution participation, so adding it a second time updates it. */
    private SolutionProgrammingExerciseParticipation findOrCreateSolutionParticipation(ProgrammingExercise exercise) {
        return solutionProgrammingExerciseParticipationRepo.findWithEagerResultsAndSubmissionsByProgrammingExerciseId(exercise.getId())
                .orElseGet(SolutionProgrammingExerciseParticipation::new);
    }

    private TemplateProgrammingExerciseParticipation storeTemplateParticipation(ProgrammingExercise exercise, TemplateProgrammingExerciseParticipation participation) {
        participation.setProgrammingExercise(exercise);
        participation.setBuildPlanId(exercise.generateBuildPlanId(BuildPlanType.TEMPLATE));
        initializeWithRepository(participation, exercise, RepositoryType.TEMPLATE);
        exercise.setTemplateParticipation(templateProgrammingExerciseParticipationTestRepo.save(participation));
        return participation;
    }

    private SolutionProgrammingExerciseParticipation storeSolutionParticipation(ProgrammingExercise exercise, SolutionProgrammingExerciseParticipation participation) {
        participation.setProgrammingExercise(exercise);
        participation.setBuildPlanId(exercise.generateBuildPlanId(BuildPlanType.SOLUTION));
        initializeWithRepository(participation, exercise, RepositoryType.SOLUTION);
        localVCRepositoryTestService.ensureRepositoryExists(exercise.getProjectKey(), exercise.generateRepositoryName(RepositoryType.TESTS));
        exercise.setSolutionParticipation(solutionProgrammingExerciseParticipationRepo.save(participation));
        return participation;
    }

    private void initializeWithRepository(AbstractBaseProgrammingExerciseParticipation participation, ProgrammingExercise exercise, RepositoryType repositoryType) {
        String repositoryName = exercise.generateRepositoryName(repositoryType);
        localVCRepositoryTestService.ensureRepositoryExists(exercise.getProjectKey(), repositoryName);
        participation.setRepositoryUri(new LocalVCRepositoryUri(localVCBaseUri, exercise.getProjectKey(), repositoryName).toString());
        participation.setInitializationState(InitializationState.INITIALIZED);
    }
}

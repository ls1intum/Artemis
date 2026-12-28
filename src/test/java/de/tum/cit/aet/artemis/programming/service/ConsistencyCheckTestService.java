package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.dto.ConsistencyErrorDTO;
import de.tum.cit.aet.artemis.programming.dto.CreateProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.TemplateProgrammingExerciseParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.util.MockDelegate;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;

/**
 * Note: this class should be independent of the actual VCS and CIS and contains common test logic for scenarios:
 * 1) Jenkins + LocalVC
 */
@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class ConsistencyCheckTestService {

    @Autowired
    private RequestUtilService request;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Autowired
    private TemplateProgrammingExerciseParticipationTestRepository templateProgrammingExerciseParticipationRepository;

    @Autowired
    private SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository;

    @Autowired
    private UserTestRepository userRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private CourseUtilService courseUtil;

    @Value("${artemis.version-control.local-vcs-repo-path}")
    private Path localVCBasePath;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    public Course course1;

    public Course course2;

    private MockDelegate mockDelegate;

    private ProgrammingExercise exercise1;

    public void setup(MockDelegate mockDelegate) throws Exception {
        this.mockDelegate = mockDelegate;

        // course1 and exercise1: The exercise gets created by an explicit call to 'programming-exercises/setup', which creates LocalVC repos
        course1 = courseUtil.addEmptyCourse();
        exercise1 = ProgrammingExerciseFactory.generateProgrammingExercise(null, null, course1);

        // course2: the exercise is only persisted, and its version control project is then removed from disk, so the tests below see an exercise whose repositories are
        // genuinely missing. The fixture creates the repositories, so a test that wants them gone has to say so instead of relying on them never having existed.
        course2 = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        var exerciseWithoutRepositories = (ProgrammingExercise) course2.getExercises().iterator().next();
        RepositoryExportTestUtil.deleteLocalVcProjectIfPresent(localVCBasePath, exerciseWithoutRepositories.getProjectKey());

        User user = userUtilService.createAndSaveUser("instructor1");
        userUtilService.enrollUserInCourse(user, course1, CourseRole.INSTRUCTOR);
        userUtilService.enrollUserInCourse(user, course2, CourseRole.INSTRUCTOR);
    }

    /**
     * Returns the ProgrammingExercise, which the jenkinsMockProvider then uses to inject the mocked jenkins requests
     *
     * @return the generated programming exercise
     */
    public ProgrammingExercise getNotPersistedExercise() {
        return exercise1;
    }

    /**
     * Test consistencyCheck feature with programming exercise without
     * inconsistencies
     *
     * @throws Exception if an error occurs
     */
    public void testCheckConsistencyOfProgrammingExercise_noErrors() throws Exception {
        mockDelegate.mockConnectorRequestsForSetup(exercise1, false, false, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getTemplateBuildPlanId(), true, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getSolutionBuildPlanId(), true, false);

        var createdExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(exercise1, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExerciseResponseDTO.class, HttpStatus.CREATED);

        var consistencyErrors = request.getList("/api/exercise/programming-exercises/" + createdExercise.id() + "/consistency-check", HttpStatus.OK, ConsistencyErrorDTO.class);
        assertThat(consistencyErrors).isEmpty();
    }

    /**
     * Test consistencyCheck feature with programming exercise
     * with missing VCS project
     *
     * @throws Exception if an error occurs
     */
    public void testCheckConsistencyOfProgrammingExercise_missingVCSProject() throws Exception {
        var exercise = (ProgrammingExercise) course2.getExercises().iterator().next();
        exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exercise.getId());
        mockDelegate.mockCheckIfBuildPlanExists(exercise.getProjectKey(), exercise.getTemplateBuildPlanId(), true, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise.getProjectKey(), exercise.getSolutionBuildPlanId(), true, false);

        var consistencyErrors = request.getList("/api/exercise/programming-exercises/" + exercise.getId() + "/consistency-check", HttpStatus.OK, ConsistencyErrorDTO.class);
        assertThat(consistencyErrors).hasSize(1);
        assertThat(consistencyErrors.getFirst().type()).isEqualTo(ConsistencyErrorDTO.ErrorType.VCS_PROJECT_MISSING);
    }

    /**
     * Test consistencyCheck feature with programming exercise
     * with missing VCS repositories, by manually removing the repositories and participations before calling the consistency-check
     *
     * @throws Exception if an error occurs
     */
    public void testCheckConsistencyOfProgrammingExercise_missingVCSRepos() throws Exception {
        mockDelegate.mockConnectorRequestsForSetup(exercise1, false, false, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getTemplateBuildPlanId(), true, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getSolutionBuildPlanId(), true, false);

        var createdExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(exercise1, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExerciseResponseDTO.class, HttpStatus.CREATED);

        submissionRepository.deleteAll(submissionRepository.findAllByParticipationId(createdExercise.templateParticipation().id()));
        submissionRepository.deleteAll(submissionRepository.findAllByParticipationId(createdExercise.solutionParticipation().id()));
        templateProgrammingExerciseParticipationRepository.deleteById(createdExercise.templateParticipation().id());
        solutionProgrammingExerciseParticipationRepository.deleteById(createdExercise.solutionParticipation().id());
        exercise1 = programmingExerciseRepository.findByIdElseThrow(createdExercise.id());
        exercise1.setTestRepositoryUri(null);
        exercise1 = programmingExerciseRepository.save(exercise1);

        final var expectedErrors = getConsistencyErrorDTOS();

        var consistencyErrors = request.getList("/api/exercise/programming-exercises/" + exercise1.getId() + "/consistency-check", HttpStatus.OK, ConsistencyErrorDTO.class);
        assertThat(consistencyErrors).hasSize(5).containsAll(expectedErrors);
    }

    /**
     * Test consistencyCheck feature with programming exercise whose template repository URI is stored correctly in the database,
     * but whose repository does not exist (anymore) in the local VC. The check must report the template repository as missing
     * instead of only validating the URI syntax (see issue #12840).
     *
     * @throws Exception if an error occurs
     */
    public void testCheckConsistencyOfProgrammingExercise_templateRepositoryMissingOnDisk() throws Exception {
        mockDelegate.mockConnectorRequestsForSetup(exercise1, false, false, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getTemplateBuildPlanId(), true, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getSolutionBuildPlanId(), true, false);

        var createdExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(exercise1, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExerciseResponseDTO.class, HttpStatus.CREATED);
        exercise1 = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(createdExercise.id());

        // Delete the template repository from disk while keeping the (syntactically valid) URI in the database
        Path templateRepositoryPath = exercise1.getVcsTemplateRepositoryUri().getLocalRepositoryPath(localVCBasePath);
        FileUtils.deleteDirectory(templateRepositoryPath.toFile());

        var consistencyErrors = request.getList("/api/exercise/programming-exercises/" + exercise1.getId() + "/consistency-check", HttpStatus.OK, ConsistencyErrorDTO.class);
        assertThat(consistencyErrors).hasSize(1);
        assertThat(consistencyErrors.getFirst().type()).isEqualTo(ConsistencyErrorDTO.ErrorType.TEMPLATE_REPO_MISSING);
    }

    /**
     * Test consistencyCheck feature with programming exercise whose template repository path exists on disk,
     * but does not contain a valid git repository (e.g. because of data corruption or a partially deleted repository).
     * The check must report the template repository as missing.
     *
     * @throws Exception if an error occurs
     */
    public void testCheckConsistencyOfProgrammingExercise_templateRepositoryCorruptOnDisk() throws Exception {
        mockDelegate.mockConnectorRequestsForSetup(exercise1, false, false, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getTemplateBuildPlanId(), true, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise1.getProjectKey(), exercise1.getSolutionBuildPlanId(), true, false);

        var createdExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(exercise1, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExerciseResponseDTO.class, HttpStatus.CREATED);
        exercise1 = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(createdExercise.id());

        // Replace the template repository on disk with an empty directory: the path still exists, but it is no longer a valid git repository
        Path templateRepositoryPath = exercise1.getVcsTemplateRepositoryUri().getLocalRepositoryPath(localVCBasePath);
        FileUtils.deleteDirectory(templateRepositoryPath.toFile());
        Files.createDirectories(templateRepositoryPath);

        var consistencyErrors = request.getList("/api/exercise/programming-exercises/" + exercise1.getId() + "/consistency-check", HttpStatus.OK, ConsistencyErrorDTO.class);
        assertThat(consistencyErrors).hasSize(1);
        assertThat(consistencyErrors.getFirst().type()).isEqualTo(ConsistencyErrorDTO.ErrorType.TEMPLATE_REPO_MISSING);
    }

    @NonNull
    private List<ConsistencyErrorDTO> getConsistencyErrorDTOS() {
        List<ConsistencyErrorDTO> expectedErrors = new ArrayList<>();
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise1), ConsistencyErrorDTO.ErrorType.TEMPLATE_REPO_MISSING));
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise1), ConsistencyErrorDTO.ErrorType.SOLUTION_REPO_MISSING));
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise1), ConsistencyErrorDTO.ErrorType.TEST_REPO_MISSING));
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise1), ConsistencyErrorDTO.ErrorType.TEMPLATE_BUILD_PLAN_MISSING));
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise1), ConsistencyErrorDTO.ErrorType.SOLUTION_BUILD_PLAN_MISSING));
        return expectedErrors;
    }

    /**
     * Test consistencyCheck feature with programming exercise
     * with missing Build Plans
     *
     * @throws Exception if an error occurs
     */
    public void testCheckConsistencyOfProgrammingExercise_buildPlansMissing() throws Exception {
        var exercise = (ProgrammingExercise) course2.getExercises().iterator().next();
        exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exercise.getId());

        mockDelegate.mockCheckIfBuildPlanExists(exercise.getProjectKey(), exercise.getTemplateBuildPlanId(), false, false);
        mockDelegate.mockCheckIfBuildPlanExists(exercise.getProjectKey(), exercise.getSolutionBuildPlanId(), false, false);

        List<ConsistencyErrorDTO> expectedErrors = new ArrayList<>();
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise), ConsistencyErrorDTO.ErrorType.VCS_PROJECT_MISSING));
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise), ConsistencyErrorDTO.ErrorType.TEMPLATE_BUILD_PLAN_MISSING));
        expectedErrors.add(new ConsistencyErrorDTO(ConsistencyErrorDTO.ProgrammingExerciseSummaryDTO.of(exercise), ConsistencyErrorDTO.ErrorType.SOLUTION_BUILD_PLAN_MISSING));

        var consistencyErrors = request.getList("/api/exercise/programming-exercises/" + exercise.getId() + "/consistency-check", HttpStatus.OK, ConsistencyErrorDTO.class);
        assertThat(consistencyErrors).hasSize(3);
        assertThat(consistencyErrors).containsAll(expectedErrors);

    }

    /**
     * Test consistencyCheck REST Endpoint with unauthorized user
     *
     * @throws Exception if an error occurs
     */
    public void testCheckConsistencyOfProgrammingExercise_forbidden() throws Exception {
        // remove user from course to simulate an unauthorized situation
        User notAuthorizedUser = userRepository.getUser();
        userCourseRoleTestRepository.deleteByUser_Id(notAuthorizedUser.getId());

        var exercise = (ProgrammingExercise) course2.getExercises().iterator().next();
        request.get("/api/exercise/programming-exercises/" + exercise.getId() + "/consistency-check", HttpStatus.FORBIDDEN, ConsistencyErrorDTO.class);
    }
}

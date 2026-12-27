package de.tum.cit.aet.artemis.hyperion.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.hyperion.dto.CodeGenerationJobStartDTO;
import de.tum.cit.aet.artemis.hyperion.dto.CodeGenerationRequestDTO;
import de.tum.cit.aet.artemis.hyperion.service.codegeneration.HyperionCodeGenerationExecutionService;
import de.tum.cit.aet.artemis.hyperion.service.codegeneration.HyperionCodeGenerationJobService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

class HyperionCodeGenerationResourceTest {

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Mock
    private HyperionCodeGenerationExecutionService codeGenerationExecutionService;

    @Mock
    private HyperionCodeGenerationJobService codeGenerationJobService;

    private HyperionCodeGenerationResource resource;

    private User testUser;

    private ProgrammingExercise testExercise;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        resource = new HyperionCodeGenerationResource(userRepository, programmingExerciseRepository, codeGenerationExecutionService, codeGenerationJobService);

        testUser = new User();
        testUser.setLogin("testuser");

        testExercise = new ProgrammingExercise();
        testExercise.setId(1L);
        testExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
    }

    @Test
    void generateCode_withValidRequest_returnsJobId() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.SOLUTION);

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.startJob(testUser, testExercise, null, RepositoryType.SOLUTION, false, null)).thenReturn("job-123");

        ResponseEntity<CodeGenerationJobStartDTO> response = resource.generateCode(1L, request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-123");
        assertThat(response.getBody().repositoryType()).isEqualTo(RepositoryType.SOLUTION);
        verify(codeGenerationJobService).startJob(testUser, testExercise, null, RepositoryType.SOLUTION, false, null);
    }

    @Test
    void generateCode_withTemplateType_returnsJobId() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.TEMPLATE);

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.startJob(testUser, testExercise, null, RepositoryType.TEMPLATE, false, null)).thenReturn("job-456");

        ResponseEntity<CodeGenerationJobStartDTO> response = resource.generateCode(1L, request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-456");
        assertThat(response.getBody().repositoryType()).isEqualTo(RepositoryType.TEMPLATE);
        verify(codeGenerationJobService).startJob(testUser, testExercise, null, RepositoryType.TEMPLATE, false, null);
    }

    @Test
    void generateCode_withTestsType_returnsJobId() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.TESTS);

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.startJob(testUser, testExercise, null, RepositoryType.TESTS, false, null)).thenReturn("job-789");

        ResponseEntity<CodeGenerationJobStartDTO> response = resource.generateCode(1L, request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-789");
        assertThat(response.getBody().repositoryType()).isEqualTo(RepositoryType.TESTS);
        verify(codeGenerationJobService).startJob(testUser, testExercise, null, RepositoryType.TESTS, false, null);
    }

    @Test
    void generateCode_withNonJavaExercise_throwsException() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.SOLUTION);
        testExercise.setProgrammingLanguage(ProgrammingLanguage.PYTHON);

        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);

        assertThatThrownBy(() -> resource.generateCode(1L, request)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Code generation is only supported for Java exercises");
        verify(codeGenerationJobService, never()).startJob(testUser, testExercise, null, RepositoryType.SOLUTION, false, null);
    }

    @Test
    void validateGenerationRequest_withNegativeExerciseId_throwsException() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.SOLUTION);

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(resource, "validateGenerationRequest", -1L, request)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Exercise ID must be positive");
    }

    @Test
    void validateGenerationRequest_withZeroExerciseId_throwsException() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.SOLUTION);

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(resource, "validateGenerationRequest", 0L, request)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Exercise ID must be positive");
    }

    @Test
    void validateGenerationRequest_withNullRepositoryType_throwsException() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(null);

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(resource, "validateGenerationRequest", 1L, request)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Repository type is required");
    }

    @Test
    void validateGenerationRequest_withUnsupportedRepositoryType_throwsException() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.AUXILIARY);

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(resource, "validateGenerationRequest", 1L, request)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Repository type not supported for code generation");
    }

    @Test
    void validateGenerationRequest_withValidInput_passesValidation() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.SOLUTION);

        assertThatCode(() -> ReflectionTestUtils.invokeMethod(resource, "validateGenerationRequest", 1L, request)).doesNotThrowAnyException();
    }

    @Test
    void isSupportedRepositoryType_withSolutionType_returnsTrue() {
        boolean result = Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(resource, "isSupportedRepositoryType", RepositoryType.SOLUTION));
        assertThat(result).isTrue();
    }

    @Test
    void isSupportedRepositoryType_withTemplateType_returnsTrue() {
        boolean result = Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(resource, "isSupportedRepositoryType", RepositoryType.TEMPLATE));
        assertThat(result).isTrue();
    }

    @Test
    void isSupportedRepositoryType_withTestsType_returnsTrue() {
        boolean result = Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(resource, "isSupportedRepositoryType", RepositoryType.TESTS));
        assertThat(result).isTrue();
    }

    @Test
    void isSupportedRepositoryType_withAuxiliaryType_returnsFalse() {
        boolean result = Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(resource, "isSupportedRepositoryType", RepositoryType.AUXILIARY));
        assertThat(result).isFalse();
    }

    @Test
    void loadProgrammingExercise_withValidId_returnsExercise() {
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);

        ProgrammingExercise result = ReflectionTestUtils.invokeMethod(resource, "loadProgrammingExercise", 1L);

        assertThat(result).isEqualTo(testExercise);
        verify(programmingExerciseRepository).findByIdWithTemplateAndSolutionParticipationElseThrow(1L);
    }

    @Test
    void validateExerciseForGeneration_withExamExercise_passes() {
        de.tum.cit.aet.artemis.exam.domain.ExerciseGroup mockExerciseGroup = mock(de.tum.cit.aet.artemis.exam.domain.ExerciseGroup.class);
        testExercise.setExerciseGroup(mockExerciseGroup);

        assertThatCode(() -> ReflectionTestUtils.invokeMethod(resource, "validateExerciseForGeneration", testExercise)).doesNotThrowAnyException();
    }

    @Test
    void generateCode_withValidExamExercise_returnsJobId() {
        de.tum.cit.aet.artemis.exam.domain.ExerciseGroup mockExerciseGroup = mock(de.tum.cit.aet.artemis.exam.domain.ExerciseGroup.class);
        testExercise.setExerciseGroup(mockExerciseGroup);
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.SOLUTION);

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.startJob(testUser, testExercise, null, RepositoryType.SOLUTION, false, null)).thenReturn("job-exam-1");

        ResponseEntity<CodeGenerationJobStartDTO> response = resource.generateCode(1L, request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-exam-1");
        verify(codeGenerationJobService).startJob(testUser, testExercise, null, RepositoryType.SOLUTION, false, null);
    }

    @Test
    void getActiveCodeGenerationJob_withRunningJob_returnsIt() {
        HyperionCodeGenerationJobService.JobInfo jobInfo = new HyperionCodeGenerationJobService.JobInfo("job-check-1", testUser.getLogin(), 1L, RepositoryType.SOLUTION,
                Instant.now());

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.getActiveJob(testUser, testExercise)).thenReturn(Optional.of(jobInfo));

        ResponseEntity<CodeGenerationJobStartDTO> response = resource.getActiveCodeGenerationJob(1L);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-check-1");
        assertThat(response.getBody().repositoryType()).isEqualTo(RepositoryType.SOLUTION);
        verify(codeGenerationJobService).getActiveJob(testUser, testExercise);
        verify(codeGenerationJobService, never()).startJob(testUser, testExercise, null, RepositoryType.SOLUTION, false, null);
    }

    @Test
    void getActiveCodeGenerationJob_withoutRunningJob_returnsNoContent() {

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.getActiveJob(testUser, testExercise)).thenReturn(Optional.empty());

        ResponseEntity<CodeGenerationJobStartDTO> response = resource.getActiveCodeGenerationJob(1L);

        assertThat(response.getStatusCode().value()).isEqualTo(204);
        assertThat(response.getBody()).isNull();
        verify(codeGenerationJobService).getActiveJob(testUser, testExercise);
        verify(codeGenerationJobService, never()).startJob(testUser, testExercise, null, RepositoryType.SOLUTION, false, null);
    }

    /**
     * An editor tab loaded before the active-job endpoint existed still asks with {@code {"checkOnly": true}} and no
     * repository type. Rejecting that as a generation without a repository type would stop the tab from restoring a running
     * job after a deployment, so it is answered like the active-job endpoint and never starts anything.
     */
    @Test
    @SuppressWarnings("removal")
    void generateCode_withLegacyCheckOnly_returnsActiveJobWithoutStartingOne() {
        HyperionCodeGenerationJobService.JobInfo jobInfo = new HyperionCodeGenerationJobService.JobInfo("job-legacy-1", testUser.getLogin(), 1L, RepositoryType.TESTS,
                Instant.now());
        // Exactly what those clients send
        CodeGenerationRequestDTO legacyCheck = JsonObjectMapper.get().readValue("{\"checkOnly\":true}", CodeGenerationRequestDTO.class);
        assertThat(legacyCheck.checkOnly()).isTrue();
        assertThat(legacyCheck.repositoryType()).isNull();

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.getActiveJob(testUser, testExercise)).thenReturn(Optional.of(jobInfo), Optional.empty());

        ResponseEntity<CodeGenerationJobStartDTO> running = resource.generateCode(1L, legacyCheck);
        ResponseEntity<CodeGenerationJobStartDTO> idle = resource.generateCode(1L, legacyCheck);

        assertThat(running.getStatusCode().value()).isEqualTo(200);
        assertThat(running.getBody()).isNotNull();
        assertThat(running.getBody().jobId()).isEqualTo("job-legacy-1");
        assertThat(running.getBody().repositoryType()).isEqualTo(RepositoryType.TESTS);
        assertThat(idle.getStatusCode().value()).isEqualTo(204);
        assertThat(idle.getBody()).isNull();
        verify(codeGenerationJobService, never()).startJob(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void generateCode_withInitialAutoGeneration_forwardsFlagToJobService() {
        CodeGenerationRequestDTO request = new CodeGenerationRequestDTO(RepositoryType.SOLUTION, true);

        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(testExercise);
        when(codeGenerationJobService.startJob(testUser, testExercise, null, RepositoryType.SOLUTION, true, null)).thenReturn("job-auto-1");

        ResponseEntity<CodeGenerationJobStartDTO> response = resource.generateCode(1L, request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-auto-1");
        verify(codeGenerationJobService).startJob(testUser, testExercise, null, RepositoryType.SOLUTION, true, null);
    }
}

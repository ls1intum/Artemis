package de.tum.cit.aet.artemis.hyperion.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository.CommitAuthor;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.exception.TooManyRequestsAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.hyperion.config.HyperionAgentProperties;
import de.tum.cit.aet.artemis.hyperion.config.HyperionExerciseGenerationEnabled;
import de.tum.cit.aet.artemis.hyperion.config.HyperionGenerationCapacityHealthIndicator;
import de.tum.cit.aet.artemis.hyperion.domain.ExerciseRefinementScope;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationAccountingState;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationArtifactCompleteness;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEffortProfileDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEventDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationFeedbackDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationJobStartDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationMetadataSuggestionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationMetadataSuggestionResponseDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRetainedArtifactsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRetainedFileDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRevertResultDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationStatusDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationUsageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.HyperionGenerationSettings;
import de.tum.cit.aet.artemis.hyperion.service.HyperionExerciseMetadataSuggestionService;
import de.tum.cit.aet.artemis.hyperion.service.HyperionReviewCommentContextRendererService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.history.GenerationVersionRecoveryService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationAdmissionService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationJobService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.HyperionEffortProfileService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.HyperionGenerationBudgetService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.ExerciseGenerationBaseline;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.ExerciseGenerationRevertService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationGrading;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationPersistenceService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationRepositoryRevertService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationRestoreMetadataService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationRestoreTestCasesService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile.GenerationCapabilityService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile.GenerationRequestService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.worker.GenerationSeedService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.worker.GenerationWorkerRegistryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

/**
 * Resource-level unit tests for {@link HyperionExerciseGenerationResource}: request validation, ownership, and response mapping with collaborators mocked.
 * HTTP authorization is covered by the resource integration tests.
 */
class HyperionExerciseGenerationResourceTest {

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Mock
    private de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    @Mock
    private GenerationJobService jobService;

    @Mock
    private GenerationRequestService agentSystemPromptService;

    @Mock
    private HyperionReviewCommentContextRendererService reviewCommentContextRenderer;

    @Mock
    private ExerciseGenerationRevertService generationRevertService;

    @Mock
    private GenerationWorkerRegistryService sandboxClient;

    @Mock
    private HyperionGenerationBudgetService generationBudgetService;

    @Mock
    private HyperionGenerationCapacityHealthIndicator generationCapacityHealthIndicator;

    @Mock
    private HyperionExerciseMetadataSuggestionService metadataSuggestionService;

    private HyperionExerciseGenerationResource resource;

    private User testUser;

    private ProgrammingExercise testExercise;

    /** A real resolver over the shipped defaults: the profile feature is inert unless a deployment configures profiles. */
    private final HyperionEffortProfileService effortProfileService = new HyperionEffortProfileService(new HyperionAgentProperties());

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        resource = createResource(effortProfileService);
        when(auxiliaryRepositoryRepository.findByExerciseId(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of());
        when(sandboxClient.hasAvailableGenerationSandboxSlot(GenerationToolchain.JAVA_GRADLE)).thenReturn(true);
        when(generationBudgetService.reserveGenerationBudget(any(), any(), anyLong())).thenReturn(HyperionGenerationBudgetService.BudgetReservation.none());

        testUser = new User();
        testUser.setLogin("testuser");

        testExercise = new ProgrammingExercise();
        testExercise.setId(1L);
        testExercise.setProjectType(de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE);
        testExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        testExercise.setReleaseDate(ZonedDateTime.now().plusDays(1));
    }

    @Test
    void generateExercise_withValidGenerateRequest_returns202AndJobId() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "Build a bubble sort exercise.", null);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(agentSystemPromptService.resolvePrompt(request, testExercise)).thenReturn("RESOLVED");
        when(jobService.startJob(eq(testUser), eq(testExercise), eq("RESOLVED"), eq(GenerationMode.GENERATE), eq(null), eq("Build a bubble sort exercise."), any(), any()))
                .thenReturn("job-123");

        ResponseEntity<ExerciseGenerationJobStartDTO> response = resource.generateExercise(1L, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-123");
        verify(jobService).startJob(eq(testUser), eq(testExercise), eq("RESOLVED"), eq(GenerationMode.GENERATE), eq(null), eq("Build a bubble sort exercise."), any(), any());
    }

    @Test
    void generateExercise_withoutAFreeSandboxSlot_returnsServiceUnavailableBeforeClaimingJob() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "Build a bubble sort exercise.", null);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(sandboxClient.hasAvailableGenerationSandboxSlot(GenerationToolchain.JAVA_GRADLE)).thenReturn(false);

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> resource.generateExercise(1L, request))
                .satisfies(exception -> assertThat(exception.getBody().getProperties()).containsEntry("message", "error.generationCapacityUnavailable"));

        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
        // The rejection must leave a server-side trace: otherwise the only signal is a bare 503 in the client and the default of zero sandbox slots is undiagnosable.
        verify(generationCapacityHealthIndicator).warnGenerationRejectedForMissingCapacity();
    }

    @Test
    void generateExercise_whenTokenBudgetExceeded_doesNotClaimJob() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "Build a bubble sort exercise.", null);
        testUser.setId(7L);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        org.mockito.Mockito.doThrow(new TooManyRequestsAlertException("budget exceeded", "hyperionExerciseGeneration", "generationTokenBudgetExceeded"))
                .when(generationBudgetService).reserveGenerationBudget(eq(7L), any(), anyLong());

        assertThatExceptionOfType(TooManyRequestsAlertException.class).isThrownBy(() -> resource.generateExercise(1L, request));

        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void scopedAdaptationRejectsAnEmptyOrGenerationRequestBeforeReservingBudget() {
        when(userRepository.getCurrentCommitAuthor()).thenReturn(new CommitAuthor(7, "editor", "Jane", "Smith", "editor@example.org"));
        for (var request : List.of(new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "Make a new exercise", null),
                new ExerciseGenerationRequestDTO(GenerationMode.ADAPT, "  ", List.of()))) {
            assertThatThrownBy(() -> resource.refineExercise(1L, ExerciseRefinementScope.STATEMENT, request)).isInstanceOf(BadRequestAlertException.class);
        }
        verify(generationBudgetService, never()).reserveGenerationBudget(any(), any(), anyLong());
    }

    @Test
    void forwardsTheCallerAndTheExactProposalForReviewAndApproval() {
        var preview = new ExerciseRefinementPreviewDTO("job", "digest", ExerciseRefinementScope.TESTS, Instant.now().plusSeconds(120), 4, 0, List.of());
        when(userRepository.getUserIdElseThrow()).thenReturn(7L);
        when(jobService.refinementPreview(1L, "job", 7L)).thenReturn(Optional.of(preview));
        when(jobService.approveRefinement(1L, "job", "digest", 7L)).thenReturn(true);

        assertThat(resource.getRefinementPreview(1L, "job").getBody()).isEqualTo(preview);
        assertThat(resource.getRefinementPreview(1L, "other").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(resource.approveRefinement(1L, "job", "other").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(resource.approveRefinement(1L, "job", "digest").getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    }

    @Test
    void generateExercise_withAdaptMode_forwardsModeToJobService() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.ADAPT, "Fix the off-by-one.", List.of(5L, 9L));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(agentSystemPromptService.resolvePrompt(request, testExercise)).thenReturn("RESOLVED");
        when(jobService.startJob(eq(testUser), eq(testExercise), eq("RESOLVED"), eq(GenerationMode.ADAPT), eq(null), eq(null), any(), any())).thenReturn("job-adapt");

        when(reviewCommentContextRenderer.captureWholeExerciseSelectedFeedback(1L, List.of(5L, 9L)))
                .thenReturn(new HyperionReviewCommentContextRendererService.SelectedFeedback("", List.of()));

        ResponseEntity<ExerciseGenerationJobStartDTO> response = resource.generateExercise(1L, request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-adapt");
        verify(jobService).startJob(eq(testUser), eq(testExercise), eq("RESOLVED"), eq(GenerationMode.ADAPT), eq(null), eq(null), any(), any());
    }

    @Test
    void generateExercise_withAdaptModeAndSelectedFeedback_foldsRenderedFeedbackIntoPrompt() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.ADAPT, "Fix the off-by-one.", List.of(5L, 9L));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(agentSystemPromptService.resolvePrompt(request, testExercise)).thenReturn("RESOLVED");
        var selectedFeedback = List.of(new ExerciseGenerationFeedbackDTO("SOLUTION_REPO", "src/Stack.java", 12, List.of("Fix the boundary.")));
        when(reviewCommentContextRenderer.captureWholeExerciseSelectedFeedback(1L, List.of(5L, 9L)))
                .thenReturn(new HyperionReviewCommentContextRendererService.SelectedFeedback("FEEDBACK_BLOCK", selectedFeedback));
        when(jobService.startJob(eq(testUser), eq(testExercise), argThat(prompt -> prompt.contains("RESOLVED") && prompt.contains("FEEDBACK_BLOCK")), eq(GenerationMode.ADAPT),
                eq(null), eq(null), any(), any())).thenReturn("job-adapt-feedback");

        ResponseEntity<ExerciseGenerationJobStartDTO> response = resource.generateExercise(1L, request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-adapt-feedback");
        verify(jobService).startJob(eq(testUser), eq(testExercise), argThat(prompt -> prompt.contains("RESOLVED") && prompt.contains("FEEDBACK_BLOCK")), eq(GenerationMode.ADAPT),
                eq(null), eq(null), any(), argThat(input -> request.prompt().equals(input.prompt()) && input.reviewFeedback().equals(selectedFeedback)));
    }

    @Test
    void generateExercise_whenPromptRenderingFails_doesNotReserveBudgetOrClaimJob() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.ADAPT, "Fix the off-by-one.", List.of(5L));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(agentSystemPromptService.resolvePrompt(request, testExercise)).thenThrow(new IllegalStateException("prompt rendering failed"));

        assertThatThrownBy(() -> resource.generateExercise(1L, request)).isInstanceOf(IllegalStateException.class).hasMessageContaining("prompt rendering failed");

        verify(generationBudgetService, never()).reserveGenerationBudget(any(), any(), anyLong());
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void revertExerciseGeneration_whenBaselineExists_returns200() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.claimRevertSlot(testUser, 1L)).thenReturn("revert-slot");
        when(generationRevertService.findRevertibleJobId(1L)).thenReturn(Optional.of("adapt-job"));
        when(generationRevertService.revert(eq(testExercise), eq(testUser), any(BooleanSupplier.class))).thenReturn(
                Optional.of(new ExerciseGenerationRevertService.RevertResult(true, List.of(RepositoryType.TEMPLATE, RepositoryType.SOLUTION, RepositoryType.TESTS), true)));

        ResponseEntity<ExerciseGenerationRevertResultDTO> response = resource.revertExerciseGeneration(1L, "adapt-job");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().fullyReverted()).isTrue();
        // The Hyperion-facing label used by file-change events, not RepositoryType#getName()'s LocalVC-facing "exercise" for TEMPLATE.
        assertThat(response.getBody().revertedRepositories()).containsExactly("template", "solution", "tests");
        assertThat(response.getBody().completedAt()).isNotNull();
        verify(jobService).discardRetainedRun(1L, "adapt-job");
        verify(jobService).clearRevertSlot(1L, "revert-slot");
    }

    @Test
    void revertExerciseGeneration_whenRevertIsPartial_returns409() {
        when(generationRevertService.findRevertibleJobId(1L)).thenReturn(Optional.of("adapt-job"));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.claimRevertSlot(testUser, 1L)).thenReturn("revert-slot");
        when(generationRevertService.findRevertibleJobId(1L)).thenReturn(Optional.of("adapt-job"));
        when(generationRevertService.revert(eq(testExercise), eq(testUser), any(BooleanSupplier.class)))
                .thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertResult(false, List.of(RepositoryType.SOLUTION), true)));

        ResponseEntity<ExerciseGenerationRevertResultDTO> response = resource.revertExerciseGeneration(1L, "adapt-job");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().fullyReverted()).isFalse();
        verify(jobService, never()).discardRetainedRun(1L, "adapt-job");
        verify(jobService, never()).clearRevertSlot(1L, "revert-slot");
        verify(jobService).retainRevertRecoverySlot(1L, "revert-slot");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void cleanRestoreRefusalReleasesOnlyAFreshGuard(boolean recovering) {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.claimRevertSlot(testUser, 1L)).thenReturn("revert-slot");
        when(jobService.isRevertRecoveryRetry("revert-slot")).thenReturn(recovering);
        when(generationRevertService.findRevertibleJobId(1L)).thenReturn(Optional.of("adapt-job"));
        when(generationRevertService.revert(eq(testExercise), eq(testUser), any(BooleanSupplier.class)))
                .thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertResult(false, List.of(), false)));

        assertThat(resource.revertExerciseGeneration(1L, "adapt-job").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        verify(jobService, never()).discardRetainedRun(anyLong(), any());
        if (recovering) {
            verify(jobService).retainRevertRecoverySlot(1L, "revert-slot");
            verify(jobService, never()).clearRevertSlot(1L, "revert-slot");
        }
        else {
            verify(jobService).clearRevertSlot(1L, "revert-slot");
            verify(jobService, never()).retainRevertRecoverySlot(1L, "revert-slot");
        }
    }

    @Test
    void staleUndoCannotRevertANewerRunAndReleasesOnlyItsFreshGuard() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.claimRevertSlot(testUser, 1L)).thenReturn("revert-slot");
        when(generationRevertService.findRevertibleJobId(1L)).thenReturn(Optional.of("newer-job"));

        assertThat(resource.revertExerciseGeneration(1L, "adapt-job").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        var ordered = org.mockito.Mockito.inOrder(jobService, generationRevertService);
        ordered.verify(jobService).claimRevertSlot(testUser, 1L);
        ordered.verify(generationRevertService).findRevertibleJobId(1L);
        verify(generationRevertService, never()).revert(any(), any(), any());
        verify(jobService).clearRevertSlot(1L, "revert-slot");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void revertExerciseGeneration_whenNothingToRevert_preservesAnExistingRecoveryGuard(boolean recovering) {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.claimRevertSlot(testUser, 1L)).thenReturn("revert-slot");
        when(jobService.isRevertRecoveryRetry("revert-slot")).thenReturn(recovering);
        when(generationRevertService.findRevertibleJobId(1L)).thenReturn(Optional.of("adapt-job"));
        when(generationRevertService.revert(eq(testExercise), eq(testUser), any(BooleanSupplier.class))).thenReturn(Optional.empty());

        ResponseEntity<ExerciseGenerationRevertResultDTO> response = resource.revertExerciseGeneration(1L, "adapt-job");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNull();
        verify(generationRevertService).revert(eq(testExercise), eq(testUser), any(BooleanSupplier.class));
        verify(jobService, never()).discardRetainedRun(anyLong(), any());
        if (recovering) {
            verify(jobService, never()).clearRevertSlot(1L, "revert-slot");
            verify(jobService).retainRevertRecoverySlot(1L, "revert-slot");
        }
        else {
            verify(jobService).clearRevertSlot(1L, "revert-slot");
        }
    }

    @Test
    void revertExerciseGeneration_whenMutationSlotIsAlreadyClaimed_returnsConflict() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.claimRevertSlot(testUser, 1L))
                .thenThrow(new ConflictException("Exercise generation is already running for this exercise", "hyperionExerciseGeneration", "exerciseGenerationRunning"));

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> resource.revertExerciseGeneration(1L, "adapt-job"));

        verify(generationRevertService, never()).revert(any(), any(), any());
        verify(jobService, never()).clearRevertSlot(eq(1L), any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " \n " })
    void generateExercise_withoutBriefOrStatement_rejectsBeforeCapacityAndBudget(String prompt) {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(agentSystemPromptService.isAuthoritativeProblemStatement(testExercise)).thenReturn(false);

        assertThatThrownBy(() -> resource.generateExercise(1L, new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, prompt, null)))
                .isInstanceOfSatisfying(BadRequestAlertException.class, exception -> assertThat(exception.getErrorKey()).isEqualTo("generationBriefRequired"));

        verify(sandboxClient, never()).hasAvailableGenerationSandboxSlot(GenerationToolchain.JAVA_GRADLE);
        verify(generationBudgetService, never()).reserveGenerationBudget(any(), any(), anyLong());
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void generateExercise_rejectsUnsupportedInstructorExamplesBeforeCapacityOrBudget() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        var request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "A new exercise\n@example Task.f(1); other() => 5", null);

        assertThatThrownBy(() -> resource.generateExercise(1L, request)).isInstanceOfSatisfying(BadRequestAlertException.class,
                exception -> assertThat(exception.getErrorKey()).isEqualTo("generationExamplesInvalid"));
        verify(sandboxClient, never()).hasAvailableGenerationSandboxSlot(GenerationToolchain.JAVA_GRADLE);
        verify(generationBudgetService, never()).reserveGenerationBudget(any(), any(), anyLong());
    }

    @Test
    void generateExercise_whenStartJobReportsActiveRun_releasesReservationAndPropagatesConflict() {
        when(agentSystemPromptService.isAuthoritativeProblemStatement(testExercise)).thenReturn(true);
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, null, null);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(agentSystemPromptService.resolvePrompt(request, testExercise)).thenReturn("RESOLVED");
        when(generationBudgetService.reserveGenerationBudget(any(), any(), anyLong())).thenReturn(new HyperionGenerationBudgetService.BudgetReservation("reservation-conflict"));
        when(jobService.startJob(eq(testUser), eq(testExercise), eq("RESOLVED"), eq(GenerationMode.GENERATE), eq("reservation-conflict"), eq(null), any(), any()))
                .thenThrow(new ConflictException("Exercise generation is already running for this exercise", "hyperionExerciseGeneration", "exerciseGenerationRunning"));

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> resource.generateExercise(1L, request));
        verify(jobService).startJob(eq(testUser), eq(testExercise), eq("RESOLVED"), eq(GenerationMode.GENERATE), eq("reservation-conflict"), eq(null), any(), any());
        verify(generationBudgetService).releaseReservation("reservation-conflict");
    }

    @Test
    void generateExercise_whenActiveRunStillOwnsSlot_returnsConflictBeforeSandboxCapacityCheck() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, null, null);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        org.mockito.Mockito.doThrow(new ConflictException("Exercise generation is already running for this exercise", "hyperionExerciseGeneration", "exerciseGenerationRunning"))
                .when(jobService).rejectIfActiveJob(1L);

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> resource.generateExercise(1L, request));

        verify(sandboxClient, never()).hasAvailableGenerationSandboxSlot(GenerationToolchain.JAVA_GRADLE);
        verify(generationBudgetService, never()).reserveGenerationBudget(any(), any(), anyLong());
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void generateExercise_withUnsupportedLanguage_throwsBadRequest() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, null, null);
        testExercise.setProgrammingLanguage(ProgrammingLanguage.PYTHON);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(false);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.generateExercise(1L, request))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("unsupportedGenerationLanguage"))
                .withMessageContaining("Whole-exercise generation is not available");
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void generateExercise_withJavaBlackboxProject_rejectsUnverifiedDejaGnuGrading() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, null, null);
        testExercise.setProjectType(ProjectType.MAVEN_BLACKBOX);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(false);

        assertThatThrownBy(() -> resource.generateExercise(1L, request)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("project type 'MAVEN_BLACKBOX'");
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(GenerationMode.class)
    void futureUnassignedExamIsRejectedBeforeCapacityOrBudget(GenerationMode mode) {
        var exam = new de.tum.cit.aet.artemis.exam.domain.Exam();
        exam.setStartDate(ZonedDateTime.now().plusDays(2));
        var group = new de.tum.cit.aet.artemis.exam.domain.ExerciseGroup();
        group.setExam(exam);
        testExercise.setExerciseGroup(group);
        testExercise.setStudentParticipations(Set.of());
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> resource.generateExercise(1L, new ExerciseGenerationRequestDTO(mode, "Create a stack exercise", null)))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("unsupportedGenerationLanguage"));
        verify(sandboxClient, never()).hasAvailableGenerationSandboxSlot(any());
        verify(generationBudgetService, never()).reserveGenerationBudget(any(), any(), anyLong());
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.revertExerciseGeneration(1L, "exam-run"))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("unsupportedGenerationLanguage"));
        verify(jobService, never()).claimRevertSlot(any(), anyLong());
    }

    @Test
    void generateExercise_whenReleaseDateIsInThePast_rejectsLiveMutation() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, null, null);
        testExercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.generateExercise(1L, request))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("exerciseAlreadyReleased"));
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    /** Instructors leave the release date empty while authoring, so an exercise without one must stay eligible even though {@code isReleased()} reports it as released. */
    @Test
    void generateExercise_withoutReleaseDateAndWithoutParticipations_startsRun() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.ADAPT, "Tighten the tests.", null);
        testExercise.setReleaseDate(null);
        testExercise.setStudentParticipations(Set.of());
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(agentSystemPromptService.resolvePrompt(request, testExercise)).thenReturn("RESOLVED");
        when(jobService.startJob(eq(testUser), eq(testExercise), eq("RESOLVED"), eq(GenerationMode.ADAPT), eq(null), any(), any(), any())).thenReturn("job-no-release-date");

        ResponseEntity<ExerciseGenerationJobStartDTO> response = resource.generateExercise(1L, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-no-release-date");
    }

    @Test
    void generateExercise_whenExerciseHasStudentParticipations_rejectsLiveMutation() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.ADAPT, null, null);
        testExercise.setStudentParticipations(Set.of(mock(StudentParticipation.class)));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));

        assertThatThrownBy(() -> resource.generateExercise(1L, request)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("without student participations");
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void generateExercise_withMissingBuildConfig_throwsBadRequest() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, null, null);
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(false);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));

        assertThatThrownBy(() -> resource.generateExercise(1L, request)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("does not support this configuration");
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void generateExercise_withNonPositiveFeedbackThreadId_throwsBadRequest() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.ADAPT, null, List.of(0L));

        assertThatThrownBy(() -> resource.generateExercise(1L, request)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Selected feedback thread ids must be positive");
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void getSupportedGenerationLanguages_returnsSortedSet() {
        // An unordered supported set must be served in a stable (natural enum) order.
        when(agentSystemPromptService.supportedGenerationLanguages()).thenReturn(Set.of(ProgrammingLanguage.PYTHON, ProgrammingLanguage.JAVA));

        ResponseEntity<List<ProgrammingLanguage>> response = resource.getSupportedGenerationLanguages();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsExactly(ProgrammingLanguage.JAVA, ProgrammingLanguage.PYTHON);
    }

    @Test
    void getExerciseGenerationStatus_whenRunIsActive_hidesRevertCapability() {
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", true, GenerationMode.ADAPT,
                List.of(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.STARTED, "go")), List.of(), false);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertibleRun("job-42", GenerationMode.ADAPT)));
        when(jobService.hasActiveJob(1L)).thenReturn(true);

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("job-42");
        assertThat(response.getBody().running()).isTrue();
        assertThat(response.getBody().mode()).isEqualTo(GenerationMode.ADAPT);
        assertThat(response.getBody().revertAvailable()).isFalse();
        assertThat(response.getBody().revertJobId()).isNull();
        assertThat(response.getBody().revertMode()).isNull();
    }

    @Test
    void getExerciseGenerationStatus_preservesActiveRunOwnership() {
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", true, GenerationMode.ADAPT, List.of(), List.of(), false, null, null, false, false);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().ownedByCaller()).isFalse();
        assertThat(response.getBody().cancellable()).isFalse();
    }

    @Test
    void getExerciseGenerationStatus_preservesSpecDocumentThroughTheRevertInfoRemap() {
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", false, GenerationMode.GENERATE, List.of(), List.of(), false, null, null, true, false,
                "# Spec\n## Rules\n- R1");
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.empty());

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().specDocument()).isEqualTo("# Spec\n## Rules\n- R1");
    }

    @Test
    void getExerciseGenerationStatusPreservesUsageAndAccountingStateThroughRevertRemap() {
        ExerciseGenerationUsageDTO usage = new ExerciseGenerationUsageDTO(2, 3, 9, 2, 100, 50, 0, false, 0.25, false, List.of("model"), List.of(), false);
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", false, GenerationMode.GENERATE, List.of(), List.of(), false, null, null, true, false, null,
                usage, ExerciseGenerationAccountingState.INCOMPLETE, null, false, null);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));

        ExerciseGenerationStatusDTO response = resource.getExerciseGenerationStatus(1L).getBody();

        assertThat(response).isNotNull();
        assertThat(response.usage()).isEqualTo(usage);
        assertThat(response.accountingState()).isEqualTo(ExerciseGenerationAccountingState.INCOMPLETE);
    }

    @Test
    void getExerciseGenerationStatus_whenOnlyRevertBaselineRemains_returnsRevertCapability() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.empty());
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertibleRun("adapt-job", GenerationMode.ADAPT)));

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("adapt-job");
        assertThat(response.getBody().mode()).isEqualTo(GenerationMode.ADAPT);
        assertThat(response.getBody().revertAvailable()).isTrue();
        assertThat(response.getBody().revertJobId()).isEqualTo("adapt-job");
        assertThat(response.getBody().revertMode()).isEqualTo(GenerationMode.ADAPT);
        assertThat(response.getBody().events()).isEmpty();
        assertThat(response.getBody().fileChanges()).isEmpty();
    }

    @Test
    void getExerciseGenerationStatus_whenOnlyGenerateBaselineRemains_preservesGenerateMode() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.empty());
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertibleRun("generate-job", GenerationMode.GENERATE)));

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().jobId()).isEqualTo("generate-job");
        assertThat(response.getBody().mode()).isEqualTo(GenerationMode.GENERATE);
        assertThat(response.getBody().revertAvailable()).isTrue();
    }

    @Test
    void getExerciseGenerationStatus_whenExerciseHasParticipations_hidesRevertCapability() {
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", false, GenerationMode.ADAPT, List.of(), List.of(), false);
        testExercise.setStudentParticipations(Set.of(mock(StudentParticipation.class)));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertibleRun("job-42", GenerationMode.ADAPT)));

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().revertAvailable()).isFalse();
    }

    @Test
    void getExerciseGenerationStatus_withoutReleaseDate_keepsRevertCapability() {
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", false, GenerationMode.ADAPT, List.of(), List.of(), false);
        testExercise.setReleaseDate(null);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertibleRun("job-42", GenerationMode.ADAPT)));

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().revertAvailable()).isTrue();
    }

    @Test
    void getExerciseGenerationStatus_whenExerciseIsReleased_hidesRevertCapability() {
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", false, GenerationMode.ADAPT, List.of(), List.of(), false);
        testExercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.of(new ExerciseGenerationRevertService.RevertibleRun("job-42", GenerationMode.ADAPT)));

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().revertAvailable()).isFalse();
    }

    @Test
    void getExerciseGenerationStatus_whenNothingRetained_returns204() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.empty());
        when(generationRevertService.findRevertibleRun(1L)).thenReturn(Optional.empty());

        ResponseEntity<ExerciseGenerationStatusDTO> response = resource.getExerciseGenerationStatus(1L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void getRetainedGenerationArtifacts_whenNothingRetained_returns404() {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getRetainedArtifacts(testUser, testExercise)).thenReturn(Optional.empty());

        ResponseEntity<ExerciseGenerationRetainedArtifactsDTO> response = resource.getRetainedGenerationArtifacts(1L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void getRetainedGenerationArtifacts_whenRetained_returnsTheCandidate() {
        ExerciseGenerationRetainedArtifactsDTO artifacts = new ExerciseGenerationRetainedArtifactsDTO("job-42", ExerciseGenerationArtifactCompleteness.COMPLETE, "Problem",
                "# Spec", List.of(new ExerciseGenerationRetainedFileDTO("template", "Main.java", "class Main {}")));
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getRetainedArtifacts(testUser, testExercise)).thenReturn(Optional.of(artifacts));

        ResponseEntity<ExerciseGenerationRetainedArtifactsDTO> response = resource.getRetainedGenerationArtifacts(1L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(artifacts);
    }

    @Test
    void cancelExerciseGeneration_whenActiveJobOwned_returns200() {
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.requestCancellation(1L, "job-42", testUser)).thenReturn(true);

        ResponseEntity<Void> response = resource.cancelExerciseGeneration(1L, "job-42");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void cancelExerciseGeneration_whenNoMatchingJob_returns404() {
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.requestCancellation(1L, "job-unknown", testUser)).thenReturn(false);

        ResponseEntity<Void> response = resource.cancelExerciseGeneration(1L, "job-unknown");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void endpoints_enforceLeastPrivilegeRoles() throws NoSuchMethodException {
        Method generate = HyperionExerciseGenerationResource.class.getMethod("generateExercise", long.class, ExerciseGenerationRequestDTO.class);
        Method status = HyperionExerciseGenerationResource.class.getMethod("getExerciseGenerationStatus", long.class);
        Method cancel = HyperionExerciseGenerationResource.class.getMethod("cancelExerciseGeneration", long.class, String.class);
        Method revert = HyperionExerciseGenerationResource.class.getMethod("revertExerciseGeneration", long.class, String.class);
        Method supported = HyperionExerciseGenerationResource.class.getMethod("getSupportedGenerationLanguages");
        Method effortProfiles = HyperionExerciseGenerationResource.class.getMethod("getGenerationEffortProfiles");
        Method metadataSuggestion = HyperionExerciseGenerationResource.class.getMethod("suggestGenerationMetadata", long.class,
                ExerciseGenerationMetadataSuggestionRequestDTO.class);

        assertThat(generate.getAnnotation(EnforceAtLeastEditorInExercise.class)).isNotNull();
        assertThat(status.getAnnotation(EnforceAtLeastEditorInExercise.class)).isNotNull();
        assertThat(cancel.getAnnotation(EnforceAtLeastEditorInExercise.class)).isNotNull();
        assertThat(revert.getAnnotation(EnforceAtLeastEditorInExercise.class)).isNotNull();
        // Static metadata without any Artemis data, so being authenticated is enough.
        assertThat(supported.getAnnotation(EnforceAtLeastStudent.class)).isNotNull();
        assertThat(effortProfiles.getAnnotation(EnforceAtLeastStudent.class)).isNotNull();
        // Asked before the exercise exists, so it is gated on the course the exercise will live in rather than on the exercise.
        assertThat(metadataSuggestion.getAnnotation(EnforceAtLeastEditorInCourse.class)).isNotNull();
    }

    @Test
    void everyEndpointIsGatedOnTheExerciseGenerationFeatureToggle() {
        // Class-level, so an endpoint added here cannot forget it: without the toggle the whole resource is absent rather than reachable.
        assertThat(HyperionExerciseGenerationResource.class.getAnnotation(Conditional.class)).isNotNull()
                .satisfies(conditional -> assertThat(conditional.value()).containsExactly(HyperionExerciseGenerationEnabled.class));
    }

    @Test
    void suggestGenerationMetadata_returnsTheDerivedMetadataForTheCourse() {
        ExerciseGenerationMetadataSuggestionResponseDTO suggestion = new ExerciseGenerationMetadataSuggestionResponseDTO("Bubble Sort", "bubblesort", "de.tum.cit.aet.bubblesort",
                DifficultyLevel.EASY, 10);
        when(metadataSuggestionService.suggestMetadata(5L, "Build a bubble sort exercise.", ProjectType.GRADLE_GRADLE)).thenReturn(suggestion);

        ResponseEntity<ExerciseGenerationMetadataSuggestionResponseDTO> response = resource.suggestGenerationMetadata(5L,
                new ExerciseGenerationMetadataSuggestionRequestDTO("Build a bubble sort exercise.", ProjectType.GRADLE_GRADLE));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull().isEqualTo(suggestion);
    }

    /** A resource wired to a deployment that configures two profiles. */
    private HyperionExerciseGenerationResource resourceWithProfiles() {
        HyperionAgentProperties properties = new HyperionAgentProperties();
        properties.setMaxTokensPerJob(3_000_000L);
        properties.setMaxJobDuration(Duration.ofMinutes(45));
        LinkedHashMap<String, HyperionAgentProperties.EffortProfileProperties> profiles = new LinkedHashMap<>();
        HyperionAgentProperties.EffortProfileProperties draft = new HyperionAgentProperties.EffortProfileProperties();
        draft.setLabel("Quick draft");
        draft.setLlmPreset("draft");
        draft.setMaxTokensPerJob(600_000L);
        draft.setMaxJobDuration(Duration.ofMinutes(12));
        profiles.put("draft", draft);
        HyperionAgentProperties.EffortProfileProperties standard = new HyperionAgentProperties.EffortProfileProperties();
        standard.setLabel("Standard");
        profiles.put("standard", standard);
        properties.setProfiles(profiles);
        return createResource(new HyperionEffortProfileService(properties));
    }

    private void stubHappyPath(ExerciseGenerationRequestDTO request) {
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(agentSystemPromptService.isGenerationSupported(testExercise)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(agentSystemPromptService.resolvePrompt(request, testExercise)).thenReturn("RESOLVED");
    }

    @Test
    void getGenerationEffortProfiles_returnsNameAndLabelOnly() {
        List<ExerciseGenerationEffortProfileDTO> profiles = resourceWithProfiles().getGenerationEffortProfiles().getBody();

        assertThat(profiles).containsExactly(new ExerciseGenerationEffortProfileDTO("draft", "Quick draft"), new ExerciseGenerationEffortProfileDTO("standard", "Standard"));
    }

    @Test
    void getGenerationEffortProfiles_withoutConfiguredProfiles_isEmpty() {
        assertThat(resource.getGenerationEffortProfiles().getBody()).isEmpty();
    }

    @Test
    void generateExercise_withAnUnknownEffortProfile_isRejectedBeforeAnythingIsReserved() {
        // Fail closed: a silent fallback to the default profile is how an instructor gets a surprise bill.
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "brief", null, "thorough", null, null);
        HyperionExerciseGenerationResource profiled = resourceWithProfiles();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> profiled.generateExercise(1L, request))
                .satisfies(exception -> assertThat(exception.getBody().getProperties()).containsEntry("message", "error.unknownEffortProfile"));

        verify(generationBudgetService, never()).reserveGenerationBudget(any(), any(), anyLong());
        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void generateExercise_withAnEffortProfile_reservesAndStartsUnderThatProfile() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "brief", null, "draft", null, null);
        stubHappyPath(request);
        ArgumentCaptor<HyperionGenerationSettings> settings = ArgumentCaptor.forClass(HyperionGenerationSettings.class);

        resourceWithProfiles().generateExercise(1L, request);

        verify(generationBudgetService).reserveGenerationBudget(any(), any(), eq(600_000L));
        verify(jobService).startJob(any(), any(), any(), any(), any(), any(), settings.capture(), any());
        assertThat(settings.getValue().name()).isEqualTo("draft");
        assertThat(settings.getValue().maxJobDuration()).isEqualTo(Duration.ofMinutes(12));
    }

    @Test
    void generateExercise_withRequestedBoundsBelowTheProfile_narrowsBoth() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "brief", null, "draft", 50_000L, Duration.ofMinutes(5));
        stubHappyPath(request);
        ArgumentCaptor<HyperionGenerationSettings> settings = ArgumentCaptor.forClass(HyperionGenerationSettings.class);

        resourceWithProfiles().generateExercise(1L, request);

        // The reservation is sized to what the run may actually spend, not to the profile ceiling.
        verify(generationBudgetService).reserveGenerationBudget(any(), any(), eq(50_000L));
        verify(jobService).startJob(any(), any(), any(), any(), any(), any(), settings.capture(), any());
        assertThat(settings.getValue().maxJobDuration()).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void generateExercise_withRequestedBoundsAboveTheProfile_clampsInsteadOfWidening() {
        // A request may only tighten; clamping rather than rejecting means a client never has to know the server's ceiling to construct a valid request.
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "brief", null, "draft", 900_000_000L, Duration.ofHours(9));
        stubHappyPath(request);
        ArgumentCaptor<HyperionGenerationSettings> settings = ArgumentCaptor.forClass(HyperionGenerationSettings.class);

        resourceWithProfiles().generateExercise(1L, request);

        verify(generationBudgetService).reserveGenerationBudget(any(), any(), eq(600_000L));
        verify(jobService).startJob(any(), any(), any(), any(), any(), any(), settings.capture(), any());
        assertThat(settings.getValue().maxJobDuration()).isEqualTo(Duration.ofMinutes(12));
    }

    @Test
    void generateExercise_withANonPositiveRequestedDuration_isRejected() {
        // Clamping is right for "at most N", but a zero or negative N has no run it could have meant, so it is rejected rather than turned into the ceiling.
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "brief", null, null, null, Duration.ZERO);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.generateExercise(1L, request))
                .satisfies(exception -> assertThat(exception.getBody().getProperties()).containsEntry("message", "error.invalidMaxJobDuration"));

        verify(jobService, never()).startJob(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void generateExercise_withoutConfiguredProfiles_stillRejectsANamedProfile() {
        ExerciseGenerationRequestDTO request = new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, "brief", null, "draft", null, null);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.generateExercise(1L, request));
    }

    @Test
    void getExerciseGenerationStatus_carriesTheResolvedEffortProfileThrough() {
        ExerciseGenerationStatusDTO status = new ExerciseGenerationStatusDTO("job-42", false, GenerationMode.GENERATE, List.of(), List.of(), false, null, null, true, false, null,
                null, ExerciseGenerationAccountingState.COMPLETE, "thorough", false, null);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.getStatus(testUser, testExercise)).thenReturn(Optional.of(status));

        assertThat(resource.getExerciseGenerationStatus(1L).getBody()).isNotNull().extracting(ExerciseGenerationStatusDTO::effortProfile).isEqualTo("thorough");
    }

    private HyperionExerciseGenerationResource createResource(HyperionEffortProfileService profiles) {
        return createResource(profiles, generationRevertService);
    }

    private HyperionExerciseGenerationResource createResource(HyperionEffortProfileService profiles, ExerciseGenerationRevertService revertService) {
        var seeds = mock(GenerationSeedService.class);
        when(seeds.readTestHarness(any())).thenReturn(Map.of("build.gradle", "testImplementation 'de.tum.cit.ase:ares:2.2.1'\napply from: 'gradle/AresReservedPackages.gradle'",
                "gradle/AresReservedPackages.gradle", "de/tum/cit/ase/ares/** org/junit/**", "SecurityPolicy.yaml", "trustedPackages: []"));
        var capabilities = new GenerationCapabilityService(agentSystemPromptService, auxiliaryRepositoryRepository, jobService, sandboxClient, seeds);
        var admission = new GenerationAdmissionService(programmingExerciseRepository, capabilities, jobService, agentSystemPromptService, reviewCommentContextRenderer,
                sandboxClient, generationBudgetService, generationCapacityHealthIndicator, profiles);
        return new HyperionExerciseGenerationResource(userRepository, programmingExerciseRepository, capabilities, jobService, agentSystemPromptService, admission, revertService,
                profiles, metadataSuggestionService);
    }

    @ParameterizedTest
    @CsvSource({ "manual-template, false, false", "manual-template, true, false", "manual-solution, false, false", "adapted-template, false, true" })
    void repositoryRefusalReleasesOnlyConfirmedNoWriteFirstAttempts(String scenario, boolean recovering, boolean throwingWrite, @TempDir Path temporaryDirectory) throws Exception {
        GitService gitService = mock(GitService.class);
        GenerationPersistenceService persistenceService = mock(GenerationPersistenceService.class,
                invocation -> invocation.getMethod().getReturnType() == boolean.class ? true : RETURNS_DEFAULTS.answer(invocation));
        LocalVCRepositoryUri templateUri = mock(LocalVCRepositoryUri.class);
        LocalVCRepositoryUri solutionUri = mock(LocalVCRepositoryUri.class);
        Repository templateRepository = mock(Repository.class);
        Repository solutionRepository = mock(Repository.class);
        testExercise = spy(testExercise);
        testExercise.setProblemStatement("generated statement");
        testExercise.setTitle("Generated title");
        doReturn(templateUri).when(testExercise).getRepositoryURI(RepositoryType.TEMPLATE);
        doReturn(solutionUri).when(testExercise).getRepositoryURI(RepositoryType.SOLUTION);
        when(gitService.getOrCheckoutRepositoryOnBranch(eq(templateUri), any(Path.class), eq("main"))).thenReturn(templateRepository);
        when(gitService.getOrCheckoutRepositoryOnBranch(eq(solutionUri), any(Path.class), eq("main"))).thenReturn(solutionRepository);
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn(scenario.equals("manual-template") ? "manual-template" : "adapted-template");
        when(gitService.getLastCommitHash(solutionUri, "main")).thenReturn(scenario.equals("manual-solution") ? "manual-solution" : "adapted-solution");
        if (throwingWrite) {
            doThrow(new IllegalStateException("Push outcome unknown")).when(gitService).resetToCommitAndForcePush(templateRepository, "old-template", "adapted-template", "main");
        }
        var recovery = mock(GenerationVersionRecoveryService.class);
        var metadata = mock(GenerationRestoreMetadataService.class);
        var testCases = mock(GenerationRestoreTestCasesService.class);
        when(metadata.canRestore(eq(1L), any())).thenReturn(true);
        when(testCases.canRestore(eq(1L), any())).thenReturn(true);
        var baseline = new ExerciseGenerationBaseline("adapt-job", GenerationMode.ADAPT, Map.of(RepositoryType.TEMPLATE, "old-template", RepositoryType.SOLUTION, "old-solution"),
                Map.of(RepositoryType.TEMPLATE, "adapted-template", RepositoryType.SOLUTION, "adapted-solution"), "old statement", "Old title", "generated statement",
                "Generated title", "main", GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY);
        var pair = new GenerationVersionRecoveryService.Recovery("adapt-job", 82L, null, null, baseline);
        when(recovery.find(1L)).thenReturn(Optional.of(pair));
        var realRevertService = new ExerciseGenerationRevertService(recovery, metadata, testCases,
                new GenerationRepositoryRevertService(gitService, new TempFileUtilService(temporaryDirectory)), persistenceService, "main",
                new de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService(
                        new de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService(), false));
        resource = createResource(effortProfileService, realRevertService);
        when(programmingExerciseRepository.findWithAllParticipationsById(1L)).thenReturn(Optional.of(testExercise));
        when(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(1L)).thenReturn(true);
        when(userRepository.getUserWithAuthorities()).thenReturn(testUser);
        when(jobService.claimRevertSlot(testUser, 1L)).thenReturn("revert-slot");
        when(jobService.isOwnedActiveJob(1L, "revert-slot")).thenReturn(true);
        when(jobService.isRevertRecoveryRetry("revert-slot")).thenReturn(recovering);

        var response = resource.revertExerciseGeneration(1L, "adapt-job");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().fullyReverted()).isFalse();
        boolean writeAttempted = !scenario.equals("manual-template");
        verify(gitService, times(writeAttempted ? 1 : 0)).resetToCommitAndForcePush(any(), any(), any(), any());
        assertThat(response.getBody().revertedRepositories()).hasSize(scenario.equals("manual-solution") ? 1 : 0);
        assertThat(mockingDetails(persistenceService).getInvocations()).noneMatch(invocation -> invocation.getMethod().getName().equals("resyncAfterRevertWithSignal"));
        if (recovering || writeAttempted) {
            verify(jobService, never()).clearRevertSlot(1L, "revert-slot");
            verify(jobService).retainRevertRecoverySlot(1L, "revert-slot");
        }
        else {
            verify(jobService).clearRevertSlot(1L, "revert-slot");
            verify(jobService, never()).retainRevertRecoverySlot(1L, "revert-slot");
        }
        assertThat(realRevertService.findRevertibleJobId(1L)).contains("adapt-job");
    }
}

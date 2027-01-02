package de.tum.cit.aet.artemis.hyperion.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.aiworker.domain.WorkerState;
import de.tum.cit.aet.artemis.aiworker.dto.WorkerStatusDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

/**
 * Spring MVC authorization matrix for {@link HyperionExerciseGenerationResource}: {@link HyperionExerciseGenerationResourceTest} only reflects on the {@code @EnforceAtLeast...}
 * annotations, so the security filters, route mapping and enforcement aspects never run there; they do here.
 * <p>
 * Runs in the common LocalCI + LocalVC context, where generation is enabled and only the external worker transport is mocked. Every "role passed" row hits a real, side-effect-free
 * validation branch: the fixture exercise uses
 * {@link ProjectType#MAVEN_BLACKBOX}, which the real {@code LanguageGenerationProfile} rejects with a 400, and status/cancel/revert resolve to their "nothing retained yet"
 * branch. A 400/204/404 row is therefore the expected response for an authorized caller, distinct from the 401/403 rows — which is what proves the boundary.
 */
class HyperionExerciseGenerationResourceIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "hypgenresource";

    /** Instructor outside the course's prefix-restricted groups; exercises the cross-course branch of {@code @EnforceAtLeastEditorInExercise}. */
    private static final String OTHER_PREFIX = "hypgenresourceother";

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private de.tum.cit.aet.artemis.exam.util.ExamUtilService examUtilService;

    private long courseId;

    private long exerciseId;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(OTHER_PREFIX, 0, 0, 0, 1);
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        courseId = course.getId();
        userUtilService.addStudentToCourse(TEST_PREFIX + "student1", course);
        userUtilService.addTeachingAssistantToCourse(TEST_PREFIX + "tutor1", course);
        userUtilService.addEditorToCourse(TEST_PREFIX + "editor1", course);
        userUtilService.addInstructorToCourse(TEST_PREFIX + "instructor1", course);
        ProgrammingExercise programmingExercise = (ProgrammingExercise) course.getExercises().iterator().next();
        // MAVEN_BLACKBOX (unverified DejaGnu grading) is a real project type LanguageGenerationProfile rejects, so an authorized caller deterministically hits generateExercise's
        // "unsupportedGenerationLanguage" 400 branch instead of reaching the sandbox/orchestration/LLM collaborators.
        programmingExercise.setProjectType(ProjectType.MAVEN_BLACKBOX);
        exerciseId = programmingExerciseRepository.save(programmingExercise).getId();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void walkthroughRequiresCourseEditorAccess() throws Exception {
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/programming-exercises/student-walkthrough", courseId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"prompt\":\"Calculate postage\"}")).andExpect(status().isForbidden());
        Mockito.verify(azureOpenAiChatModel, Mockito.never()).call(Mockito.any(Prompt.class));
    }

    private MockHttpServletRequestBuilder briefQuestions(String brief) {
        return post("/api/hyperion/courses/{courseId}/programming-exercises/generation/brief-questions", courseId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"prompt\":\"" + brief + "\"}");
    }

    @Test
    @WithAnonymousUser
    void briefQuestionsRequireAuthentication() throws Exception {
        request.performMvcRequest(briefQuestions("Stacks")).andExpect(status().isUnauthorized());
        Mockito.verify(azureOpenAiChatModel, Mockito.never()).call(Mockito.any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void briefQuestionsRejectTutors() throws Exception {
        request.performMvcRequest(briefQuestions("Stacks")).andExpect(status().isForbidden());
        Mockito.verify(azureOpenAiChatModel, Mockito.never()).call(Mockito.any(Prompt.class));
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void briefQuestionsRejectForeignInstructors() throws Exception {
        request.performMvcRequest(briefQuestions("Stacks")).andExpect(status().isForbidden());
        Mockito.verify(azureOpenAiChatModel, Mockito.never()).call(Mockito.any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void briefQuestionsRejectBlankAndOversizedInputBeforeCallingTheModel() throws Exception {
        request.performMvcRequest(briefQuestions(" ")).andExpect(status().isBadRequest());
        request.performMvcRequest(briefQuestions("a".repeat(8001))).andExpect(status().isBadRequest());
        Mockito.verify(azureOpenAiChatModel, Mockito.never()).call(Mockito.any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void briefQuestionsAcceptAnEditorsShortIdea() throws Exception {
        String answer = """
                {"questions":[{"question":"What should students design?","recommendation":"Students choose how to store the elements."}]}
                """;
        Mockito.when(azureOpenAiChatModel.call(Mockito.any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(answer)))));
        request.performMvcRequest(briefQuestions("Stacks")).andExpect(status().isOk()).andExpect(jsonPath("$[0].question").value("What should students design?"))
                .andExpect(jsonPath("$[0].recommendation").value("Students choose how to store the elements."));
        Mockito.verify(azureOpenAiChatModel).call(Mockito.any(Prompt.class));
    }

    private static final String VARIANT_REQUEST = """
            {"domainText":"A library","placement":{"type":"STANDALONE"}}
            """;

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void programmingVariant_cannotUseLegacyQuizPipeline() throws Exception {
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        exercise.setProjectType(ProjectType.PLAIN_GRADLE);
        programmingExerciseRepository.save(exercise);
        request.performMvcRequest(post("/api/hyperion/exercises/" + exerciseId + "/generate-variant").contentType(MediaType.APPLICATION_JSON).content(VARIANT_REQUEST))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("unsupportedType"));
    }

    @Test
    @WithAnonymousUser
    void programmingVariant_anonymous_isUnauthorized() throws Exception {
        request.performMvcRequest(
                post("/api/hyperion/programming-exercises/" + exerciseId + "/generation/variants").contentType(MediaType.APPLICATION_JSON).content(VARIANT_REQUEST))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void programmingVariant_student_isForbidden() throws Exception {
        request.performMvcRequest(
                post("/api/hyperion/programming-exercises/" + exerciseId + "/generation/variants").contentType(MediaType.APPLICATION_JSON).content(VARIANT_REQUEST))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void programmingVariant_foreignInstructor_isForbidden() throws Exception {
        request.performMvcRequest(
                post("/api/hyperion/programming-exercises/" + exerciseId + "/generation/variants").contentType(MediaType.APPLICATION_JSON).content(VARIANT_REQUEST))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void programmingVariant_editor_rejectsUnsupportedConfigurationBeforeProvisioning() throws Exception {
        request.performMvcRequest(
                post("/api/hyperion/programming-exercises/" + exerciseId + "/generation/variants").contentType(MediaType.APPLICATION_JSON).content(VARIANT_REQUEST))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("unsupportedGenerationLanguage"));
    }

    @Test
    void generationEligibilityAcceptsDatelessAndFutureDraftsButRejectsReleasedExercises() {
        var exercise = programmingExerciseRepository.findById(exerciseId).orElseThrow();
        exercise.setReleaseDate(null);
        exercise.setStartDate(null);
        programmingExerciseRepository.saveAndFlush(exercise);
        org.assertj.core.api.Assertions.assertThat(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(exerciseId)).isTrue();
        exercise.setReleaseDate(java.time.ZonedDateTime.now().plusDays(1));
        programmingExerciseRepository.saveAndFlush(exercise);
        org.assertj.core.api.Assertions.assertThat(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(exerciseId)).isTrue();
        exercise.setReleaseDate(java.time.ZonedDateTime.now().minusDays(1));
        exercise.setStartDate(java.time.ZonedDateTime.now().plusDays(2));
        programmingExerciseRepository.saveAndFlush(exercise);
        org.assertj.core.api.Assertions.assertThat(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(exerciseId)).isFalse();
    }

    @Test
    void generationEligibilityRejectsFutureExamEvenBeforeStudentAssignment() {
        var exercise = programmingExerciseRepository.findById(exerciseId).orElseThrow();
        var exam = examUtilService.addExamWithExerciseGroup(exercise.getCourseViaExerciseGroupOrCourseMember(), true);
        org.assertj.core.api.Assertions.assertThat(exam.getStartDate()).isAfter(java.time.ZonedDateTime.now());
        exercise.setCourse(null);
        exercise.setReleaseDate(null);
        exercise.setExerciseGroup(exam.getExerciseGroups().getFirst());
        programmingExerciseRepository.saveAndFlush(exercise);

        org.assertj.core.api.Assertions.assertThat(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(exerciseId)).isFalse();
    }

    @Test
    @WithAnonymousUser
    void capabilitiesRequireAuthentication() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generation/capabilities", exerciseId)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void capabilitiesRejectStudents() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generation/capabilities", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void capabilitiesRejectForeignInstructors() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generation/capabilities", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void capabilitiesTellEditorsWhenTheConfigurationIsUnsupported() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generation/capabilities", exerciseId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.supported").value(false)).andExpect(jsonPath("$.canCreateVariant").value(false))
                .andExpect(jsonPath("$.restriction").value("unsupportedGenerationLanguage"));
    }

    @Test
    @WithAnonymousUser
    void generationWorkers_anonymous_isUnauthorized() throws Exception {
        request.performMvcRequest(get("/api/aiworker/admin/workers")).andExpect(status().isUnauthorized());
        Mockito.verify(aiWorkers, Mockito.never()).workerStatuses();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void generationWorkers_instructor_isForbidden() throws Exception {
        request.performMvcRequest(get("/api/aiworker/admin/workers")).andExpect(status().isForbidden());
        Mockito.verify(aiWorkers, Mockito.never()).workerStatuses();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void generationWorkers_admin_returnsDiagnosticSnapshot() throws Exception {
        Mockito.when(aiWorkers.workerStatuses()).thenReturn(List.of(new WorkerStatusDTO("worker-1", WorkerState.OFFLINE, null, null, null, null, false)));
        request.performMvcRequest(get("/api/aiworker/admin/workers")).andExpect(status().isOk()).andExpect(jsonPath("$[0].workerId").value("worker-1"))
                .andExpect(jsonPath("$[0].state").value("OFFLINE")).andExpect(jsonPath("$[0].lastHeartbeat").doesNotExist());
    }

    @Test
    @WithAnonymousUser
    void recoveryRequiresAuthentication() throws Exception {
        request.performMvcRequest(get("/api/hyperion/admin/exercises/{exerciseId}/wedged-slot", exerciseId)).andExpect(status().isUnauthorized());
        request.performMvcRequest(delete("/api/hyperion/admin/exercises/{exerciseId}/wedged-slot/token", exerciseId).param("reason", "incident"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void recoveryRejectsCourseInstructor() throws Exception {
        request.performMvcRequest(get("/api/hyperion/admin/exercises/{exerciseId}/wedged-slot", exerciseId)).andExpect(status().isForbidden());
        request.performMvcRequest(delete("/api/hyperion/admin/exercises/{exerciseId}/wedged-slot/token", exerciseId).param("reason", "incident")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void recoveryAdminReachesValidationAndExactTokenLookup() throws Exception {
        request.performMvcRequest(get("/api/hyperion/admin/exercises/{exerciseId}/wedged-slot", exerciseId)).andExpect(status().isNotFound());
        request.performMvcRequest(delete("/api/hyperion/admin/exercises/{exerciseId}/wedged-slot/token", exerciseId).param("reason", "incident")).andExpect(status().isNotFound());
        request.performMvcRequest(delete("/api/hyperion/admin/exercises/{exerciseId}/wedged-slot/token", exerciseId).param("reason", " ")).andExpect(status().isBadRequest());
    }

    private String generateExerciseRequestBody() throws Exception {
        return objectMapper.writeValueAsString(new ExerciseGenerationRequestDTO(GenerationMode.GENERATE, null, null));
    }

    @Test
    @WithAnonymousUser
    void generateExercise_anonymous_returnsUnauthorized() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise", exerciseId).contentType(MediaType.APPLICATION_JSON)
                .content(generateExerciseRequestBody())).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void generateExercise_student_returnsForbidden() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise", exerciseId).contentType(MediaType.APPLICATION_JSON)
                .content(generateExerciseRequestBody())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void generateExercise_tutor_returnsForbidden() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise", exerciseId).contentType(MediaType.APPLICATION_JSON)
                .content(generateExerciseRequestBody())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void refinementUsesTheCurrentCommitAuthorAndKeepsMissingJobsPrivate() throws Exception {
        String base = "/api/hyperion/programming-exercises/{exerciseId}/refinements";
        request.performMvcRequest(post(base + "/STATEMENT", exerciseId).contentType(MediaType.APPLICATION_JSON).content(generateExerciseRequestBody()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("refinementInstructionsRequired"));
        request.performMvcRequest(get(base + "/jobs/missing/preview", exerciseId)).andExpect(status().isNotFound());
        request.performMvcRequest(post(base + "/jobs/missing/approve/digest", exerciseId)).andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotStartReadOrApproveARefinement() throws Exception {
        String base = "/api/hyperion/programming-exercises/{exerciseId}/refinements";
        request.performMvcRequest(post(base + "/STATEMENT", exerciseId).contentType(MediaType.APPLICATION_JSON).content(generateExerciseRequestBody()))
                .andExpect(status().isForbidden());
        request.performMvcRequest(get(base + "/jobs/other/preview", exerciseId)).andExpect(status().isForbidden());
        request.performMvcRequest(post(base + "/jobs/other/approve/digest", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void generateExercise_editor_passesAuthorizationAndReachesRealValidation() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise", exerciseId).contentType(MediaType.APPLICATION_JSON)
                .content(generateExerciseRequestBody())).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void generateExercise_wrongCourseInstructor_returnsForbidden() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise", exerciseId).contentType(MediaType.APPLICATION_JSON)
                .content(generateExerciseRequestBody())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void generateExercise_admin_passesAuthorizationAndReachesRealValidation() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise", exerciseId).contentType(MediaType.APPLICATION_JSON)
                .content(generateExerciseRequestBody())).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void draftPreview_studentCannotReadGradingMaterial() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/artifacts", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void draftPreview_editorWithoutARetainedRunReceivesNotFound() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/artifacts", exerciseId)).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void getExerciseGenerationStatus_anonymous_returnsUnauthorized() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/status", exerciseId)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getExerciseGenerationStatus_student_returnsForbidden() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/status", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getExerciseGenerationStatus_tutor_returnsForbidden() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/status", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getExerciseGenerationStatus_editor_passesAuthorizationAndReturnsNoContent() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/status", exerciseId)).andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void getExerciseGenerationStatus_wrongCourseInstructor_returnsForbidden() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/status", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void getExerciseGenerationStatus_admin_passesAuthorizationAndReturnsNoContent() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/status", exerciseId)).andExpect(status().isNoContent());
    }

    @Test
    @WithAnonymousUser
    void cancelExerciseGeneration_anonymous_returnsUnauthorized() throws Exception {
        request.performMvcRequest(delete("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/jobs/{jobId}", exerciseId, "job-1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void cancelExerciseGeneration_student_returnsForbidden() throws Exception {
        request.performMvcRequest(delete("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/jobs/{jobId}", exerciseId, "job-1")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void cancelExerciseGeneration_tutor_returnsForbidden() throws Exception {
        request.performMvcRequest(delete("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/jobs/{jobId}", exerciseId, "job-1")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void cancelExerciseGeneration_editor_passesAuthorizationAndReturnsNotFound() throws Exception {
        request.performMvcRequest(delete("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/jobs/{jobId}", exerciseId, "job-1")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void cancelExerciseGeneration_wrongCourseInstructor_returnsForbidden() throws Exception {
        request.performMvcRequest(delete("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/jobs/{jobId}", exerciseId, "job-1")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void cancelExerciseGeneration_admin_passesAuthorizationAndReturnsNotFound() throws Exception {
        request.performMvcRequest(delete("/api/hyperion/programming-exercises/{exerciseId}/generate-exercise/jobs/{jobId}", exerciseId, "job-1")).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void revertExerciseGeneration_anonymous_returnsUnauthorized() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generation/runs/adapt-job/revert", exerciseId)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void revertExerciseGeneration_student_returnsForbidden() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generation/runs/adapt-job/revert", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void revertExerciseGeneration_tutor_returnsForbidden() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generation/runs/adapt-job/revert", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void revertExerciseGeneration_editor_passesAuthorizationAndReturnsNotFound() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generation/runs/adapt-job/revert", exerciseId)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void revertExerciseGeneration_wrongCourseInstructor_returnsForbidden() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generation/runs/adapt-job/revert", exerciseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void revertExerciseGeneration_admin_passesAuthorizationAndReturnsNotFound() throws Exception {
        request.performMvcRequest(post("/api/hyperion/programming-exercises/{exerciseId}/generation/runs/adapt-job/revert", exerciseId)).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void getSupportedGenerationLanguages_anonymous_returnsUnauthorized() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/generation/supported-languages")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getSupportedGenerationLanguages_student_returnsOk() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/generation/supported-languages")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getSupportedGenerationLanguages_tutor_returnsOk() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/generation/supported-languages")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getSupportedGenerationLanguages_editor_returnsOk() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/generation/supported-languages")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void getSupportedGenerationLanguages_instructorOfUnrelatedCourse_returnsOk() throws Exception {
        // Static language metadata is available to every authenticated user, independent of course membership.
        request.performMvcRequest(get("/api/hyperion/programming-exercises/generation/supported-languages")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void getSupportedGenerationLanguages_admin_returnsOk() throws Exception {
        request.performMvcRequest(get("/api/hyperion/programming-exercises/generation/supported-languages")).andExpect(status().isOk());
    }

    @Autowired
    private de.tum.cit.aet.artemis.localci.service.LocalVCLocalCITestService localVCLocalCITestService;

    @Autowired
    private de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService programmingExerciseMutationGuard;

    @Autowired
    private de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository submissionPolicyRepository;

    @Autowired
    private de.tum.cit.aet.artemis.exercise.repository.ExerciseVersionTestRepository exerciseVersionRepository;

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void submissionPolicyMutationRecordsSynchronousVersionWhenCoordinationIsEnabled() throws Exception {
        org.assertj.core.api.Assertions.assertThat(programmingExerciseMutationGuard.isCoordinationEnabled()).isTrue();
        var exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exerciseId).orElseThrow();
        de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, exercise);
        programmingExerciseRepository.saveAndFlush(exercise);
        var original = exerciseVersionRepository.findTopByExerciseIdOrderByCreatedDateDesc(exerciseId).map(version -> version.getId());
        try {
            var dto = new de.tum.cit.aet.artemis.programming.dto.SubmissionPolicyDTO(null, "lock_repository", 7, null, false);
            var response = request.postWithResponseBody("/api/programming/programming-exercises/" + exerciseId + "/submission-policy", dto,
                    de.tum.cit.aet.artemis.programming.dto.SubmissionPolicyDTO.class, org.springframework.http.HttpStatus.CREATED);
            org.assertj.core.api.Assertions.assertThat(response.id()).isNotNull();
            var stored = submissionPolicyRepository.findAllByProgrammingExerciseIds(java.util.Set.of(exerciseId));
            org.assertj.core.api.Assertions.assertThat(stored).hasSize(1);
            org.assertj.core.api.Assertions.assertThat(stored.iterator().next().getSubmissionLimit()).isEqualTo(7);
            var version = exerciseVersionRepository.findTopByExerciseIdOrderByCreatedDateDesc(exerciseId).orElseThrow();
            org.assertj.core.api.Assertions.assertThat(java.util.Optional.of(version.getId())).isNotEqualTo(original);
            org.assertj.core.api.Assertions.assertThat(version.getExerciseSnapshot().programmingData().submissionPolicy().submissionLimit()).isEqualTo(7);
        }
        finally {
            de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil.cleanupTrackedRepositories();
        }
    }

}

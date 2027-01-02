package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Guards the slices of the committed application specification ({@code config/openapi/openapi.yaml}) that are deliberately limited, so that a regeneration
 * that scans more, or less, than intended fails here instead of silently changing the generated client.
 */
@Tag("ArchitectureTest")
class OpenApiSpecificationTest {

    private static final Path APPLICATION_SPECIFICATION = Path.of("config", "openapi", "openapi.yaml");

    private static final List<String> HTTP_METHODS = List.of("get", "put", "post", "patch", "delete", "head", "options", "trace");

    private static final String FILE_UPLOAD_SEARCH = "/api/fileupload/file-upload-exercises";

    private static final String FILE_UPLOAD_EXERCISE = "/api/fileupload/file-upload-exercises/{exerciseId}";

    private static final String FILE_UPLOAD_SUBMISSION_WITHOUT_ASSESSMENT = "/api/fileupload/exercises/{exerciseId}/file-upload-submission-without-assessment";

    private static final String FILE_UPLOAD_SUBMISSION_CREATION = "/api/fileupload/exercises/{exerciseId}/file-upload-submissions";

    private static JsonNode specification;

    @BeforeAll
    static void readSpecification() throws IOException {
        specification = YAMLMapper.builder().build().readTree(APPLICATION_SPECIFICATION.toFile());
    }

    /**
     * Every Atlas endpoint is part of the application specification. The endpoints of the agent and the orchestrator exist only with a language model, so they disappear if
     * {@code gradle/openapi.gradle} no longer enables it.
     */
    @Test
    void applicationSpecificationExposesExactlyTheAtlasOperations() {
        assertThat(operationsWithPrefix("/api/atlas/")).containsExactlyInAnyOrder("get /api/atlas/standardized-competencies/{competencyId}",
                "get /api/atlas/standardized-competencies/for-tree-view", "get /api/atlas/standardized-competencies/sources", "get /api/atlas/courses/{courseId}/prerequisites",
                "put /api/atlas/courses/{courseId}/prerequisites", "post /api/atlas/courses/{courseId}/prerequisites", "get /api/atlas/courses/{courseId}/competencies",
                "put /api/atlas/courses/{courseId}/competencies", "post /api/atlas/courses/{courseId}/competencies", "post /api/atlas/courses/{courseId}/prerequisites/import",
                "post /api/atlas/courses/{courseId}/prerequisites/import/bulk", "post /api/atlas/courses/{courseId}/prerequisites/import-standardized",
                "post /api/atlas/courses/{courseId}/prerequisites/import-all", "post /api/atlas/courses/{courseId}/prerequisites/bulk",
                "post /api/atlas/courses/{courseId}/competencies/import", "post /api/atlas/courses/{courseId}/competencies/import/bulk",
                "post /api/atlas/courses/{courseId}/competencies/import-standardized", "post /api/atlas/courses/{courseId}/competencies/import-all",
                "post /api/atlas/courses/{courseId}/competencies/generated-from-hyperion-checklist", "post /api/atlas/courses/{courseId}/competencies/bulk",
                "post /api/atlas/courses/{courseId}/competencies/bulk/generated-from-description", "get /api/atlas/courses/{courseId}/prerequisites/{prerequisiteId}",
                "delete /api/atlas/courses/{courseId}/prerequisites/{prerequisiteId}", "get /api/atlas/courses/{courseId}/competencies/{competencyId}",
                "delete /api/atlas/courses/{courseId}/competencies/{competencyId}", "put /api/atlas/courses/{courseId}/learning-paths/generate-missing",
                "put /api/atlas/courses/{courseId}/learning-paths/enable", "post /api/atlas/courses/{courseId}/learning-path",
                "patch /api/atlas/learning-paths/{learningPathId}/start", "get /api/atlas/learning-paths/{learningPathId}",
                "get /api/atlas/learning-paths/{learningPathId}/relative-navigation", "get /api/atlas/learning-paths/{learningPathId}/navigation",
                "get /api/atlas/learning-paths/{learningPathId}/navigation-overview", "get /api/atlas/learning-paths/{learningPathId}/competency-progress",
                "get /api/atlas/learning-paths/{learningPathId}/competency-graph", "get /api/atlas/learning-paths/{learningPathId}/competencies",
                "get /api/atlas/learning-paths/{learningPathId}/competencies/{competencyId}/learning-objects", "get /api/atlas/courses/{courseId}/learning-paths",
                "get /api/atlas/courses/{courseId}/learning-path/me", "get /api/atlas/courses/{courseId}/learning-path/competency-instructor-graph",
                "get /api/atlas/courses/{courseId}/learning-path/average-progress", "get /api/atlas/courses/{courseId}/learning-path-health",
                "get /api/atlas/course-competencies/{competencyId}/title", "get /api/atlas/course-competencies/for-import", "get /api/atlas/courses/{courseId}/course-competencies",
                "get /api/atlas/courses/{courseId}/course-competencies/titles", "get /api/atlas/courses/{courseId}/course-competencies/{competencyId}",
                "get /api/atlas/courses/{courseId}/course-competencies/{competencyId}/student-progress",
                "put /api/atlas/courses/{courseId}/course-competencies/{competencyId}/student-progress",
                "get /api/atlas/courses/{courseId}/course-competencies/{competencyId}/course-progress", "get /api/atlas/courses/{courseId}/course-competencies/course-progress",
                "post /api/atlas/courses/{courseId}/course-competencies/import-all", "get /api/atlas/courses/{courseId}/course-competencies/relations",
                "post /api/atlas/courses/{courseId}/course-competencies/relations", "delete /api/atlas/courses/{courseId}/course-competencies/relations/{relationId}",
                "patch /api/atlas/courses/{courseId}/course-competencies/relations/{relationId}",
                "post /api/atlas/courses/{courseId}/course-competencies/generate-from-description", "get /api/atlas/exercises/{exerciseId}/contributions",
                "get /api/atlas/lecture-units/{lectureUnitId}/contributions", "get /api/atlas/courses/{courseId}/smart-quizzes/ready",
                "post /api/atlas/courses/{courseId}/smart-quizzes/start", "post /api/atlas/courses/{courseId}/smart-quizzes/sessions/{sessionId}/submit",
                "get /api/atlas/courses/{courseId}/smart-quizzes/sessions", "get /api/atlas/courses/{courseId}/smart-quizzes/sessions/{sessionId}",
                "get /api/atlas/courses/{courseId}/smart-quizzes/sessions/{sessionId}/resume", "get /api/atlas/courses/{courseId}/smart-quizzes/current",
                "get /api/atlas/learner-profile", "put /api/atlas/learner-profile", "post /api/atlas/course-learner-profiles",
                "put /api/atlas/course-learner-profiles/{courseLearnerProfileId}", "put /api/atlas/science", "get /api/atlas/science/consents",
                "get /api/atlas/science/courses/{courseId}/consent", "put /api/atlas/science/courses/{courseId}/consent", "delete /api/atlas/science/courses/{courseId}/data",
                "get /api/atlas/admin/science/courses", "put /api/atlas/admin/science/courses/{courseId}", "delete /api/atlas/admin/science/courses/{courseId}",
                "get /api/atlas/admin/science/selectable-courses", "post /api/atlas/admin/science/exports", "get /api/atlas/admin/science/export-audits",
                "post /api/atlas/admin/standardized-competencies", "put /api/atlas/admin/standardized-competencies/{competencyId}",
                "delete /api/atlas/admin/standardized-competencies/{competencyId}", "post /api/atlas/admin/standardized-competencies/knowledge-areas",
                "put /api/atlas/admin/standardized-competencies/knowledge-areas/{knowledgeAreaId}",
                "delete /api/atlas/admin/standardized-competencies/knowledge-areas/{knowledgeAreaId}", "put /api/atlas/admin/standardized-competencies/import",
                "get /api/atlas/admin/standardized-competencies/export", "get /api/atlas/orchestrator/defaults", "post /api/atlas/orchestrator/exercises/{exerciseId}/run",
                "post /api/atlas/orchestrator/lecture-units/{lectureUnitId}/run", "post /api/atlas/agent/courses/{courseId}/chat",
                "get /api/atlas/agent/courses/{courseId}/chat/history");
    }

    /**
     * The whole {@code plagiarism.web} package is scanned, without a path exclusion.
     */
    @Test
    void applicationSpecificationExposesExactlyThePlagiarismOperations() {
        assertThat(operationsWithPrefix("/api/plagiarism/")).containsExactlyInAnyOrder("put /api/plagiarism/courses/{courseId}/plagiarism-comparisons/{comparisonId}/status",
                "get /api/plagiarism/courses/{courseId}/plagiarism-comparisons/{comparisonId}/for-split-view",
                "delete /api/plagiarism/exercises/{exerciseId}/plagiarism-results/{plagiarismResultId}/plagiarism-comparisons",
                "get /api/plagiarism/exercises/{exerciseId}/potential-plagiarism-count", "get /api/plagiarism/courses/{courseId}/plagiarism-cases/for-scores",
                "get /api/plagiarism/courses/{courseId}/plagiarism-cases/for-instructor", "get /api/plagiarism/courses/{courseId}/exams/{examId}/plagiarism-cases/for-instructor",
                "get /api/plagiarism/courses/{courseId}/plagiarism-cases/{plagiarismCaseId}/for-instructor",
                "get /api/plagiarism/courses/{courseId}/exercises/{exerciseId}/plagiarism-cases-count",
                "put /api/plagiarism/courses/{courseId}/plagiarism-cases/{plagiarismCaseId}/verdict",
                "get /api/plagiarism/courses/{courseId}/exercises/{exerciseId}/plagiarism-case", "get /api/plagiarism/courses/{courseId}/plagiarism-cases",
                "get /api/plagiarism/courses/{courseId}/plagiarism-cases/{plagiarismCaseId}/for-student", "get /api/plagiarism/courses/{courseId}/posts",
                "post /api/plagiarism/courses/{courseId}/posts", "put /api/plagiarism/courses/{courseId}/posts/{postId}",
                "delete /api/plagiarism/courses/{courseId}/posts/{postId}", "post /api/plagiarism/courses/{courseId}/answer-posts",
                "put /api/plagiarism/courses/{courseId}/answer-posts/{answerPostId}", "delete /api/plagiarism/courses/{courseId}/answer-posts/{answerPostId}");
    }

    /**
     * The posts of a plagiarism case and the messages share one filter record. The posts read only the plagiarism case, which they need, and the messages ignore it.
     */
    @Test
    void onlyThePlagiarismPostsAreFilteredByPlagiarismCase() {
        assertThat(queryParameters("/api/plagiarism/courses/{courseId}/posts")).containsExactly("plagiarismCaseId required=true");
        assertThat(queryParameters("/api/communication/courses/{courseId}/messages")).contains("conversationIds required=true")
                .noneMatch(parameter -> parameter.startsWith("plagiarismCaseId"));
    }

    @Test
    void applicationSpecificationExposesExactlyTheCoveredAccountOperations() {
        assertThat(operationsWithPrefix("/api/account/")).containsExactlyInAnyOrder("put /api/account/basic-information", "get /api/account/pending-email-change",
                "delete /api/account/pending-email-change", "post /api/account/pending-email-change/resend", "put /api/account/profile-picture",
                "delete /api/account/profile-picture", "put /api/account/users/select-llm-usage", "post /api/account/change-password", "post /api/account/revoke-credentials",
                "delete /api/account/user-vcs-access-token", "get /api/account/student-git-token", "put /api/account/student-git-token", "post /api/account/tool-token",
                "get /api/account/sessions", "delete /api/account/sessions", "delete /api/account/sessions/{sessionId}", "get /api/account/agent-tokens",
                "post /api/account/agent-tokens", "delete /api/account/agent-tokens/{tokenId}", "get /api/account/agent-token-scopes", "get /api/account/passkeys/user",
                "put /api/account/passkeys/{passkeyId}", "delete /api/account/passkeys/{passkeyId}", "get /api/account/passkeys/admin",
                "put /api/account/passkeys/{passkeyId}/approval", "get /api/account/admin/users", "post /api/account/admin/users", "put /api/account/admin/users",
                "delete /api/account/admin/users", "get /api/account/admin/users/{login}", "delete /api/account/admin/users/{login}",
                "get /api/account/admin/users/{login}/course-roles", "get /api/account/admin/users/search", "post /api/account/admin/users/import",
                "get /api/account/admin/users/not-enrolled", "get /api/account/admin/users/authorities", "post /api/account/admin/users/deletion-impact",
                "patch /api/account/admin/users/{userId}/activate", "patch /api/account/admin/users/{userId}/deactivate", "put /api/account/admin/users/{userId}/sync-ldap",
                "get /api/account/organizations/courses/{courseId}", "put /api/account/users/initialize");
    }

    @Test
    void applicationSpecificationExposesExactlyTheMigratedOperationsOfCoreAndAdmin() {
        assertThat(operationsWithPrefix("/api/core/")).containsExactlyInAnyOrder("get /api/core/public/imprint", "get /api/core/public/privacy-statement",
                "get /api/core/public/usage-statistics", "post /api/core/public/authenticate", "post /api/core/public/saml2", "post /api/core/public/logout",
                "get /api/core/public/account", "post /api/core/public/account/change-language", "get /api/core/public/login-options", "post /api/core/public/register",
                "post /api/core/public/email-allowed", "post /api/core/public/activate", "post /api/core/public/account/reset-password/init",
                "post /api/core/public/account/reset-password/finish", "post /api/core/public/account/confirm-email-change", "post /api/core/data-exports",
                "get /api/core/data-exports/can-request", "get /api/core/data-exports/can-download", "get /api/core/data-exports/{dataExportId}/can-download",
                "put /api/core/data-exports/{dataExportId}/mark-as-downloaded", "get /api/core/management/statistics/data-for-content",
                "get /api/core/management/statistics/course-statistics", "get /api/core/management/statistics/exercise-statistics", "get /api/core/admin/health",
                "get /api/core/admin/error-analysis", "get /api/core/files/templates/{language}/{projectType}", "get /api/core/files/templates/{language}",
                "get /api/core/files/templates/code-of-conduct", "post /api/core/markdown-file-upload", "post /api/core/admin/markdown-file-upload",
                "post /api/core/files/courses/{courseId}/conversations/{conversationId}", "get /api/core/files/courses/{courseId}/attachment-video-units/{attachmentVideoUnitId}",
                "get /api/core/files/attachments/lectures/{lectureId}/merge-pdf", "put /api/core/files/attachments/lectures/{lectureId}/merge-pdf/completion");
        assertThat(operationsWithPrefix("/api/admin/")).containsExactlyInAnyOrder("get /api/admin/imprint-for-update", "put /api/admin/imprint",
                "get /api/admin/privacy-statement-for-update", "put /api/admin/privacy-statement");
    }

    /**
     * The whole {@code fileupload.web} package is scanned, without a path exclusion.
     */
    @Test
    void applicationSpecificationExposesExactlyTheFileUploadOperations() {
        assertThat(operationsWithPrefix("/api/fileupload/")).containsExactlyInAnyOrder("post /api/fileupload/file-upload-exercises",
                "post /api/fileupload/file-upload-exercises/import", "get /api/fileupload/file-upload-exercises", "put /api/fileupload/file-upload-exercises/{exerciseId}",
                "get /api/fileupload/courses/{courseId}/file-upload-exercises", "get /api/fileupload/file-upload-exercises/{exerciseId}",
                "get /api/fileupload/file-upload-exercises/{exerciseId}/for-exam", "delete /api/fileupload/file-upload-exercises/{exerciseId}",
                "post /api/fileupload/file-upload-exercises/{exerciseId}/export-submissions", "get /api/fileupload/file-upload-exercises/{exerciseId}/export",
                "put /api/fileupload/file-upload-exercises/{exerciseId}/re-evaluate", "post /api/fileupload/exercises/{exerciseId}/file-upload-submissions",
                "get /api/fileupload/file-upload-submissions/{submissionId}", "get /api/fileupload/exercises/{exerciseId}/file-upload-submissions",
                "get /api/fileupload/exercises/{exerciseId}/file-upload-submissions/assessed-by-me",
                "get /api/fileupload/exercises/{exerciseId}/file-upload-submission-without-assessment",
                "post /api/fileupload/exercises/{exerciseId}/file-upload-submission-without-assessment/lock", "post /api/fileupload/file-upload-submissions/{submissionId}/lock",
                "get /api/fileupload/participations/{participationId}/file-upload-editor", "get /api/fileupload/participations/{participationId}/file-upload-editor/for-staff",
                "get /api/fileupload/file-upload-submissions/{submissionId}/result", "get /api/fileupload/file-upload-submissions/{submissionId}/result/for-instructor",
                "put /api/fileupload/file-upload-submissions/{submissionId}/feedback", "put /api/fileupload/file-upload-submissions/{submissionId}/assessment-after-complaint",
                "put /api/fileupload/file-upload-submissions/{submissionId}/cancel-assessment",
                "delete /api/fileupload/participations/{participationId}/file-upload-submissions/{submissionId}/results/{resultId}");
    }

    /**
     * The whole {@code communication.web} package is scanned. The legacy alias of the one-to-one chats is excluded, and the {@code /.well-known} resources
     * for the mobile operating systems are not matched, because they are not below {@code /api}.
     */
    @Test
    void applicationSpecificationExposesExactlyTheCommunicationOperations() {
        assertThat(operationsWithPrefix("/api/communication/")).containsExactlyInAnyOrder("post /api/communication/courses/{courseId}/faqs",
                "get /api/communication/courses/{courseId}/faqs", "get /api/communication/courses/{courseId}/faqs/for-management",
                "get /api/communication/courses/{courseId}/faqs/for-import", "post /api/communication/courses/{courseId}/faqs/import",
                "get /api/communication/courses/{courseId}/faqs/{faqId}", "put /api/communication/courses/{courseId}/faqs/{faqId}",
                "delete /api/communication/courses/{courseId}/faqs/{faqId}", "get /api/communication/courses/{courseId}/faqs/{faqId}/for-management",
                "get /api/communication/courses/{courseId}/faq-state/{faqState}", "get /api/communication/courses/{courseId}/faq-categories",
                "get /api/communication/courses/{courseId}/faq-categories/for-management", "get /api/communication/courses/{courseId}/faq-categories/{faqState}",
                "get /api/communication/courses/{courseId}/channels/overview", "get /api/communication/courses/{courseId}/channels/overview/for-staff",
                "get /api/communication/courses/{courseId}/channels/overview/for-instructor", "get /api/communication/courses/{courseId}/channels/public-overview",
                "get /api/communication/courses/{courseId}/exercises/{exerciseId}/channel", "get /api/communication/courses/{courseId}/lectures/{lectureId}/channel",
                "post /api/communication/courses/{courseId}/channels", "put /api/communication/courses/{courseId}/channels/{channelId}",
                "delete /api/communication/courses/{courseId}/channels/{channelId}", "post /api/communication/courses/{courseId}/channels/{channelId}/archive",
                "post /api/communication/courses/{courseId}/channels/{channelId}/unarchive",
                "post /api/communication/courses/{courseId}/channels/{channelId}/grant-channel-moderator",
                "post /api/communication/courses/{courseId}/channels/{channelId}/revoke-channel-moderator",
                "post /api/communication/courses/{courseId}/channels/{channelId}/register", "post /api/communication/courses/{courseId}/channels/{channelId}/deregister",
                "post /api/communication/courses/{courseId}/channels/{channelId}/toggle-privacy", "post /api/communication/courses/{courseId}/channels/mark-as-read",
                "post /api/communication/courses/{courseId}/exercises/{exerciseId}/feedback-channel", "post /api/communication/courses/{courseId}/group-chats",
                "put /api/communication/courses/{courseId}/group-chats/{groupChatId}", "post /api/communication/courses/{courseId}/group-chats/{groupChatId}/register",
                "post /api/communication/courses/{courseId}/group-chats/{groupChatId}/deregister", "post /api/communication/courses/{courseId}/one-to-one-chats",
                "get /api/communication/courses/{courseId}/conversations", "post /api/communication/courses/{courseId}/conversations/{conversationId}/favorite",
                "post /api/communication/courses/{courseId}/conversations/{conversationId}/hidden",
                "post /api/communication/courses/{courseId}/conversations/{conversationId}/muted",
                "patch /api/communication/courses/{courseId}/conversations/{conversationId}/mark-as-read",
                "patch /api/communication/courses/{courseId}/conversations/{conversationId}/messages/{messageId}/mark-as-unread",
                "get /api/communication/courses/{courseId}/conversations/{conversationId}/members/search",
                "get /api/communication/courses/{courseId}/conversations/{conversationId}/members/mentions", "get /api/communication/courses/{courseId}/unread-messages",
                "get /api/communication/courses/{courseId}/code-of-conduct/agreement", "patch /api/communication/courses/{courseId}/code-of-conduct/agreement",
                "get /api/communication/courses/{courseId}/code-of-conduct/responsible-users", "put /api/communication/courses/{courseId}/enable",
                "get /api/communication/courses/{courseId}/messages", "post /api/communication/courses/{courseId}/messages",
                "put /api/communication/courses/{courseId}/messages/{messageId}", "delete /api/communication/courses/{courseId}/messages/{messageId}",
                "put /api/communication/courses/{courseId}/messages/{messageId}/display-priority", "get /api/communication/courses/{courseId}/messages-source-posts",
                "post /api/communication/courses/{courseId}/announcements", "post /api/communication/courses/{courseId}/answer-messages",
                "put /api/communication/courses/{courseId}/answer-messages/{answerMessageId}", "delete /api/communication/courses/{courseId}/answer-messages/{answerMessageId}",
                "patch /api/communication/courses/{courseId}/answer-messages/{answerMessageId}/verify", "get /api/communication/courses/{courseId}/answer-messages-source-posts",
                "post /api/communication/courses/{courseId}/postings/reactions", "delete /api/communication/courses/{courseId}/postings/reactions/{reactionId}",
                "get /api/communication/saved-posts", "post /api/communication/saved-posts/{postId}", "put /api/communication/saved-posts/{postId}",
                "delete /api/communication/saved-posts/{postId}", "get /api/communication/forwarded-messages", "post /api/communication/forwarded-messages",
                "get /api/communication/link-preview");
    }

    /**
     * Names every operation of the exercise module, so one that joins or leaves the specification by accident shows up here.
     */
    @Test
    void applicationSpecificationExposesExactlyTheExerciseOperations() {
        assertThat(operationsWithPrefix("/api/exercise/")).containsExactlyInAnyOrder("post /api/exercise/exercises/{exerciseId}/teams",
                "get /api/exercise/exercises/{exerciseId}/teams", "get /api/exercise/exercises/{exerciseId}/teams/{teamId}",
                "put /api/exercise/exercises/{exerciseId}/teams/{teamId}", "delete /api/exercise/exercises/{exerciseId}/teams/{teamId}",
                "put /api/exercise/exercises/{exerciseId}/teams/import-from-list", "put /api/exercise/exercises/{exerciseId}/teams/import-from-exercise",
                "get /api/exercise/exercises/{exerciseId}/assessment-queue-teams", "get /api/exercise/courses/{courseId}/teams/exists",
                "get /api/exercise/courses/{courseId}/exercises/{exerciseId}/team-search-users",
                "get /api/exercise/courses/{courseId}/teams/{teamShortName}/with-exercises-and-participations",
                "get /api/exercise/courses/{courseId}/teams/{teamShortName}/with-exercises-and-participations/for-staff",
                "post /api/exercise/exercises/{exerciseId}/review-threads", "get /api/exercise/exercises/{exerciseId}/review-threads",
                "put /api/exercise/exercises/{exerciseId}/review-threads/{threadId}/resolved", "post /api/exercise/exercises/{exerciseId}/review-threads/{threadId}/comments",
                "post /api/exercise/exercises/{exerciseId}/review-thread-groups", "delete /api/exercise/exercises/{exerciseId}/review-thread-groups/{groupId}",
                "put /api/exercise/exercises/{exerciseId}/review-thread-groups/{groupId}/resolved", "put /api/exercise/exercises/{exerciseId}/review-comments/{commentId}",
                "delete /api/exercise/exercises/{exerciseId}/review-comments/{commentId}",
                "put /api/exercise/exercises/{exerciseId}/review-comments/{commentId}/inline-fix/applied", "post /api/exercise/exercises/{exerciseId}/participations",
                "post /api/exercise/exercises/{exerciseId}/participations/practice",
                "put /api/exercise/exercises/{exerciseId}/participations/{participationId}/resume-programming-participation",
                "put /api/exercise/exercises/{exerciseId}/participations/{participationId}/request-feedback",
                "get /api/exercise/participations/{participationId}/with-latest-result", "get /api/exercise/participations/{participationId}",
                "get /api/exercise/participations/{participationId}/submissions", "get /api/exercise/exercises/{exerciseId}/participations/page",
                "get /api/exercise/exercises/{exerciseId}/participations/page/for-exam", "get /api/exercise/exercises/{exerciseId}/participations/names",
                "put /api/exercise/exercises/{exerciseId}/participations", "put /api/exercise/exercises/{exerciseId}/participations/update-individual-due-date",
                "delete /api/exercise/participations/{participationId}", "put /api/exercise/participations/{participationId}/cleanup-build-plan",
                "delete /api/exercise/submissions/{submissionId}", "post /api/exercise/exercises/{exerciseId}/test-run-submissions/lock",
                "get /api/exercise/exercises/{exerciseId}/submissions-with-complaints", "get /api/exercise/exercises/{exerciseId}/submissions-with-complaints/for-instructor",
                "get /api/exercise/exercises/{exerciseId}/more-feedback-requests-with-complaints", "get /api/exercise/exercises/{exerciseId}/submissions-for-import",
                "get /api/exercise/submissions/{submissionId}/versions", "post /api/exercise/courses/{courseId}/exercise-variant-groups",
                "get /api/exercise/courses/{courseId}/exercise-variant-groups", "get /api/exercise/courses/{courseId}/exercise-variant-groups/{groupId}",
                "put /api/exercise/courses/{courseId}/exercise-variant-groups/{groupId}", "delete /api/exercise/courses/{courseId}/exercise-variant-groups/{groupId}",
                "put /api/exercise/courses/{courseId}/exercises/{exerciseId}/variant-group", "get /api/exercise/courses/{courseId}/charts/exercise-scores",
                "get /api/exercise/courses/{courseId}/charts/peer-comparison", "get /api/exercise/programming-exercises/{programmingExerciseId}/consistency-check",
                "get /api/exercise/exercises/{exerciseId}/problem-statement", "post /api/exercise/exercises/{exerciseId}/problem-statement/preview",
                "post /api/exercise/problem-statement/render", "get /api/exercise/admin/exercises/upcoming", "get /api/exercise/courses/{courseId}/exercise-titles",
                "get /api/exercise/courses/{courseId}/exercise-titles/for-staff", "get /api/exercise/exercises/{exerciseId}", "get /api/exercise/exercises/{exerciseId}/for-staff",
                "get /api/exercise/exercises/{exerciseId}/for-exam-assessment", "get /api/exercise/exercises/{exerciseId}/for-exam-management",
                "get /api/exercise/exercises/{exerciseId}/example-solution", "get /api/exercise/exercises/{exerciseId}/for-assessment-dashboard",
                "get /api/exercise/exercises/{exerciseId}/title", "get /api/exercise/exercises/{exerciseId}/deletion-summary",
                "get /api/exercise/exercises/{exerciseId}/deletion-progress", "get /api/exercise/exercises/{exerciseId}/stats-for-assessment-dashboard",
                "get /api/exercise/exercises/{exerciseId}/details", "get /api/exercise/exercises/{exerciseId}/latest-due-date", "delete /api/exercise/exercises/{exerciseId}/reset",
                "put /api/exercise/exercises/{exerciseId}/toggle-second-correction", "get /api/exercise/exercises/{exerciseId}/versions",
                "get /api/exercise/exercises/{exerciseId}/versions/{versionId}");
    }

    /**
     * Without the mapping, or if a content could leave out its type, the client could not tell a user comment from a consistency issue.
     */
    @Test
    void reviewCommentContentIsToldApartByItsContentType() {
        JsonNode schemas = specification.path("components").path("schemas");
        JsonNode discriminator = schemas.path("CommentContent").path("discriminator");
        assertThat(discriminator.path("propertyName").asString()).isEqualTo("contentType");
        assertThat(discriminator.path("mapping").path("USER").asString()).endsWith("/UserCommentContent");
        assertThat(discriminator.path("mapping").path("CONSISTENCY_CHECK").asString()).endsWith("/ConsistencyIssueCommentContent");
        for (String content : List.of("UserCommentContent", "ConsistencyIssueCommentContent")) {
            assertThat(schemas.path(content).path("required").valueStream().map(JsonNode::asString)).as(content).contains("contentType");
        }
    }

    /**
     * The generic course context is reserved for the Course migration, and so is the course-management union. The contexts of the exercise group and the exam belong to
     * the exercise response, so no other record may take their names.
     */
    @Test
    void applicationSpecificationDoesNotClaimReservedSchemaNames() {
        JsonNode schemas = specification.path("components").path("schemas");
        assertThat(List.of("CourseContext", "CourseManagementExercise")).noneMatch(schemas::has);
        assertThat(schemas.path("ExerciseResponse").path("properties").path("exerciseGroup").path("$ref").asString()).endsWith("/ExerciseGroupContext");
        assertThat(schemas.path("ExerciseGroupContext").path("properties").path("exam").path("$ref").asString()).endsWith("/ExamContext");
    }

    /**
     * The search documents its parameters as {@code PageUtil} checks them: a page and a page size of at least 1 and a sorted column are required, a missing
     * sorting order means descending, a missing search term means "", and both filters default to true. A parameter listed twice fails as well.
     */
    @Test
    void fileUploadSearchDocumentsWhatTheServerAccepts() {
        List<String> parameters = new ArrayList<>();
        specification.path("paths").path(FILE_UPLOAD_SEARCH).path("get").path("parameters").forEach(parameter -> {
            JsonNode schema = resolveReference(parameter.path("schema"));
            List<String> enumValues = new ArrayList<>();
            schema.path("enum").forEach(value -> enumValues.add(value.asString()));
            parameters.add(parameter.path("name").asString() + " required=" + parameter.path("required").asBoolean(false) + " type=" + schema.path("type").asString() + " minimum="
                    + schema.path("minimum").asString("-") + " default=" + schema.path("default").asString("-") + " enum=" + enumValues);
        });
        assertThat(parameters).containsExactlyInAnyOrder("page required=true type=integer minimum=1 default=- enum=[]",
                "pageSize required=true type=integer minimum=1 default=- enum=[]", "sortedColumn required=true type=string minimum=- default=- enum=[]",
                "sortingOrder required=false type=string minimum=- default=- enum=[ASCENDING, DESCENDING]", "searchTerm required=false type=string minimum=- default=- enum=[]",
                "isCourseFilter required=false type=boolean minimum=- default=true enum=[]", "isExamFilter required=false type=boolean minimum=- default=true enum=[]");
    }

    /**
     * The server accepts a deletion with {@code 202} and runs it in the background, and refuses a second one with {@code 409} while the first runs.
     */
    @Test
    void fileUploadExerciseDeletionIsAcceptedOrConflicts() {
        List<String> statuses = new ArrayList<>();
        specification.path("paths").path(FILE_UPLOAD_EXERCISE).path("delete").path("responses").properties().forEach(response -> statuses.add(response.getKey()));
        assertThat(statuses).containsExactlyInAnyOrder("202", "409");
    }

    /**
     * The server answers {@code 200} with an empty body when no submission is eligible, see {@code @NullableSuccessBody}.
     */
    @Test
    void fileUploadSubmissionWithoutAssessmentMayHaveAnEmptyBody() {
        JsonNode branches = specification.path("paths").path(FILE_UPLOAD_SUBMISSION_WITHOUT_ASSESSMENT).path("get").path("responses").path("200").path("content")
                .path("application/json").path("schema").path("oneOf");
        List<String> descriptions = new ArrayList<>();
        branches.forEach(branch -> descriptions.add(branch.has("$ref") ? branch.path("$ref").asString() : branch.path("type").asString()));
        assertThat(descriptions).containsExactly("#/components/schemas/FileUploadSubmission", "null");
    }

    /**
     * Spring requires both parts, so the request body is required too: OpenAPI 3.1 treats a request body without {@code required: true} as optional.
     */
    @Test
    void fileUploadSubmissionIsAMultipartRequestWithASubmissionAndAFile() {
        JsonNode requestBody = specification.path("paths").path(FILE_UPLOAD_SUBMISSION_CREATION).path("post").path("requestBody");
        assertThat(requestBody.path("required").asBoolean(false)).isTrue();
        JsonNode schema = requestBody.path("content").path("multipart/form-data").path("schema");
        assertThat(schema.path("properties").path("submission").path("$ref").asString()).isEqualTo("#/components/schemas/FileUploadSubmissionInput");
        assertThat(schema.path("properties").path("file").path("format").asString()).isEqualTo("binary");
        List<String> required = new ArrayList<>();
        schema.path("required").forEach(name -> required.add(name.asString()));
        assertThat(required).containsExactlyInAnyOrder("submission", "file");
    }

    /**
     * An enum parameter refers to its shared schema, so follow the reference to read its type and values.
     */
    private static JsonNode resolveReference(JsonNode schema) {
        String reference = schema.path("$ref").asString("");
        if (reference.isEmpty()) {
            return schema;
        }
        return specification.path("components").path("schemas").path(reference.substring(reference.lastIndexOf('/') + 1));
    }

    private static List<String> queryParameters(String path) {
        List<String> parameters = new ArrayList<>();
        specification.path("paths").path(path).path("get").path("parameters").forEach(parameter -> {
            if ("query".equals(parameter.path("in").asString())) {
                parameters.add(parameter.path("name").asString() + " required=" + parameter.path("required").asBoolean(false));
            }
        });
        return parameters;
    }

    private static List<String> operationsWithPrefix(String prefix) {
        List<String> operations = new ArrayList<>();
        specification.path("paths").properties().forEach(path -> {
            if (path.getKey().startsWith(prefix)) {
                for (String method : HTTP_METHODS) {
                    if (path.getValue().has(method)) {
                        operations.add(method + " " + path.getKey());
                    }
                }
            }
        });
        return operations;
    }
}

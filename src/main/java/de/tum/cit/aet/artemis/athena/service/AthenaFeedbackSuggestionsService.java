package de.tum.cit.aet.artemis.athena.service;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.UserAiPreferenceService;
import de.tum.cit.aet.artemis.admin.domain.LLMRequest;
import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.athena.config.AthenaEnabled;
import de.tum.cit.aet.artemis.athena.dto.ExerciseBaseDTO;
import de.tum.cit.aet.artemis.athena.dto.ModelingFeedbackDTO;
import de.tum.cit.aet.artemis.athena.dto.ProgrammingFeedbackDTO;
import de.tum.cit.aet.artemis.athena.dto.ResponseMetaDTO;
import de.tum.cit.aet.artemis.athena.dto.SubmissionBaseDTO;
import de.tum.cit.aet.artemis.athena.dto.TextFeedbackDTO;
import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.api.LearnerProfileApi;
import de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearnerProfileDTO;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.domain.FeatureKind;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.NetworkingException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsageCollector;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Service for receiving feedback suggestions from the Athena service.
 * Assumes that submissions and already given feedback have already been sent to Athena or that the feedback is non-graded.
 */
@Lazy
@Service
@Conditional(AthenaEnabled.class)
public class AthenaFeedbackSuggestionsService {

    private static final Logger log = LoggerFactory.getLogger(AthenaFeedbackSuggestionsService.class);

    private static final String ATHENA_MODULE = "athena";

    private final AthenaConnector<RequestDTO, ResponseDTOText> textAthenaConnector;

    private final AthenaConnector<RequestDTO, ResponseDTOProgramming> programmingAthenaConnector;

    private final AthenaConnector<RequestDTO, ResponseDTOModeling> modelingAthenaConnector;

    private final AthenaModuleService athenaModuleService;

    private final AthenaDTOConverterService athenaDTOConverterService;

    private final LLMTokenUsageService llmTokenUsageService;

    private final UserAiPreferenceService userAiPreferenceService;

    private final ResultRepository resultRepository;

    private final Optional<LearnerProfileApi> learnerProfileApi;

    private final Optional<CourseCompetencyApi> courseCompetencyApi;

    private final CourseAthenaConfigRepository courseAthenaConfigRepository;

    private final Optional<FeatureUsageCollector> featureUsageCollector;

    @Value("${artemis.athena.allowed-feedback-requests:10}")
    private int allowedFeedbackRequests;

    /**
     * Create a new AthenaFeedbackSuggestionsService to receive feedback suggestions from the Athena service.
     *
     * @param athenaRestClient             REST client used for the communication with Athena
     * @param athenaModuleService          Athena module serviced used to determine the urls for different modules
     * @param athenaDTOConverterService    Service to convert exercises and submissions to DTOs
     * @param llmTokenUsageService         Service to store the usage of LLM tokens
     * @param learnerProfileApi            API for learner profile operations
     * @param courseCompetencyApi          API for course competency operations
     * @param courseAthenaConfigRepository repository for the course-level Athena configuration, read to resolve a
     *                                         course's feedback style defaults for non-graded text feedback
     * @param featureUsageCollector        counts feedback suggestion requests for the feature usage analysis
     */
    public AthenaFeedbackSuggestionsService(@Qualifier("athenaRestClient") RestClient athenaRestClient, AthenaModuleService athenaModuleService,
            AthenaDTOConverterService athenaDTOConverterService, LLMTokenUsageService llmTokenUsageService, ResultRepository resultRepository,
            Optional<LearnerProfileApi> learnerProfileApi, Optional<CourseCompetencyApi> courseCompetencyApi, UserAiPreferenceService userAiPreferenceService,
            CourseAthenaConfigRepository courseAthenaConfigRepository, Optional<FeatureUsageCollector> featureUsageCollector) {
        textAthenaConnector = new AthenaConnector<>(athenaRestClient, ResponseDTOText.class);
        this.userAiPreferenceService = userAiPreferenceService;
        programmingAthenaConnector = new AthenaConnector<>(athenaRestClient, ResponseDTOProgramming.class);
        modelingAthenaConnector = new AthenaConnector<>(athenaRestClient, ResponseDTOModeling.class);
        this.athenaDTOConverterService = athenaDTOConverterService;
        this.athenaModuleService = athenaModuleService;
        this.llmTokenUsageService = llmTokenUsageService;
        this.learnerProfileApi = learnerProfileApi;
        this.resultRepository = resultRepository;
        this.courseCompetencyApi = courseCompetencyApi;
        this.courseAthenaConfigRepository = courseAthenaConfigRepository;
        this.featureUsageCollector = featureUsageCollector;
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private record RequestDTO(@NonNull ExerciseBaseDTO exercise, @NonNull SubmissionBaseDTO submission, @Nullable LearnerProfileDTO learnerProfile, boolean isGraded,
            @Nullable AiSelectionDecision selection, @Nullable SubmissionBaseDTO latestSubmission, @Nullable List<CourseCompetencyDTO> competencies) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private record ResponseDTOText(List<TextFeedbackDTO> data, ResponseMetaDTO meta) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private record ResponseDTOProgramming(List<ProgrammingFeedbackDTO> data, ResponseMetaDTO meta) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private record ResponseDTOModeling(List<ModelingFeedbackDTO> data, ResponseMetaDTO meta) {
    }

    private Submission getLatestSubmission(StudentParticipation participation) {
        var latestResult = resultRepository.findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(participation.getId()).orElse(null);
        Submission latestSubmission = null;
        if (latestResult != null) {
            latestSubmission = latestResult.getSubmission();
        }
        return latestSubmission;
    }

    /**
     * Extract the learner profile from a submission if it's a student participation.
     *
     * @param submission the submission to extract the profile from
     * @param requester  the user whose profile counts for a team participation, which has no single student, or null to use none
     * @return the learner profile or null if not available
     */
    private LearnerProfile extractLearnerProfile(Submission submission, @Nullable User requester) {
        if (submission == null) {
            log.debug("Cannot extract learner profile: submission is null");
            return null;
        }

        if (!(submission.getParticipation() instanceof StudentParticipation studentParticipation)) {
            log.debug("Cannot extract learner profile: submission is not from a student participation");
            return null;
        }

        var student = studentParticipation.getStudent().orElse(requester);
        if (student == null) {
            log.debug("Cannot extract learner profile: no student found in participation");
            return null;
        }

        return learnerProfileApi.map(api -> api.getOrCreateLearnerProfile(student)).orElse(null);
    }

    /**
     * Builds the learner profile DTO sent to Athena for a submission, applying the course's feedback style defaults
     * where the student has not set a preference of their own (see {@link LearnerProfileDTO#withCourseDefaults}).
     * <p>
     * Only used for text requests: Athena's programming and modeling modules do not read the learner profile. Within
     * text, only non-graded feedback is adapted to it, so the course defaults are only looked up for such a request,
     * which saves the query for graded ones. The course defaults also apply without a profile, as when Atlas is disabled,
     * but not when reading the profile failed: the student may have a preference of their own, so neither is sent then.
     * A failure reading the course configuration is deliberately not caught and fails the request: continuing would
     * silently replace the defaults the instructor configured with neutral values.
     *
     * @param submission          the submission to extract the profile from
     * @param exercise            the exercise the submission belongs to, used to look up the course's Athena configuration
     * @param applyCourseDefaults whether the request is non-graded, so that Athena adapts it to the profile and the course
     *                                defaults apply
     * @param user                the user requesting the feedback, whose preference counts for a non-graded request of a team
     * @return the resulting DTO, or null if the submission has neither a learner profile nor course defaults that apply
     */
    private LearnerProfileDTO buildLearnerProfileDTO(Submission submission, Exercise exercise, boolean applyCourseDefaults, @Nullable User user) {
        LearnerProfile learnerProfile;
        try {
            learnerProfile = extractLearnerProfile(submission, applyCourseDefaults ? user : null);
        }
        catch (Exception e) {
            log.error("Error retrieving learner profile for a submission of exercise {}: {}", exercise.getId(), e.getMessage());
            return null;
        }
        if (!applyCourseDefaults || (learnerProfile != null && learnerProfile.hasSetupFeedbackPreferences())) {
            return LearnerProfileDTO.of(learnerProfile);
        }

        // The course is null for an exam exercise whose exam is masked out, and its id for a transient exercise/course pair
        // built in a test rather than persisted; both read the same as a course with no Athena configuration, i.e. no course default.
        var course = exercise.getCourseViaExerciseGroupOrCourseMember();
        Long courseId = course != null ? course.getId() : null;
        CourseAthenaConfigDTO courseConfig = courseId != null ? courseAthenaConfigRepository.findConfigByCourseId(courseId).orElse(null) : null;
        int defaultFeedbackDetail = courseConfig != null ? courseConfig.defaultFeedbackDetail() : 0;
        int defaultFeedbackFormality = courseConfig != null ? courseConfig.defaultFeedbackFormality() : 0;
        return learnerProfile != null ? LearnerProfileDTO.withCourseDefaults(learnerProfile, defaultFeedbackDetail, defaultFeedbackFormality)
                : LearnerProfileDTO.ofCourseDefaults(defaultFeedbackDetail, defaultFeedbackFormality);
    }

    /**
     * Extract the LLM selection of the user who triggered the Athena request, so Athena can honour Cloud AI or Local AI.
     * <p>
     * Preliminary feedback and graded requests of an assessor require an accepted selection, which is then forwarded, so
     * the decision that is checked is the one Athena receives. Graded requests without a user forward no selection, and
     * Athena falls back to Cloud AI.
     *
     * @param user     the user who triggered the feedback generation
     * @param isGraded whether the Athena request is for graded feedback
     * @return the user's LLM selection, or null for a graded request without a user
     */
    @Nullable
    private AiSelectionDecision extractSelectedLLMUsage(@Nullable User user, boolean isGraded) {
        // The id is checked as well: the decision is a row keyed on it, so an account that has not been persisted cannot have
        // one, and looking one up by a null id would fail.
        var selection = Optional.ofNullable(user).map(User::getId).map(userAiPreferenceService::findDecision).orElse(null);
        boolean requiresSelection = !isGraded || user != null;
        if (requiresSelection && (selection == null || selection == AiSelectionDecision.NO_AI)) {
            throw new BadRequestAlertException("AI feedback requires an accepted LLM selection", "submission", "llmSelectionRequired", true);
        }
        return selection;
    }

    /**
     * Calls the remote Athena service to get feedback suggestions for a given submission.
     *
     * @param exercise   the {@link TextExercise} the suggestions are fetched for
     * @param submission the {@link TextSubmission} the suggestions are fetched for
     * @param isGraded   the {@link Boolean} should Athena generate grade suggestions or not
     * @param user       the user who triggered the feedback generation
     * @return a list of feedback suggestions
     */
    public List<TextFeedbackDTO> getTextFeedbackSuggestions(TextExercise exercise, TextSubmission submission, boolean isGraded, @Nullable User user) throws NetworkingException {
        log.debug("Start Athena '{}' Feedback Suggestions Service for Exercise '{}' (#{}).", isGraded ? "Graded" : "Non Graded", exercise.getTitle(), exercise.getId());

        // Through the exercise rather than by hand off the course: those accessors guard with Hibernate.isInitialized,
        // so they answer without initialising the lazy configuration and without a query per call.
        boolean feedbackEnabled = isGraded ? exercise.areFeedbackSuggestionsEnabled() : exercise.getAllowFeedbackRequests();
        if (!feedbackEnabled) {
            log.warn("Athena {} feedback is not enabled for course of exercise '{}' (#{}). Returning empty list.", isGraded ? "grading" : "auto", exercise.getTitle(),
                    exercise.getId());
            return List.of();
        }

        if (!Objects.equals(submission.getParticipation().getExercise().getId(), exercise.getId())) {
            log.error("Exercise id {} does not match submission's exercise id {}", exercise.getId(), submission.getParticipation().getExercise().getId());
            throw new ConflictException("Exercise id " + exercise.getId() + " does not match submission's exercise id " + submission.getParticipation().getExercise().getId(),
                    "Exercise", "exerciseIdDoesNotMatch");
        }

        Submission latestSubmission = getLatestSubmission((StudentParticipation) submission.getParticipation());
        SubmissionBaseDTO latestSubmissionDTO = latestSubmission != null ? athenaDTOConverterService.ofSubmission(exercise.getId(), latestSubmission) : null;
        List<CourseCompetencyDTO> competencies = courseCompetencyApi.map(api -> api.findAllByExerciseId(exercise.getId()).stream().map(CourseCompetencyDTO::of).toList())
                .orElse(null);
        final RequestDTO request = new RequestDTO(athenaDTOConverterService.ofExercise(exercise), athenaDTOConverterService.ofSubmission(exercise.getId(), submission),
                buildLearnerProfileDTO(submission, exercise, !isGraded, user), isGraded, extractSelectedLLMUsage(user, isGraded), latestSubmissionDTO, competencies);
        final long startNanos = System.nanoTime();
        // stays true if the call to Athena throws, so a failed request is recorded as a failure rather than not at all
        boolean failed = true;
        try {
            ResponseDTOText response = textAthenaConnector.invokeWithRetry(athenaModuleService.getAthenaModuleUrl(exercise) + "/feedback_suggestions", request, 0);
            log.info("Athena responded to '{}' feedback suggestions request: {}", isGraded ? "Graded" : "Non Graded", response.data);
            storeTokenUsage(exercise, submission, response.meta, !isGraded);
            failed = false;
            return response.data.stream().toList();
        }
        finally {
            recordFeedbackSuggestionUsage(exercise, isGraded, (System.nanoTime() - startNanos) / 1_000_000, failed);
        }
    }

    /**
     * Calls the remote Athena service to get feedback suggestions for a given programming submission.
     *
     * @param exercise   the {@link ProgrammingExercise} the suggestions are fetched for
     * @param submission the {@link ProgrammingSubmission} the suggestions are fetched for
     * @param isGraded   the {@link Boolean} should Athena generate grade suggestions or not
     * @param user       the user who triggered the feedback generation
     * @return a list of feedback suggestions
     */
    public List<ProgrammingFeedbackDTO> getProgrammingFeedbackSuggestions(ProgrammingExercise exercise, ProgrammingSubmission submission, boolean isGraded, @Nullable User user)
            throws NetworkingException {
        log.debug("Start Athena '{}' Feedback Suggestions Service for Exercise '{}' (#{}).", isGraded ? "Graded" : "Non Graded", exercise.getTitle(), exercise.getId());

        if (isGraded && exercise.getAssessmentType() != AssessmentType.SEMI_AUTOMATIC) {
            // Automatically assessed programming exercises rely on unit-test feedback, not Athena grading feedback
            log.warn("Athena grading feedback is not applicable for automatically assessed exercise '{}' (#{}). Returning empty list.", exercise.getTitle(), exercise.getId());
            return List.of();
        }

        // Through the exercise rather than by hand off the course: those accessors guard with Hibernate.isInitialized,
        // so they answer without initialising the lazy configuration and without a query per call.
        boolean feedbackEnabled = isGraded ? exercise.areFeedbackSuggestionsEnabled() : exercise.getAllowFeedbackRequests();
        if (!feedbackEnabled) {
            log.warn("Athena {} feedback is not enabled for course of exercise '{}' (#{}). Returning empty list.", isGraded ? "grading" : "auto", exercise.getTitle(),
                    exercise.getId());
            return List.of();
        }

        // No learner profile: Athena's programming and modeling modules do not read it, and looking it up would query,
        // or even create, a profile for every submission, including each one processed at the due date.
        final RequestDTO request = new RequestDTO(athenaDTOConverterService.ofExercise(exercise), athenaDTOConverterService.ofSubmission(exercise.getId(), submission), null,
                isGraded, extractSelectedLLMUsage(user, isGraded), null, null);
        final long startNanos = System.nanoTime();
        // stays true if the call to Athena throws, so a failed request is recorded as a failure rather than not at all
        boolean failed = true;
        try {
            ResponseDTOProgramming response = programmingAthenaConnector.invokeWithRetry(athenaModuleService.getAthenaModuleUrl(exercise) + "/feedback_suggestions", request, 0);
            log.info("Athena responded to '{}' feedback suggestions request: {}", isGraded ? "Graded" : "Non Graded", response.data);
            storeTokenUsage(exercise, submission, response.meta, !isGraded);
            failed = false;
            return response.data.stream().toList();
        }
        finally {
            recordFeedbackSuggestionUsage(exercise, isGraded, (System.nanoTime() - startNanos) / 1_000_000, failed);
        }
    }

    /**
     * Retrieve feedback suggestions for a given modeling exercise submission from Athena
     *
     * @param exercise   the {@link ModelingExercise} the suggestions are fetched for
     * @param submission the {@link ModelingSubmission} the suggestions are fetched for
     * @param isGraded   the {@link Boolean} should Athena generate grade suggestions or not
     * @param user       the user who triggered the feedback generation
     * @return a list of feedback suggestions generated by Athena
     */
    public List<ModelingFeedbackDTO> getModelingFeedbackSuggestions(ModelingExercise exercise, ModelingSubmission submission, boolean isGraded, @Nullable User user)
            throws NetworkingException {
        log.debug("Start Athena '{}' Feedback Suggestions Service for Modeling Exercise '{}' (#{}).", isGraded ? "Graded" : "Non Graded", exercise.getTitle(), exercise.getId());

        // Through the exercise rather than by hand off the course: those accessors guard with Hibernate.isInitialized,
        // so they answer without initialising the lazy configuration and without a query per call.
        boolean feedbackEnabled = isGraded ? exercise.areFeedbackSuggestionsEnabled() : exercise.getAllowFeedbackRequests();
        if (!feedbackEnabled) {
            log.warn("Athena {} feedback is not enabled for course of exercise '{}' (#{}). Returning empty list.", isGraded ? "grading" : "auto", exercise.getTitle(),
                    exercise.getId());
            return List.of();
        }

        if (!Objects.equals(submission.getParticipation().getExercise().getId(), exercise.getId())) {
            throw new ConflictException("Exercise id " + exercise.getId() + " does not match submission's exercise id " + submission.getParticipation().getExercise().getId(),
                    "Exercise", "exerciseIdDoesNotMatch");
        }

        // No learner profile: Athena's programming and modeling modules do not read it, and looking it up would query,
        // or even create, a profile for every submission, including each one processed at the due date.
        final RequestDTO request = new RequestDTO(athenaDTOConverterService.ofExercise(exercise), athenaDTOConverterService.ofSubmission(exercise.getId(), submission), null,
                isGraded, extractSelectedLLMUsage(user, isGraded), null, null);
        final long startNanos = System.nanoTime();
        // stays true if the call to Athena throws, so a failed request is recorded as a failure rather than not at all
        boolean failed = true;
        try {
            ResponseDTOModeling response = modelingAthenaConnector.invokeWithRetry(athenaModuleService.getAthenaModuleUrl(exercise) + "/feedback_suggestions", request, 0);
            log.info("Athena responded to '{}' feedback suggestions request: {}", isGraded ? "Graded" : "Non Graded", response.data);
            storeTokenUsage(exercise, submission, response.meta, !isGraded);
            failed = false;
            return response.data;
        }
        finally {
            recordFeedbackSuggestionUsage(exercise, isGraded, (System.nanoTime() - startNanos) / 1_000_000, failed);
        }
    }

    /**
     * Counts one completed feedback suggestion request for the feature usage analysis, successful or not.
     * <p>
     * Split by exercise type and by graded, because those are different features in practice: graded suggestions support
     * a tutor assessing, non-graded ones give a student preliminary feedback, and a deployment can easily use one and not
     * the other.
     * <p>
     * Failures are counted here rather than being left to the REST endpoint that asked for the suggestions. That endpoint
     * does record its own error, but it aggregates every exercise type and both graded and non-graded into one row, so it
     * cannot say which of these features is failing. Athena being unreachable is exactly what the error rate of this
     * row exists to show, and recording only successes made it zero by construction.
     *
     * @param exercise   the exercise the suggestions were requested for
     * @param isGraded   whether grade suggestions were requested
     * @param durationMs how long the call to Athena took
     * @param failed     whether the request failed, passed from a finally block so that a request which threw is counted
     *                       as a failure rather than not counted at all
     */
    private void recordFeedbackSuggestionUsage(Exercise exercise, boolean isGraded, long durationMs, boolean failed) {
        String identifier = "feedback-suggestions/" + exercise.getExerciseType().name().toLowerCase(Locale.ROOT) + (isGraded ? "/graded" : "/non-graded");
        // Graded suggestions help a tutor assess; non-graded ones are the formative feedback a student asked for. Either way
        // this is the server calling another system on behalf of a request that was already counted as use, the tutor
        // opening the submission or the student asking for feedback, so it is a system call: counting it as use as well
        // would count every such request twice.
        UserFeature feature = isGraded ? UserFeature.ATHENA_FEEDBACK_SUGGESTIONS : UserFeature.AI_FEEDBACK_REQUEST;
        featureUsageCollector.ifPresent(
                collector -> collector.recordUsage(FeatureKind.BACKGROUND, ATHENA_MODULE, identifier, feature, FeatureInteraction.SYSTEM, Role.ANONYMOUS, failed, durationMs));
    }

    /**
     * Store the usage of LLM tokens for a given submission
     *
     * @param exercise              the exercise the submission belongs to
     * @param submission            the submission for which the tokens were used
     * @param meta                  the meta information of the response from Athena
     * @param isPreliminaryFeedback whether the feedback is preliminary or not
     */
    private void storeTokenUsage(Exercise exercise, Submission submission, ResponseMetaDTO meta, Boolean isPreliminaryFeedback) {
        if (meta == null) {
            return;
        }
        Long courseId = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId();
        Long userId;
        if (submission.getParticipation() instanceof StudentParticipation studentParticipation) {
            userId = studentParticipation.getStudent().map(User::getId).orElse(null);
        }
        else {
            userId = null;
        }
        List<LLMRequest> llmRequests = meta.llmRequests();
        if (llmRequests == null) {
            return;
        }

        llmTokenUsageService.saveLLMTokenUsage(llmRequests, LLMServiceType.ATHENA,
                (llmTokenUsageBuilder -> llmTokenUsageBuilder.withCourse(courseId).withExercise(exercise.getId()).withUser(userId)));
    }

    /**
     * Checks if the number of Athena results for the given participation exceeds
     * the allowed threshold and throws an exception if the limit is reached.
     *
     * @param participation the student participation to check
     * @throws BadRequestAlertException if the maximum number of Athena feedback requests is exceeded
     */
    public void checkRateLimitOrThrow(StudentParticipation participation) {
        List<Result> athenaResults = participation.getSubmissions().stream()
                .flatMap(submission -> submission.getResults().stream().filter(result -> result != null && result.getAssessmentType() == AssessmentType.AUTOMATIC_ATHENA)).toList();

        long countOfSuccessfulRequests = athenaResults.stream().filter(result -> result.isSuccessful() == Boolean.TRUE).count();

        if (countOfSuccessfulRequests >= this.allowedFeedbackRequests) {
            throw new BadRequestAlertException("Maximum number of AI feedback requests reached.", "participation", "maxAthenaResultsReached", true);
        }
    }

    /**
     * Returns whether the submission has a successful or still-pending Athena-generated result. Scans every result on the submission, not just
     * the latest, to also catch the case where a later non-Athena result was added on top of an existing Athena result.
     *
     * @param submission the student's submission to inspect
     * @return {@code true} if any Athena result is present for the submission
     */
    public boolean submissionHasAthenaResult(Submission submission) {
        var now = ZonedDateTime.now();
        return submission.getResults().stream().filter(Objects::nonNull).filter(Result::isAthenaBased).anyMatch(result -> Boolean.TRUE.equals(result.isSuccessful())
                || (result.isSuccessful() == null && result.getCompletionDate() != null && result.getCompletionDate().isAfter(now)));
    }

    /**
     * Ensures that the submission does not have a successful or still-pending Athena-generated result. Scans every result on the submission,
     * not just the latest, to also catch the case where a later non-Athena result was added on top of an existing
     * Athena result.
     *
     * @param submission the student's submission to validate
     * @throws BadRequestAlertException if any Athena result is present for the submission
     */
    public void checkSubmissionHasNoAthenaResultOrThrow(Submission submission) {
        if (submissionHasAthenaResult(submission)) {
            log.debug("Submission ID: {} already has an Athena result. Skipping feedback generation.", submission.getId());
            throw new BadRequestAlertException("Submission already has an Athena result", "submission", "submissionAlreadyHasAthenaResult", true);
        }
    }
}

package de.tum.cit.aet.artemis.deimos.service;

import static de.tum.cit.aet.artemis.deimos.config.DeimosLimits.DEFAULT_MAX_PARTICIPATIONS_PER_RUN;
import static de.tum.cit.aet.artemis.deimos.config.DeimosLimits.DEFAULT_MAX_WINDOW_DAYS;
import static de.tum.cit.aet.artemis.deimos.config.DeimosLimits.DEFAULT_PAGE_SIZE;
import static de.tum.cit.aet.artemis.deimos.config.DeimosLimits.MAX_PARTICIPATIONS_PER_RUN_PROPERTY;
import static de.tum.cit.aet.artemis.deimos.config.DeimosLimits.MAX_WINDOW_DAYS_PROPERTY;
import static de.tum.cit.aet.artemis.deimos.config.DeimosLimits.PAGE_SIZE_PROPERTY;

import java.net.URL;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.deimos.config.DeimosEnabled;
import de.tum.cit.aet.artemis.deimos.dto.DeimosAnalysisCompleteEmailDTO;
import de.tum.cit.aet.artemis.deimos.dto.DeimosBatchRequestDTO;
import de.tum.cit.aet.artemis.deimos.dto.DeimosBatchScope;
import de.tum.cit.aet.artemis.deimos.dto.DeimosBatchSummaryDTO;
import de.tum.cit.aet.artemis.deimos.dto.DeimosBatchTriggerResponseDTO;
import de.tum.cit.aet.artemis.deimos.dto.DeimosExerciseRouteDTO;
import de.tum.cit.aet.artemis.deimos.dto.DeimosFailedAnalysisDetail;
import de.tum.cit.aet.artemis.deimos.dto.DeimosFailureBreakdownEntry;
import de.tum.cit.aet.artemis.deimos.dto.DeimosFailureType;
import de.tum.cit.aet.artemis.deimos.dto.DeimosIncompletelyCheckedLink;
import de.tum.cit.aet.artemis.deimos.dto.DeimosMaliciousParticipationLink;
import de.tum.cit.aet.artemis.deimos.dto.DeimosManipulationAttemptLink;
import de.tum.cit.aet.artemis.deimos.dto.DeimosTriggerType;
import de.tum.cit.aet.artemis.deimos.dto.DeimosVerdict;
import de.tum.cit.aet.artemis.deimos.repository.DeimosBatchParticipationRepository;
import de.tum.cit.aet.artemis.notification.dto.MailRecipientDTO;
import de.tum.cit.aet.artemis.notification.service.notifications.MailSendingService;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;

@Conditional(DeimosEnabled.class)
@Lazy
@Service
public class DeimosBatchService {

    private static final String DEIMOS_ENTITY_NAME = "deimos";

    private static final String DEIMOS_ANALYSIS_COMPLETE_EMAIL_SUBJECT = "email.deimos.analysisComplete.title";

    private static final String DEIMOS_ANALYSIS_COMPLETE_EMAIL_TEMPLATE = "mail/deimos/deimosAnalysisCompleteEmail";

    private static final Logger log = LoggerFactory.getLogger(DeimosBatchService.class);

    private final DeimosBatchParticipationRepository deimosBatchParticipationRepository;

    private final DeimosAnalysisService deimosAnalysisService;

    private final MailSendingService mailSendingService;

    private final CourseRepository courseRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final Executor deimosTaskExecutor;

    private final URL artemisServerUrl;

    /**
     * Number of candidate participation ids fetched per query while collecting a run. Only bounds the size of a single
     * result page; how many participations a run may contain is {@link #maxParticipationsPerRun}.
     */
    private final int pageSize;

    private final long maxParticipationsPerRun;

    private final long maxManualWindowDays;

    public DeimosBatchService(DeimosBatchParticipationRepository deimosBatchParticipationRepository, DeimosAnalysisService deimosAnalysisService,
            MailSendingService mailSendingService, CourseRepository courseRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            @Value("${server.url}") URL artemisServerUrl, @Qualifier("deimosTaskExecutor") Executor deimosTaskExecutor,
            @Value("${" + MAX_PARTICIPATIONS_PER_RUN_PROPERTY + ":" + DEFAULT_MAX_PARTICIPATIONS_PER_RUN + "}") long maxParticipationsPerRun,
            @Value("${" + MAX_WINDOW_DAYS_PROPERTY + ":" + DEFAULT_MAX_WINDOW_DAYS + "}") long maxManualWindowDays,
            @Value("${" + PAGE_SIZE_PROPERTY + ":" + DEFAULT_PAGE_SIZE + "}") int pageSize) {
        this.deimosBatchParticipationRepository = deimosBatchParticipationRepository;
        this.deimosAnalysisService = deimosAnalysisService;
        this.mailSendingService = mailSendingService;
        this.courseRepository = courseRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.artemisServerUrl = artemisServerUrl;
        this.deimosTaskExecutor = deimosTaskExecutor;
        this.maxParticipationsPerRun = maxParticipationsPerRun;
        this.maxManualWindowDays = maxManualWindowDays;
        this.pageSize = pageSize;
    }

    /**
     * Validates and enqueues a manual Deimos batch run for a whole course.
     *
     * @param courseId    the course id that defines the analysis scope
     * @param request     the requested analysis time window
     * @param triggerUser the instructor who triggered the batch run
     * @return accepted response containing the generated run id
     */
    public DeimosBatchTriggerResponseDTO triggerCourseBatch(long courseId, DeimosBatchRequestDTO request, User triggerUser) {
        validateManualRequest(DeimosBatchScope.COURSE, courseId, request);
        String runId = UUID.randomUUID().toString();
        try {
            deimosTaskExecutor.execute(() -> runManualBatch(runId, DeimosBatchScope.COURSE, courseId, request.from(), request.to(), triggerUser));
        }
        catch (RejectedExecutionException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The Deimos queue is currently full. Please try again shortly.", ex);
        }
        return new DeimosBatchTriggerResponseDTO(runId, "ACCEPTED");
    }

    /**
     * Validates and enqueues a manual Deimos batch run for one programming exercise.
     *
     * @param exerciseId  the exercise id that defines the analysis scope
     * @param request     the requested analysis time window
     * @param triggerUser the instructor who triggered the batch run
     * @return accepted response containing the generated run id
     */
    public DeimosBatchTriggerResponseDTO triggerExerciseBatch(long exerciseId, DeimosBatchRequestDTO request, User triggerUser) {
        validateManualRequest(DeimosBatchScope.EXERCISE, exerciseId, request);
        String runId = UUID.randomUUID().toString();
        try {
            deimosTaskExecutor.execute(() -> runManualBatch(runId, DeimosBatchScope.EXERCISE, exerciseId, request.from(), request.to(), triggerUser));
        }
        catch (RejectedExecutionException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The Deimos queue is currently full. Please try again shortly.", ex);
        }
        return new DeimosBatchTriggerResponseDTO(runId, "ACCEPTED");
    }

    private void runManualBatch(String runId, DeimosBatchScope scope, long scopeId, ZonedDateTime from, ZonedDateTime to, User triggerUser) {
        List<Long> participationIds = List.of();
        DeimosBatchSummaryDTO summary;
        try {
            participationIds = switch (scope) {
                case COURSE -> collectParticipationIds(pageable -> deimosBatchParticipationRepository.findParticipationIdsForCourseInRange(scopeId, from, to, pageable));
                case EXERCISE -> collectParticipationIds(pageable -> deimosBatchParticipationRepository.findParticipationIdsForExerciseInRange(scopeId, from, to, pageable));
            };

            summary = deimosAnalysisService.analyze(runId, DeimosTriggerType.MANUAL, scope, from, to, triggerUser.getLangKey(), participationIds);
            log.info("Deimos manual batch {} finished with {} analyzed participations", runId, summary.analyzed());
        }
        catch (Exception ex) {
            // The collection aborts inside the assignment above, so participationIds is still empty when the candidate
            // set turns out to be too large. Reporting its size would mail the instructor a run over zero candidates,
            // which reads as "nothing to analyse" rather than "too much to analyse".
            long totalCandidates = ex instanceof ParticipationLimitExceededException limitExceeded ? limitExceeded.getObservedCandidates() : participationIds.size();
            long failed = totalCandidates > 0 ? totalCandidates : 1;
            String failureReason = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            List<DeimosBatchSummaryDTO.FailedAnalysis> failedAnalyses = List
                    .of(new DeimosBatchSummaryDTO.FailedAnalysis(DeimosBatchSummaryDTO.BATCH_LEVEL_FAILURE_PARTICIPATION_ID, DeimosFailureType.OTHER, failureReason));
            summary = new DeimosBatchSummaryDTO(runId, DeimosTriggerType.MANUAL.name(), scope.name(), from, to, totalCandidates, 0, 0, 0, 0, 0, failed, List.of(), failedAnalyses);
            log.error("Deimos manual batch {} failed for scope {} with id {}", runId, scope, scopeId, ex);
        }
        // A mail failure must not turn a completed analysis into a failed run and a second send attempt.
        sendManualRunFinishedNotification(scope, scopeId, summary, triggerUser);
    }

    private record EmailScope(long courseId, String courseTitle, String scopeTitle) {
    }

    private Optional<EmailScope> resolveEmailScope(DeimosBatchScope scope, long scopeId) {
        return switch (scope) {
            case COURSE -> {
                String courseTitle = courseRepository.getCourseTitle(scopeId);
                if (courseTitle == null) {
                    log.warn("Sending a summary without links: could not resolve course title for course {}", scopeId);
                    yield Optional.empty();
                }
                yield Optional.of(new EmailScope(scopeId, courseTitle, courseTitle));
            }
            case EXERCISE -> {
                var exerciseScopeInfo = programmingExerciseRepository.findDeimosExerciseScopeInfoById(scopeId).orElse(null);
                if (exerciseScopeInfo == null) {
                    log.warn("Sending a summary without links: could not resolve exercise {}", scopeId);
                    yield Optional.empty();
                }
                if (exerciseScopeInfo.courseId() == null || exerciseScopeInfo.courseTitle() == null || exerciseScopeInfo.exerciseTitle() == null) {
                    log.warn("Sending a summary without links: could not resolve owning course for exercise {}", scopeId);
                    yield Optional.empty();
                }
                yield Optional.of(new EmailScope(exerciseScopeInfo.courseId(), exerciseScopeInfo.courseTitle(), exerciseScopeInfo.exerciseTitle()));
            }
        };
    }

    private static DeimosManipulationAttemptLink manipulationAttemptLink(String participationUrl, String scoresUrl,
            DeimosBatchSummaryDTO.ParticipationAnalysis participationAnalysis, String rationale) {
        String failureTranslationKey = participationAnalysis.failureType() != null ? DeimosFailureBreakdownEntry.translationKey(participationAnalysis.failureType()) : null;
        String llmRationale = participationAnalysis.rationale() != null ? rationale : null;
        return new DeimosManipulationAttemptLink(participationUrl, scoresUrl, participationAnalysis.participationId(), participationAnalysis.findings(),
                participationAnalysis.findingCount(), participationAnalysis.findingCountCapped(), participationAnalysis.llmMalicious(), llmRationale, failureTranslationKey);
    }

    private void sendManualRunFinishedNotification(DeimosBatchScope scope, long scopeId, DeimosBatchSummaryDTO summary, User triggerUser) {
        Optional<DeimosAnalysisCompleteEmailDTO> email;
        try {
            email = resolveEmailScope(scope, scopeId).map(emailScope -> buildCompletionEmail(emailScope, summary));
        }
        catch (RuntimeException ex) {
            log.warn("Could not prepare report links for Deimos run {}. Sending only the analysis and failure counts.", summary.runId(), ex);
            email = Optional.empty();
        }

        if (email.isEmpty()) {
            // Omit student details and links when we cannot verify the course and exercise information.
            mailSendingService.buildAndSendAsync(MailRecipientDTO.from(triggerUser), DEIMOS_ANALYSIS_COMPLETE_EMAIL_SUBJECT, "mail/deimos/deimosAnalysisSummaryEmail",
                    Map.of("runId", summary.runId(), "analyzed", summary.analyzed(), "failed", summary.failed()));
            return;
        }
        var emailData = email.get();
        mailSendingService.buildAndSendAsync(MailRecipientDTO.from(triggerUser), DEIMOS_ANALYSIS_COMPLETE_EMAIL_SUBJECT, DEIMOS_ANALYSIS_COMPLETE_EMAIL_TEMPLATE,
                Map.of("analysis", emailData, "notificationUrl", emailData.notificationUrl()));
    }

    private DeimosAnalysisCompleteEmailDTO buildCompletionEmail(EmailScope scope, DeimosBatchSummaryDTO summary) {
        long courseId = scope.courseId();

        String base = artemisServerUrl.toString();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String notificationUrl = base + "/courses/" + courseId;

        var routes = findExerciseRoutes(courseId, summary);
        int omittedFindings = 0;
        List<DeimosManipulationAttemptLink> manipulationAttemptLinks = new ArrayList<>();
        List<DeimosMaliciousParticipationLink> maliciousParticipationLinks = new ArrayList<>();
        List<DeimosIncompletelyCheckedLink> incompletelyCheckedLinks = new ArrayList<>();
        for (DeimosBatchSummaryDTO.ParticipationAnalysis participationAnalysis : summary.analyzedParticipations()) {
            var route = routes.get(participationAnalysis.exerciseId());
            if (route == null) {
                if (participationAnalysis.verdict() != DeimosVerdict.BENIGN) {
                    omittedFindings++;
                    log.warn("Omitting deep link in Deimos completion email: cannot resolve the exercise of participation {}", participationAnalysis.participationId());
                }
                continue;
            }
            String examPath = route.examId() == null ? "" : "/exams/" + route.examId() + "/exercise-groups/" + route.exerciseGroupId();
            String scoresUrl = base + "/course-management/" + courseId + examPath + "/programming-exercises/" + route.exerciseId() + "/participations";
            String participationUrl = scoresUrl + "/" + participationAnalysis.participationId() + (route.examId() == null ? "/submissions" : "");
            String rationale = participationAnalysis.rationale() != null ? participationAnalysis.rationale().strip() : "";
            switch (participationAnalysis.verdict()) {
                case BENIGN -> {
                    // Another participation in this exercise needed a link. Benign results only contribute to the totals.
                }
                case MANIPULATION_ATTEMPT -> manipulationAttemptLinks.add(manipulationAttemptLink(participationUrl, scoresUrl, participationAnalysis, rationale));
                case MALICIOUS ->
                    maliciousParticipationLinks.add(new DeimosMaliciousParticipationLink(participationUrl, scoresUrl, participationAnalysis.participationId(), rationale));
                case INCOMPLETELY_CHECKED -> incompletelyCheckedLinks.add(new DeimosIncompletelyCheckedLink(participationUrl, scoresUrl, participationAnalysis.participationId(),
                        participationAnalysis.omissions(), participationAnalysis.omissionCount(), rationale));
            }
        }

        List<DeimosFailedAnalysisDetail> failedAnalysisDetails = summary.failedAnalyses().stream()
                .map(fa -> DeimosFailedAnalysisDetail.of(fa.participationId(), fa.failureType(), fa.reason())).toList();

        List<DeimosFailureBreakdownEntry> failureBreakdown = summary.failureCountsByType().entrySet().stream()
                .map(entry -> DeimosFailureBreakdownEntry.of(entry.getKey(), entry.getValue())).toList();

        return new DeimosAnalysisCompleteEmailDTO(courseId, scope.courseTitle(), scope.scopeTitle(), summary.analyzed(), summary.manipulationAttemptCount(),
                summary.maliciousCount(), summary.incompletelyCheckedCount(), summary.benignCount(), summary.failed(), omittedFindings, notificationUrl, manipulationAttemptLinks,
                maliciousParticipationLinks, incompletelyCheckedLinks, failedAnalysisDetails, failureBreakdown);
    }

    private Map<Long, DeimosExerciseRouteDTO> findExerciseRoutes(long courseId, DeimosBatchSummaryDTO summary) {
        Set<Long> exerciseIds = summary.analyzedParticipations().stream().filter(analysis -> analysis.verdict() != DeimosVerdict.BENIGN && analysis.exerciseId() > 0)
                .map(DeimosBatchSummaryDTO.ParticipationAnalysis::exerciseId).collect(Collectors.toSet());
        return exerciseIds.isEmpty() ? Map.of()
                : programmingExerciseRepository.findDeimosExerciseRoutes(courseId, exerciseIds).stream()
                        .collect(Collectors.toMap(DeimosExerciseRouteDTO::exerciseId, Function.identity()));
    }

    private List<Long> collectParticipationIds(Function<Pageable, Slice<Long>> sliceProvider) {
        List<Long> ids = new ArrayList<>();
        Pageable pageable = Pageable.ofSize(pageSize);
        long maxPages = Math.ceilDiv(maxParticipationsPerRun, pageSize);
        for (long page = 0; page < maxPages; page++) {
            Slice<Long> slice = sliceProvider.apply(pageable);
            ids.addAll(slice.getContent());
            if (ids.size() > maxParticipationsPerRun) {
                throw new ParticipationLimitExceededException(ids.size(), maxParticipationsPerRun);
            }
            if (!slice.hasNext()) {
                return ids;
            }
            if (!slice.hasContent()) {
                throw new IllegalStateException("Empty participation page with a successor");
            }
            pageable = pageable.next();
        }
        // hasNext means at least one more candidate. Never report a partial collection as a complete run.
        throw new ParticipationLimitExceededException(ids.size() + 1L, maxParticipationsPerRun);
    }

    /**
     * Signals that the candidate set grew past the configured participation limit while it was being collected.
     * <p>
     * The count observed at that point is carried along, because the caller's list is still empty when this is thrown
     * and the completion email would otherwise report the run as having had no candidates at all.
     */
    private static final class ParticipationLimitExceededException extends RuntimeException {

        private final long observedCandidates;

        ParticipationLimitExceededException(long observedCandidates, long participationLimit) {
            super("Participation count exceeded " + participationLimit + " during collection, observed at least " + observedCandidates);
            this.observedCandidates = observedCandidates;
        }

        long getObservedCandidates() {
            return observedCandidates;
        }
    }

    private void validateManualRequest(DeimosBatchScope scope, long scopeId, DeimosBatchRequestDTO request) {
        if (request.from().isAfter(request.to())) {
            throw new BadRequestAlertException("The start date must be before or equal to the end date", DEIMOS_ENTITY_NAME, "invalidRange");
        }
        if (request.to().isAfter(ZonedDateTime.now(ZoneOffset.UTC))) {
            throw new BadRequestAlertException("The selected window cannot extend into the future", DEIMOS_ENTITY_NAME, "futureRange");
        }
        Duration selectedWindow = Duration.between(request.from(), request.to());
        if (selectedWindow.compareTo(Duration.ofDays(maxManualWindowDays)) > 0) {
            throw new BadRequestAlertException("The selected window exceeds the configured maximum", DEIMOS_ENTITY_NAME, "windowTooLarge");
        }
        long participationCount = switch (scope) {
            case COURSE -> deimosBatchParticipationRepository.countDistinctParticipationIdsForCourseInRange(scopeId, request.from(), request.to());
            case EXERCISE -> deimosBatchParticipationRepository.countDistinctParticipationIdsForExerciseInRange(scopeId, request.from(), request.to());
        };
        if (participationCount > maxParticipationsPerRun) {
            throw new BadRequestAlertException("The selected window exceeds the configured participation limit", DEIMOS_ENTITY_NAME, "participationLimitExceeded");
        }
    }
}

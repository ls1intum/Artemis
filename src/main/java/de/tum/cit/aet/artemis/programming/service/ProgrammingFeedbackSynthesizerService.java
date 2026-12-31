package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.ScaFeedback;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.StoredFeedbackDTO;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.ScaFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisIssue;

/**
 * Loads the feedback of results as {@link FeedbackItemDTO} values. Besides the rows of the feedback table, these contain the automatic feedback of programming results, which
 * is stored in the compact tables of {@link TestCaseFeedback} and {@link ScaFeedback}: the points follow from the settings of the test cases, the visibility from the test
 * case, and a code issue is encoded as text and JSON in the form that the clients read.
 * <p>
 * <b>Synthetic ids:</b> the items of the typed rows carry a NEGATIVE id that encodes the row, see {@link #syntheticTestCaseId(long)}. The client uses feedback ids only as list
 * keys and to fetch long feedback; that endpoint decodes negative ids back to the typed row. The assessment editor sends these items back when it saves; the request records
 * drop them.
 * <p>
 * The results are never changed, except by {@link #hydrateTypedFeedback(Collection)}, which loads the typed rows into the result for the calculation of its score.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ProgrammingFeedbackSynthesizerService {

    private static final Logger log = LoggerFactory.getLogger(ProgrammingFeedbackSynthesizerService.class);

    /**
     * Stride separating the two typed feedback tables inside one synthetic id space, see
     * {@link Constants#SYNTHETIC_FEEDBACK_ID_STRIDE}.
     */
    public static final long SYNTHETIC_ID_STRIDE = Constants.SYNTHETIC_FEEDBACK_ID_STRIDE;

    private static final JsonMapper objectMapper = JsonObjectMapper.get();

    private final TestCaseFeedbackRepository testCaseFeedbackRepository;

    private final ScaFeedbackRepository scaFeedbackRepository;

    private final TestCasePointsService testCasePointsService;

    private final FeedbackRepository feedbackRepository;

    public ProgrammingFeedbackSynthesizerService(TestCaseFeedbackRepository testCaseFeedbackRepository, ScaFeedbackRepository scaFeedbackRepository,
            TestCasePointsService testCasePointsService, FeedbackRepository feedbackRepository) {
        this.testCaseFeedbackRepository = testCaseFeedbackRepository;
        this.scaFeedbackRepository = scaFeedbackRepository;
        this.testCasePointsService = testCasePointsService;
        this.feedbackRepository = feedbackRepository;
    }

    /**
     * Synthetic id of the item of a test-case feedback row: the row id, negated so that it cannot be taken for the id
     * of a stored {@code feedback} row, and multiplied by {@link Constants#SYNTHETIC_FEEDBACK_ID_STRIDE} so it cannot
     * collide with an SCA item (the two tables have independent id sequences).
     *
     * @param rowId the id of the {@code test_case_feedback} row
     * @return the synthetic (negative, even) id of the item
     */
    public static long syntheticTestCaseId(long rowId) {
        return -(rowId * SYNTHETIC_ID_STRIDE);
    }

    /**
     * Synthetic id of the item of an SCA feedback row, see {@link #syntheticTestCaseId(long)}.
     *
     * @param rowId the id of the {@code sca_feedback} row
     * @return the synthetic (negative, odd) id of the item
     */
    public static long syntheticScaId(long rowId) {
        return -(rowId * SYNTHETIC_ID_STRIDE + 1);
    }

    public static boolean isSyntheticId(long feedbackId) {
        return feedbackId < 0;
    }

    /**
     * Whether the given feedback id addresses an SCA row rather than a test-case row. Stored (positive) ids belong to neither, so they are reported as not-SCA — callers that
     * distinguish the two typed tables have to establish {@link #isSyntheticId(long)} first.
     *
     * @param feedbackId the feedback id
     * @return true if the id was produced by {@link #syntheticScaId(long)}
     */
    public static boolean isSyntheticScaId(long feedbackId) {
        return isSyntheticId(feedbackId) && (-feedbackId) % SYNTHETIC_ID_STRIDE != 0;
    }

    /**
     * Decodes the row id a synthetic id addresses. Use {@link #isSyntheticScaId(long)} to learn which of the
     * two tables the id belongs to.
     *
     * @param syntheticId the synthetic (negative) feedback id
     * @return the id of the addressed {@code test_case_feedback} respectively {@code sca_feedback} row
     */
    public static long rowIdFromSyntheticId(long syntheticId) {
        return (-syntheticId) / SYNTHETIC_ID_STRIDE;
    }

    /**
     * Loads all feedback items of the given result: its stored feedback and, for a programming result, its automatic feedback. Uses the typed collections of the result when
     * they are already filled, otherwise loads the rows with their test case and message.
     *
     * @param result the result, with its feedback loaded
     * @return the stored items followed by the automatic ones; empty if the feedback of the result was not loaded
     */
    public List<FeedbackItemDTO> loadFeedbackItems(Result result) {
        ProgrammingExercise programmingExercise = exerciseOf(result);
        if (programmingExercise == null) {
            return FeedbackItemDTO.ofStored(result);
        }
        return loadFeedbackItems(result, programmingExercise, TestCasePointsService.isForSolutionParticipation(result));
    }

    /**
     * Variant of {@link #loadFeedbackItems(Result)} for callers whose result graph is detached or partial (the submission → participation → exercise chain would trigger lazy
     * loading), providing the context explicitly instead.
     *
     * @param result                  the result, with its feedback loaded
     * @param exercise                the programming exercise the result belongs to
     * @param isSolutionParticipation true if the result belongs to the solution participation
     * @return the stored items followed by the automatic ones; empty if the feedback of the result was not loaded
     */
    public List<FeedbackItemDTO> loadFeedbackItems(Result result, ProgrammingExercise exercise, boolean isSolutionParticipation) {
        return loadFeedbackItems(result, exercise.getId(), exercise.getMaxPoints(), isSolutionParticipation);
    }

    /**
     * Variant of {@link #loadFeedbackItems(Result, ProgrammingExercise, boolean)} for callers that do not hold the exercise.
     *
     * @param result                  the result, with its feedback loaded
     * @param exerciseId              the id of the programming exercise the result belongs to
     * @param exerciseMaxPoints       the points of the exercise
     * @param isSolutionParticipation true if the result belongs to the solution participation
     * @return the stored items followed by the automatic ones; empty if the feedback of the result was not loaded
     */
    public List<FeedbackItemDTO> loadFeedbackItems(Result result, Long exerciseId, Double exerciseMaxPoints, boolean isSolutionParticipation) {
        if (!Hibernate.isInitialized(result.getFeedbacks())) {
            // A caller that did not ask for the feedback does not send it either, e.g. the non-locking variant of the submission-without-assessment endpoint, which only needs
            // the id of the submission.
            return List.of();
        }
        if (result.getId() == null) {
            return FeedbackItemDTO.ofStored(result);
        }
        List<TestCaseFeedback> testCaseFeedbacks = hasAuthoritativeTestCaseFeedback(result) ? List.copyOf(result.getTestCaseFeedbacks())
                : testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(result.getId());
        List<ScaFeedback> scaFeedbacks = hasAuthoritativeScaFeedback(result) ? List.copyOf(result.getScaFeedbacks())
                : scaFeedbackRepository.findWithMessageByResultId(result.getId());

        Map<Long, Double> pointsByTestCaseId = testCaseFeedbacks.isEmpty() ? Map.of()
                : testCasePointsService.calculateTestCasePoints(exerciseId, exerciseMaxPoints, isSolutionParticipation);
        return allItems(result.getId(), FeedbackItemDTO.ofStored(result), testCaseFeedbacks, scaFeedbacks, pointsByTestCaseId);
    }

    /**
     * Bulk variant of {@link #loadFeedbackItems(Result)}: loads the typed feedback of all given results with two grouped queries and derives the points per test case once per
     * (exercise, participation-type) pair, instead of up to three queries per result.
     *
     * @param results the results, with their feedback loaded
     * @return the items by result id; a result whose feedback was not loaded has no entry
     */
    public Map<Long, List<FeedbackItemDTO>> loadFeedbackItems(Collection<Result> results) {
        List<Result> resultsWithFeedback = results.stream().filter(result -> result != null && result.getId() != null && Hibernate.isInitialized(result.getFeedbacks())).toList();

        List<Long> idsToLoad = resultsWithFeedback.stream().filter(result -> exerciseOf(result) != null)
                .filter(result -> !hasAuthoritativeTestCaseFeedback(result) || !hasAuthoritativeScaFeedback(result)).map(Result::getId).distinct().toList();
        Map<Long, List<TestCaseFeedback>> loadedTestCaseFeedback = loadByResultIdsInChunks(idsToLoad, testCaseFeedbackRepository::findWithTestCaseAndMessageByResultIds,
                feedback -> feedback.getResult().getId());
        Map<Long, List<ScaFeedback>> loadedScaFeedback = loadByResultIdsInChunks(idsToLoad, scaFeedbackRepository::findWithMessageByResultIds,
                feedback -> feedback.getResult().getId());

        Map<Long, List<FeedbackItemDTO>> itemsByResultId = new HashMap<>();
        Map<String, Map<Long, Double>> pointsCache = new HashMap<>();
        for (Result result : resultsWithFeedback) {
            ProgrammingExercise programmingExercise = exerciseOf(result);
            if (programmingExercise == null) {
                itemsByResultId.put(result.getId(), FeedbackItemDTO.ofStored(result));
                continue;
            }
            List<TestCaseFeedback> testCaseFeedbacks = hasAuthoritativeTestCaseFeedback(result) ? List.copyOf(result.getTestCaseFeedbacks())
                    : loadedTestCaseFeedback.getOrDefault(result.getId(), List.of());
            List<ScaFeedback> scaFeedbacks = hasAuthoritativeScaFeedback(result) ? List.copyOf(result.getScaFeedbacks())
                    : loadedScaFeedback.getOrDefault(result.getId(), List.of());

            Map<Long, Double> pointsByTestCaseId = Map.of();
            if (!testCaseFeedbacks.isEmpty()) {
                boolean isSolutionParticipation = TestCasePointsService.isForSolutionParticipation(result);
                pointsByTestCaseId = pointsCache.computeIfAbsent(programmingExercise.getId() + "|" + isSolutionParticipation,
                        key -> testCasePointsService.calculateTestCasePoints(programmingExercise, isSolutionParticipation));
            }
            itemsByResultId.put(result.getId(), allItems(result.getId(), FeedbackItemDTO.ofStored(result), testCaseFeedbacks, scaFeedbacks, pointsByTestCaseId));
        }
        return itemsByResultId;
    }

    /**
     * Loads all feedback items of the results of student participations for a caller that holds neither the results nor the exercise. The items do not contain long texts.
     *
     * @param resultIds         the ids of the results
     * @param exerciseId        the id of the programming exercise they belong to
     * @param exerciseMaxPoints the points of the exercise
     * @return the stored items followed by the automatic ones, for every result
     */
    public Map<Long, List<FeedbackItemDTO>> loadFeedbackItemsOfStudents(List<Long> resultIds, long exerciseId, Double exerciseMaxPoints) {
        if (resultIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<FeedbackItemDTO>> storedItems = StoredFeedbackDTO
                .itemsByResultId(loadByResultIdsInChunks(resultIds, feedbackRepository::findStoredByResultIds, StoredFeedbackDTO::resultId));
        return addAutomaticFeedback(resultIds, storedItems, exerciseId, exerciseMaxPoints, false);
    }

    /**
     * Loads the automatic feedback of programming results for a caller that already selected their stored feedback.
     *
     * @param resultIds             the ids of the results, which all belong to the same exercise
     * @param storedItems           the stored items by the id of the result, without an entry for a result that has none
     * @param exerciseId            the id of the programming exercise
     * @param exerciseMaxPoints     the points of the exercise
     * @param solutionParticipation whether the results belong to the solution participation
     * @return the stored items followed by the automatic ones, for every result
     */
    public Map<Long, List<FeedbackItemDTO>> addAutomaticFeedback(List<Long> resultIds, Map<Long, List<FeedbackItemDTO>> storedItems, long exerciseId, Double exerciseMaxPoints,
            boolean solutionParticipation) {
        Map<Long, List<TestCaseFeedback>> testCaseFeedback = loadByResultIdsInChunks(resultIds, testCaseFeedbackRepository::findWithTestCaseAndMessageByResultIds,
                feedback -> feedback.getResult().getId());
        Map<Long, List<ScaFeedback>> scaFeedback = loadByResultIdsInChunks(resultIds, scaFeedbackRepository::findWithMessageByResultIds, feedback -> feedback.getResult().getId());
        Map<Long, Double> pointsByTestCaseId = testCaseFeedback.isEmpty() ? Map.of()
                : testCasePointsService.calculateTestCasePoints(exerciseId, exerciseMaxPoints, solutionParticipation);

        return resultIds.stream().collect(Collectors.toMap(resultId -> resultId, resultId -> allItems(resultId, storedItems.getOrDefault(resultId, List.of()),
                testCaseFeedback.getOrDefault(resultId, List.of()), scaFeedback.getOrDefault(resultId, List.of()), pointsByTestCaseId)));
    }

    /**
     * Bulk-loads the typed automatic feedback (test-case and SCA rows, without messages) of the given
     * results with two queries and replaces the results' collections — the light-weight hydration used by
     * score re-calculation flows on detached results. Results absent from the database get empty
     * collections.
     *
     * @param results the results to hydrate
     */
    public void hydrateTypedFeedback(Collection<Result> results) {
        List<Long> resultIds = results.stream().map(Result::getId).filter(Objects::nonNull).toList();
        if (resultIds.isEmpty()) {
            return;
        }
        var testCaseFeedbackByResult = loadByResultIdsInChunks(resultIds, testCaseFeedbackRepository::findWithTestCaseByResultIds, feedback -> feedback.getResult().getId());
        var scaFeedbackByResult = loadByResultIdsInChunks(resultIds, scaFeedbackRepository::findByResultIds, feedback -> feedback.getResult().getId());
        for (Result result : results) {
            result.setTestCaseFeedbacks(testCaseFeedbackByResult.getOrDefault(result.getId(), List.of()));
            result.setScaFeedbacks(scaFeedbackByResult.getOrDefault(result.getId(), List.of()));
        }
    }

    /**
     * Maximum number of result ids passed into a single {@code IN} predicate. A whole-course data export
     * hydrates every participation of the course at once, which can exceed PostgreSQL's limit of 65535 bind
     * parameters per statement; loading in chunks keeps every statement well below it.
     */
    private static final int RESULT_ID_CHUNK_SIZE = 1000;

    private <T> Map<Long, List<T>> loadByResultIdsInChunks(List<Long> resultIds, Function<List<Long>, List<T>> loader, Function<T, Long> resultIdOf) {
        Map<Long, List<T>> byResultId = new HashMap<>();
        for (int start = 0; start < resultIds.size(); start += RESULT_ID_CHUNK_SIZE) {
            List<Long> chunk = resultIds.subList(start, Math.min(start + RESULT_ID_CHUNK_SIZE, resultIds.size()));
            for (T row : loader.apply(chunk)) {
                byResultId.computeIfAbsent(resultIdOf.apply(row), key -> new ArrayList<>()).add(row);
            }
        }
        return byResultId;
    }

    private static ProgrammingExercise exerciseOf(Result result) {
        if (result == null || result.getId() == null || result.getSubmission() == null || result.getSubmission().getParticipation() == null
                || !(result.getSubmission().getParticipation().getExercise() instanceof ProgrammingExercise programmingExercise)) {
            return null;
        }
        return programmingExercise;
    }

    /**
     * An initialized, non-empty in-memory collection is authoritative (e.g. a result fresh from build
     * processing); an uninitialized or initialized-but-empty one is not — the rows are loaded instead,
     * because a result deserialized from client input carries empty-initialized collections although the
     * database has rows.
     */
    private static boolean hasAuthoritativeTestCaseFeedback(Result result) {
        return Hibernate.isInitialized(result.getTestCaseFeedbacks()) && !result.getTestCaseFeedbacks().isEmpty();
    }

    private static boolean hasAuthoritativeScaFeedback(Result result) {
        return Hibernate.isInitialized(result.getScaFeedbacks()) && !result.getScaFeedbacks().isEmpty();
    }

    private static List<FeedbackItemDTO> allItems(Long resultId, List<FeedbackItemDTO> storedItems, List<TestCaseFeedback> testCaseFeedbacks, List<ScaFeedback> scaFeedbacks,
            Map<Long, Double> pointsByTestCaseId) {
        // The id of an item names the row it comes from, so the row has to be saved first. Reaching this with an unsaved row means a caller wants to send a result before
        // saving it - fail with something diagnosable rather than a NullPointerException below.
        if (testCaseFeedbacks.stream().anyMatch(feedback -> feedback.getId() == null) || scaFeedbacks.stream().anyMatch(feedback -> feedback.getId() == null)) {
            throw new IllegalStateException("The typed automatic feedback of result " + resultId + " has to be saved before it can be sent");
        }
        List<FeedbackItemDTO> items = new ArrayList<>(storedItems);
        testCaseFeedbacks.forEach(feedback -> items.add(toItem(feedback, pointsByTestCaseId)));
        scaFeedbacks.forEach(feedback -> items.add(toItem(feedback, resultId)));
        return List.copyOf(items);
    }

    private static FeedbackItemDTO toItem(TestCaseFeedback feedback, Map<Long, Double> pointsByTestCaseId) {
        double credits = Boolean.TRUE.equals(feedback.isPositive()) && feedback.getTestCase() != null ? pointsByTestCaseId.getOrDefault(feedback.getTestCase().getId(), 0.0) : 0.0;
        return FeedbackItemDTO.ofTestCase(syntheticTestCaseId(feedback.getId()), feedback, credits);
    }

    private static FeedbackItemDTO toItem(ScaFeedback feedback, long resultId) {
        // the clients show the category reported by the tool; migrated rows whose original JSON was unparseable have none and fall back to the Artemis category
        String issueCategory = feedback.getToolCategory() != null ? feedback.getToolCategory() : feedback.getCategory();
        String issue;
        try {
            issue = serializeScaIssueWithinFeedbackLimit(feedback, issueCategory);
        }
        catch (JacksonException e) {
            log.warn("Could not serialize SCA issue {} of result {} for the client", feedback.getId(), resultId, e);
            issue = StringUtils.truncate(feedback.getMessageText(), Constants.FEEDBACK_DETAIL_TEXT_DATABASE_MAX_LENGTH);
        }
        return FeedbackItemDTO.ofCodeIssue(syntheticScaId(feedback.getId()), feedback, issue);
    }

    /**
     * Keeps the legacy SCA detail-text contract (a valid JSON object within the feedback column limit). Escaping can
     * make a message much longer in JSON than its raw character count — truncating the serialized JSON would then
     * cut it in the middle of a string and make every client-side {@code JSON.parse} fail. Find the longest message
     * prefix whose complete serialized issue still fits instead.
     */
    private static String serializeScaIssueWithinFeedbackLimit(ScaFeedback source, String issueCategory) {
        String message = source.getMessageText();
        StaticCodeAnalysisIssue issue = createScaIssue(source, issueCategory, message, true);
        String serialized = objectMapper.writeValueAsString(issue);
        if (serialized.length() <= Constants.FEEDBACK_DETAIL_TEXT_DATABASE_MAX_LENGTH) {
            return serialized;
        }

        // The writer caps every metadata field, so normally only the message can make the JSON overflow. Keep a
        // defensive fallback for migrated/pathological data whose escaped metadata exceeds the limit on its own:
        // a valid message-only issue is more useful than an invalid JSON fragment that breaks result rendering.
        boolean includeMetadata = objectMapper.writeValueAsString(createScaIssue(source, issueCategory, null, true)).length() <= Constants.FEEDBACK_DETAIL_TEXT_DATABASE_MAX_LENGTH;
        if (!includeMetadata) {
            log.warn("The metadata of SCA issue {} exceeds the feedback detail-text limit; serializing the message and penalty only", source.getId());
        }

        if (message == null || message.isEmpty()) {
            return objectMapper.writeValueAsString(createScaIssue(source, issueCategory, null, includeMetadata));
        }

        int lowerBound = 0;
        int upperBound = message.codePointCount(0, message.length());
        String bestFit = objectMapper.writeValueAsString(createScaIssue(source, issueCategory, null, includeMetadata));
        while (lowerBound <= upperBound) {
            int candidateCodePoints = lowerBound + (upperBound - lowerBound) / 2;
            int candidateEndIndex = message.offsetByCodePoints(0, candidateCodePoints);
            String candidate = objectMapper.writeValueAsString(createScaIssue(source, issueCategory, message.substring(0, candidateEndIndex), includeMetadata));
            if (candidate.length() <= Constants.FEEDBACK_DETAIL_TEXT_DATABASE_MAX_LENGTH) {
                bestFit = candidate;
                lowerBound = candidateCodePoints + 1;
            }
            else {
                upperBound = candidateCodePoints - 1;
            }
        }
        return bestFit;
    }

    private static StaticCodeAnalysisIssue createScaIssue(ScaFeedback source, String issueCategory, String message, boolean includeMetadata) {
        return new StaticCodeAnalysisIssue(includeMetadata ? source.getFilePath() : null, includeMetadata ? source.getStartLine() : null,
                includeMetadata ? source.getEndLine() : null, includeMetadata ? source.getStartColumn() : null, includeMetadata ? source.getEndColumn() : null,
                includeMetadata ? source.getRule() : null, includeMetadata ? issueCategory : null, message, includeMetadata ? source.getPriority() : null, source.getPenalty());
    }
}

package de.tum.cit.aet.artemis.iris.service.pyris;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import org.springframework.web.util.DefaultUriBuilderFactory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.communication.dto.FaqCensusDTO;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisSupportLevel;
import de.tum.cit.aet.artemis.iris.dto.IngestionState;
import de.tum.cit.aet.artemis.iris.dto.IngestionStateResponseDTO;
import de.tum.cit.aet.artemis.iris.exception.IrisException;
import de.tum.cit.aet.artemis.iris.exception.IrisForbiddenException;
import de.tum.cit.aet.artemis.iris.exception.IrisInternalPyrisErrorException;
import de.tum.cit.aet.artemis.iris.service.pyris.client.PyrisHttpClient;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisErrorResponseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisPipelineExecutionSettingsDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.faqingestionwebhook.PyrisFaqWebhookDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.faqingestionwebhook.PyrisWebhookFaqDeletionExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.faqingestionwebhook.PyrisWebhookFaqIngestionExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.lectureingestionwebhook.PyrisLectureUnitMetadataWebhookDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.lectureingestionwebhook.PyrisLectureUnitVisibilityWebhookDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.lectureingestionwebhook.PyrisWebhookLectureDeletionExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.search.PyrisAccessContextDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.search.PyrisEntityCandidateDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.search.PyrisGlobalSearchAnswerRequestDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.search.PyrisLectureSearchRequestDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.search.PyrisLectureSearchResultDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.job.GlobalSearchAnswerJob;
import de.tum.cit.aet.artemis.iris.web.internal.PyrisInternalStatusUpdateResource;
import de.tum.cit.aet.artemis.lecture.dto.IngestionCensusDTO;

/**
 * Connects Artemis to Pyris through its generated HTTP interface.
 * Pyris is responsible for executing the pipelines using (MM)LLMs and other tools asynchronously.
 * Status updates are sent to Artemis via {@link PyrisInternalStatusUpdateResource}
 */
@Lazy
@Service
@Conditional(IrisEnabled.class)
public class PyrisConnectorService {

    /**
     * What Pyris puts in the body when it is asked about a lecture unit it has not ingested.
     */
    private static final String LECTURE_UNIT_NOT_INGESTED_DETAIL = "Lecture unit has not been ingested";

    private static final Logger log = LoggerFactory.getLogger(PyrisConnectorService.class);

    private final PyrisHttpClient client;

    private final PyrisHttpClient censusClient;

    private final JsonMapper objectMapper;

    private final PyrisCallbackTokenService callbackTokenService;

    private final String artemisBaseUrl;

    public PyrisConnectorService(@Qualifier("pyrisRestClient") RestClient restClient, @Qualifier("censusPyrisRestClient") RestClient censusRestClient, JsonMapper objectMapper,
            PyrisCallbackTokenService callbackTokenService, @Value("${artemis.iris.url}") String pyrisUrl, @Value("${server.url}") String artemisBaseUrl) {
        this.client = httpClient(restClient, pyrisUrl);
        this.censusClient = httpClient(censusRestClient, pyrisUrl);
        this.artemisBaseUrl = artemisBaseUrl;
        this.objectMapper = objectMapper;
        this.callbackTokenService = callbackTokenService;
    }

    // Retain each configured request factory, timeout, message converter and installation-key interceptor.
    static PyrisHttpClient httpClient(RestClient transport, String baseUrl) {
        // The shared RestClient already has a URI factory. It takes precedence over baseUrl(String), so install the base on the factory itself.
        var adapter = RestClientAdapter.create(transport.mutate().uriBuilderFactory(new DefaultUriBuilderFactory(baseUrl)).build());
        return HttpServiceProxyFactory.builderFor(adapter).build().createClient(PyrisHttpClient.class);
    }

    /**
     * Fetch the per-course ingestion census from Pyris: the aggregated vector index state of every
     * lecture unit of the course, including the stamped content fingerprints.
     * <p>
     * The census is a read-only capability introduced together with the fingerprint stamping. An older
     * Pyris without the endpoint answers 404; that case and every transport failure return {@code null}
     * so callers treat the census as unavailable instead of failing their reconcile pass.
     *
     * @param courseId the id of the course to take the census for
     * @return the census, or {@code null} when Pyris does not offer or cannot answer the endpoint
     */
    @Nullable
    public IngestionCensusDTO getIngestionCensus(long courseId) {
        try {
            var response = censusClient.ingestionCensus(courseId, artemisBaseUrl);
            if (!response.getStatusCode().is2xxSuccessful() || !response.hasBody()) {
                log.warn("Ingestion census for course {} returned status {} without a usable body", courseId, response.getStatusCode());
                return null;
            }
            return response.getBody();
        }
        catch (HttpStatusCodeException e) {
            if (e.getStatusCode().value() == 404) {
                log.debug("Pyris does not offer the ingestion census endpoint (404), skipping census for course {}", courseId);
            }
            else {
                log.warn("Ingestion census for course {} failed with status {}", courseId, e.getStatusCode());
            }
            return null;
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.warn("Ingestion census for course {} failed: {}", courseId, e.getMessage());
            return null;
        }
    }

    /**
     * Whether a failed request failed in the transport, for example a connection that could not be made or a read that timed out, as opposed to an answer that was
     * received and could not be used. The client reports a transport failure while reading the headers as a {@link ResourceAccessException}, but one while reading the
     * body as a plain {@link RestClientException} whose cause is the {@link IOException}, so the causes are looked at as well.
     */
    private static boolean isTransportFailure(Exception exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ResourceAccessException || cause instanceof IOException) {
                return true;
            }
        }
        return false;
    }

    /**
     * Searches for lecture units in Pyris using a query string.
     *
     * @param query            the search query
     * @param limit            the maximum number of results to return
     * @param courseIds        optional list of course IDs to restrict the search scope; null means global search across all courses
     * @param excludeCourseIds optional list of course IDs Pyris has to hide itself; only needed for a caller sent without a course ceiling, since every other
     *                             exclusion is already subtracted from {@code courseIds}
     * @param accessContext    the requesting user's role-grouped course access, applied by Pyris as an opaque filter; null for old clients
     * @param selection        the verified AI choice for a user query, absent for internal course material lookups
     * @return list of matching lecture search results
     */
    public List<PyrisLectureSearchResultDTO> searchLectures(String query, int limit, @Nullable List<Long> courseIds, @Nullable List<Long> excludeCourseIds,
            @Nullable PyrisAccessContextDTO accessContext, @Nullable AiSelectionDecision selection) {
        try {
            var requestDTO = new PyrisLectureSearchRequestDTO(query, limit, artemisBaseUrl, courseIds, excludeCourseIds, accessContext, selection);
            var response = client.searchLectures(requestDTO);
            if (!response.getStatusCode().is2xxSuccessful() || !response.hasBody() || response.getBody() == null) {
                return List.of();
            }
            return response.getBody();
        }
        catch (HttpStatusCodeException e) {
            throw toSearchException(e, selection);
        }
        catch (RestClientException | IllegalArgumentException e) {
            // Pyris is down or too slow, which is an outage of another service and no defect of Artemis, so the stack trace is not needed. A connection that fails
            // while the body is read is one as well. An answer that cannot be read is not and stays a connector failure.
            if (isTransportFailure(e)) {
                log.warn("Pyris did not answer the lecture search: {}", e.getMessage());
                throw new PyrisUnavailableException("Could not fetch lecture search results from Pyris");
            }
            log.error("Failed to search lectures in Pyris", e);
            throw new PyrisConnectorException("Could not fetch lecture search results from Pyris");
        }
    }

    /**
     * Asks Pyris to answer a question using course content via the async pipeline (POST /api/v1/pipelines/global-search/run → 202).
     * Pyris will POST two webhook callbacks to Artemis:
     * 1. A "thinking" update (~2 ms after this call) when the query is classified as a real question.
     * 2. A "result" update when the LLM finishes, containing the answer (or null for navigation queries).
     *
     * @param query            the user's question
     * @param limit            the maximum number of source segments to retrieve
     * @param job              the global search answer job registered for this request
     * @param aiSelection      the user's LLM selection (LOCAL_AI or CLOUD_AI)
     * @param accessContext    the requesting user's role-grouped course access, applied by Pyris as an opaque filter (may be null)
     * @param entityCandidates pre-fetched, access-filtered entity candidates for the answer pipeline (may be null or empty)
     * @param courseIds        optional course scope from the search UI's active course filter, {@code null} for unscoped
     *                             (search everything the access context permits)
     * @param excludeCourseIds course ids to hide regardless of {@code courseIds}; only needed for a caller with no
     *                             {@code courseIds} ceiling to narrow itself (unrestricted access)
     * @param searchesNothing  whether the caller already resolved the scope to nothing (e.g. every requested course
     *                             was excluded); distinct from an unscoped {@code courseIds}, and passed as its own
     *                             field since an empty {@code courseIds} list does not survive the wire
     */
    public void executeGlobalSearchIrisAnswer(String query, int limit, GlobalSearchAnswerJob job, AiSelectionDecision aiSelection, @Nullable PyrisAccessContextDTO accessContext,
            @Nullable List<PyrisEntityCandidateDTO> entityCandidates, @Nullable List<Long> courseIds, @Nullable List<Long> excludeCourseIds, boolean searchesNothing) {
        try {
            // streamResponse: Pyris posts throttled partial-answer snapshots while the LLM generates,
            // which this service forwards to the client as partial WebSocket updates.
            // Issued for exactly the job registered for this request, not for whatever holds the run id by now: the token names this request's
            // invocation, so it is never accepted for another request with the same client-chosen run id.
            var callbackToken = callbackTokenService.issue(job);
            var settings = new PyrisPipelineExecutionSettingsDTO(job.jobId(), callbackToken, aiSelection, artemisBaseUrl, null, IrisSupportLevel.MODERATE.jsonValue(),
                    Boolean.TRUE);
            var requestDTO = new PyrisGlobalSearchAnswerRequestDTO(query, limit, settings, accessContext, entityCandidates, courseIds, excludeCourseIds, searchesNothing);
            var response = client.runGlobalSearch(requestDTO);
            if (response.getStatusCode().value() != HttpStatus.ACCEPTED.value()) {
                log.warn("Unexpected status {} from Pyris search/ask async", response.getStatusCode().value());
                throw new PyrisConnectorException("Unexpected status from Pyris global-search pipeline: " + response.getStatusCode().value());
            }
        }
        catch (HttpStatusCodeException e) {
            throw toSearchException(e, aiSelection);
        }
        catch (ResourceAccessException e) {
            log.warn("Pyris did not take the async search/ask request: {}", e.getMessage());
            throw new PyrisUnavailableException("Could not send global search Iris answer request to Pyris");
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.error("Failed to send async search/ask request to Pyris", e);
            throw new PyrisConnectorException("Could not send global search Iris answer request to Pyris");
        }
    }

    /**
     * Dispatches a typed pipeline operation and translates transport failures for the job owner.
     *
     * @param request the generated client call with its execution payload
     */
    public void executePipeline(Consumer<PyrisHttpClient> request) {
        try {
            request.accept(client);
        }
        catch (HttpStatusCodeException e) {
            throw toIrisException(e);
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.error("Failed to send request to Pyris", e);
            throw new PyrisConnectorException("Could not fetch response from Iris");
        }
    }

    /**
     * Executes a lightweight lecture metadata webhook in Pyris.
     *
     * @param dto The DTO sent as a body for the execution
     * @return whether Pyris accepted the update, false if it does not hold the lecture unit
     */
    public boolean executeLectureMetadataWebhook(PyrisLectureUnitMetadataWebhookDTO dto) {
        return executeLectureUpdateWebhook("metadata", dto.lectureUnitId(), () -> client.updateLectureMetadata(dto));
    }

    /**
     * Executes a lightweight lecture visibility webhook in Pyris.
     *
     * @param dto The DTO sent as a body for the execution
     * @return whether Pyris accepted the update, false if it does not hold the lecture unit
     */
    public boolean executeLectureVisibilityWebhook(PyrisLectureUnitVisibilityWebhookDTO dto) {
        return executeLectureUpdateWebhook("visibility", dto.lectureUnitId(), () -> client.updateLectureVisibility(dto));
    }

    /** Metadata and visibility updates have the same not-ingested outcome and transport failure semantics. */
    private boolean executeLectureUpdateWebhook(String operation, Long lectureUnitId, Runnable update) {
        try {
            update.run();
            return true;
        }
        catch (HttpStatusCodeException e) {
            if (reportsLectureUnitNotIngested(e)) {
                log.info("Pyris does not hold lecture unit {}, so its {} has nothing to update", lectureUnitId, operation);
                return false;
            }
            log.error("Failed to send lecture unit {} {} to Pyris: status {}", operation, lectureUnitId, e.getStatusCode().value());
            throw toIrisException(e);
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.error("Failed to send lecture unit {} {} to Pyris: {}", operation, lectureUnitId, e.getClass().getSimpleName());
            throw new PyrisConnectorException("Could not send lecture " + operation + " to Pyris");
        }
    }

    /**
     * Executes a webhook and send lectures to the webhook with the given variant
     *
     * @param executionDTO The DTO sent as a body for the execution
     */
    public void executeLectureDeletionWebhook(PyrisWebhookLectureDeletionExecutionDTO executionDTO) {
        try {
            client.deleteLectures(executionDTO);
        }
        catch (HttpStatusCodeException e) {
            // Status only: the exception message quotes the response body, which may echo the request and its callback token.
            log.error("Failed to send lectures to Pyris: status {}", e.getStatusCode().value());
            throw toIrisException(e);
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.error("Failed to send lectures to Pyris", e);
            throw new PyrisConnectorException("Could not fetch response from Pyris");
        }
    }

    /**
     * @param exception the error Pyris answered a lecture unit webhook with
     * @return whether it is Pyris reporting that it does not hold the lecture unit, rather than any other 404
     */
    private boolean reportsLectureUnitNotIngested(HttpStatusCodeException exception) {
        if (exception.getStatusCode() != HttpStatus.NOT_FOUND) {
            return false;
        }
        // The status alone is not enough. A renamed endpoint or a gateway in front of Pyris also answers 404, and
        // reading that as "this unit was never ingested" would settle every lecture unit of the installation at once.
        try {
            var response = objectMapper.readValue(exception.getResponseBodyAsByteArray(), PyrisErrorResponseDTO.class);
            return response != null && LECTURE_UNIT_NOT_INGESTED_DETAIL.equals(response.detail());
        }
        catch (JacksonException _) {
            return false;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ModelRejection(@Nullable Reason detail) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        private record Reason(@Nullable String type) {
        }
    }

    private RuntimeException toSearchException(HttpStatusCodeException e, @Nullable AiSelectionDecision selection) {
        if (selection == AiSelectionDecision.LOCAL_AI && e.getStatusCode() == HttpStatus.BAD_REQUEST) {
            try {
                var response = objectMapper.readValue(e.getResponseBodyAsByteArray(), ModelRejection.class);
                if (response != null && response.detail() != null && "local_llm_disabled".equals(response.detail().type())) {
                    return new PyrisUnavailableException("Local AI search is unavailable");
                }
            }
            catch (JacksonException _) {
                // Unexpected response bodies may contain credentials. Only pass on the status.
            }
        }
        return toIrisException(e);
    }

    private IrisException toIrisException(HttpStatusCodeException e) {
        // A proxy can echo the request, including the callback credential, in its error body.
        // Never expose that body to the user or copy it to a log.
        return switch (e.getStatusCode().value()) {
            case 401, 403 -> new IrisForbiddenException();
            default -> new IrisInternalPyrisErrorException(e.getStatusCode().value() + " " + e.getStatusText());
        };
    }

    /**
     * Fetch the FAQ census of this Artemis instance: every FAQ row the Iris index holds for it, plus legacy rows without an instance.
     *
     * @return the census, or {@code null} when it is unavailable (an older Pyris without the endpoint, an error, or a timeout); the caller then
     *         skips reconciliation
     */
    @Nullable
    public FaqCensusDTO getFaqCensus() {
        try {
            var response = censusClient.faqCensus(artemisBaseUrl);
            if (!response.getStatusCode().is2xxSuccessful() || !response.hasBody()) {
                log.warn("FAQ census returned status {} without a usable body", response.getStatusCode());
                return null;
            }
            return response.getBody();
        }
        catch (HttpStatusCodeException e) {
            if (e.getStatusCode().value() == 404) {
                log.debug("Pyris does not offer the FAQ census endpoint (404), skipping FAQ reconciliation");
            }
            else {
                log.warn("FAQ census failed with status {}", e.getStatusCode());
            }
            return null;
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.warn("FAQ census failed: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Executes a webhook and send faqs to the webhook with the given variant. This webhook adds an FAQ in the Pyris system.
     *
     * @param toUpdateFaq  The DTO containing the faq to update
     * @param executionDTO The DTO sent as a body for the execution
     */
    public void executeFaqAdditionWebhook(PyrisFaqWebhookDTO toUpdateFaq, PyrisWebhookFaqIngestionExecutionDTO executionDTO) {
        try {
            client.ingestFaq(executionDTO);
        }
        catch (HttpStatusCodeException e) {
            // Status only: the exception message quotes the response body, which may echo the request and its callback token.
            log.error("Failed to send faq {} to Pyris: status {}", toUpdateFaq.faqId(), e.getStatusCode().value());
            throw toIrisException(e);
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.error("Failed to send faq {} to Pyris: {}", toUpdateFaq.faqId(), e.getMessage());
            throw new PyrisConnectorException("Could not fetch response from Pyris");
        }
    }

    /**
     * Executes a webhook and adds faqs to the webhook with the given variant. This webhook deletes an FAQ in the Pyris system.
     *
     * @param executionDTO The DTO sent as a body for the execution
     */
    public void executeFaqDeletionWebhook(PyrisWebhookFaqDeletionExecutionDTO executionDTO) {
        try {
            client.deleteFaqs(executionDTO);
        }
        catch (HttpStatusCodeException e) {
            // Status only: the exception message quotes the response body, which may echo the request and its callback token.
            log.error("Failed to send faqs to Pyris: status {}", e.getStatusCode().value());
            throw toIrisException(e);
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.error("Failed to send faqs to Pyris", e);
            throw new PyrisConnectorException("Could not fetch response from Pyris");
        }
    }

    /**
     * Retrieves the ingestion state for an FAQ on this Artemis installation.
     *
     * @param courseId id of the course
     * @param faqId    id of the FAQ
     * @return The ingestion state of the FAQ
     *
     */
    IngestionState getFaqIngestionState(long courseId, long faqId) {
        try {
            IngestionStateResponseDTO response = client.faqIngestionState(courseId, faqId, artemisBaseUrl).getBody();
            if (response == null || response.state() == null) {
                throw new PyrisConnectorException("Pyris did not return an FAQ ingestion state");
            }
            return response.state();
        }
        catch (RestClientException | IllegalArgumentException e) {
            log.error("Error fetching ingestion state for FAQ {}: {}", faqId, e.getClass().getSimpleName());
            throw new PyrisConnectorException("Error fetching ingestion state for FAQ " + faqId);
        }
    }
}

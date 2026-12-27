package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.util.InFlightRequests;
import de.tum.cit.aet.artemis.exercise.service.MathFormulaExtractor.Formula;

/** Shares one private renderer and its cached images between HTML and the PDF writer. Only LaTeX bodies leave Artemis. */
@Lazy
@Service
@Profile(PROFILE_CORE)
public class MathRenderingService {

    public static final String VERSION = "ratex-0.1.16+fonts.1+svg.1";

    private static final int MAX_BATCH_BYTES = 4 * 1024 * 1024;

    private static final int MAX_DOCUMENT_BYTES = 2 * MAX_BATCH_BYTES;

    private static final int MAX_FORMULAS = 256;

    private static final Set<String> ERRORS = Set.of("UNSUPPORTED_COMMAND", "INVALID_FORMULA", "MISSING_GLYPH", "LIMIT");

    private final RestClient client;

    private final JsonMapper mapper;

    private final String url;

    private final Cache cache;

    private final InFlightRequests<String, String> requests = new InFlightRequests<>();

    public MathRenderingService(@Qualifier("mathRendererRestClient") RestClient client, JsonMapper mapper,
            @Value("${artemis.math-renderer.url:http://localhost:8077}") String url, CacheManager cacheManager) {
        this.client = client;
        this.mapper = mapper;
        this.url = url;
        this.cache = Objects.requireNonNull(cacheManager.getCache("mathFormulas"));
    }

    private record Input(int id, String source, boolean display) {
    }

    private record Response(String rendererVersion, List<Item> items) {
    }

    private record Item(Integer id, String error, String svg, Double widthEm, Double heightEm, Double depthEm) {
    }

    /** Exactly one of svg and error is present. Height includes depth, both in em. */
    public record Outcome(@Nullable String svg, double widthEm, double heightEm, double depthEm, @Nullable String error) {

        private static Outcome failed(String code) {
            return new Outcome(null, 0, 0, 0, code);
        }
    }

    /**
     * Renders distinct formulas in bounded batches. Never resend a document or log content on failure.
     *
     * @param occurrences formulas in the order of the caller
     * @param darkMode    whether to draw in white by default
     * @return one result per occurrence, including local formula errors and temporary failures
     */
    public List<Outcome> render(List<Formula> occurrences, boolean darkMode) {
        return render(occurrences, darkMode, System::nanoTime);
    }

    List<Outcome> render(List<Formula> occurrences, boolean darkMode, LongSupplier nanoTime) {
        var unique = new LinkedHashMap<Formula, Outcome>();
        var inputs = new ArrayList<Input>();
        for (var formula : occurrences) {
            if (unique.containsKey(formula)) {
                continue;
            }
            if (inputs.size() >= MAX_FORMULAS || formula.latex().getBytes(StandardCharsets.UTF_8).length > 8192) {
                unique.put(formula, Outcome.failed("LIMIT"));
                continue;
            }
            inputs.add(new Input(inputs.size(), formula.latex(), formula.displayMode()));
            unique.put(formula, Outcome.failed("UNAVAILABLE"));
        }
        int remaining = MAX_DOCUMENT_BYTES;
        long start = nanoTime.getAsLong();
        // Reserve the connection and read timeouts (3.5 s) before starting another batch.
        int offset = 0;
        while (offset < inputs.size()) {
            if (nanoTime.getAsLong() - start >= Duration.ofMillis(1500).toNanos()) {
                // Keep unattempted formulas UNAVAILABLE. A slow batch is temporary, unlike a fixed content limit.
                break;
            }
            int end = offset;
            int requestBytes = 128;
            while (end < inputs.size() && end - offset < 64) {
                requestBytes += mapper.writeValueAsBytes(inputs.get(end)).length + 1;
                if (requestBytes > 1024 * 1024) {
                    break;
                }
                end++;
            }
            var batch = inputs.subList(offset, end);
            offset = end;
            try {
                var results = renderBatch(batch, darkMode);
                for (Input item : batch) {
                    var outcome = results.get(item.id());
                    if (outcome.svg() != null) {
                        if (outcome.svg().length() > remaining) {
                            outcome = Outcome.failed("LIMIT");
                        }
                        else {
                            remaining -= outcome.svg().length();
                        }
                    }
                    unique.put(new Formula(item.source(), item.display()), outcome);
                }
            }
            catch (RestClientException | JacksonException | IllegalArgumentException | CompletionException invalid) {
                // A failed batch is not evidence that the author wrote invalid LaTeX.
                break;
            }
        }
        return occurrences.stream().map(unique::get).toList();
    }

    private Map<Integer, Outcome> renderBatch(List<Input> batch, boolean darkMode) {
        String request = mapper.writeValueAsString(Map.of("theme", darkMode ? "dark" : "light", "items", batch));
        if (request.getBytes(StandardCharsets.UTF_8).length > 1024 * 1024) {
            throw new IllegalArgumentException("Oversized math request");
        }
        String cached = cache.get(request, String.class);
        if (cached != null) {
            return readOutcomes(cached, batch);
        }
        // The images depend on nothing but the request, so all readers of a statement share them. Only a valid response is stored.
        String response = requests.join(request, () -> requestImages(request));
        var outcomes = readOutcomes(response, batch);
        cache.put(request, response);
        return outcomes;
    }

    private String requestImages(String request) {
        return client.post().uri(url + "/v1/render").contentType(MediaType.APPLICATION_JSON).body(request).exchange((req, res) -> {
            if (res.getStatusCode().value() != 200 || !MediaType.APPLICATION_JSON.isCompatibleWith(res.getHeaders().getContentType())) {
                throw new IOException("Math service unavailable");
            }
            byte[] body = res.getBody().readNBytes(MAX_BATCH_BYTES + 1);
            if (body.length > MAX_BATCH_BYTES) {
                throw new IOException("Oversized math response");
            }
            return new String(body, StandardCharsets.UTF_8);
        });
    }

    private Map<Integer, Outcome> readOutcomes(String body, List<Input> batch) {
        Response response = mapper.readValue(body, Response.class);
        if (response == null || !VERSION.equals(response.rendererVersion()) || response.items() == null || response.items().size() != batch.size()) {
            throw new IllegalArgumentException("Invalid math response");
        }
        var results = new HashMap<Integer, Outcome>();
        for (Item item : response.items()) {
            if (item == null || item.id() == null || item.id() < batch.getFirst().id() || item.id() > batch.getLast().id() || results.containsKey(item.id())) {
                throw new IllegalArgumentException("Unexpected math identifier");
            }
            results.put(item.id(), validate(item));
        }
        return results;
    }

    private static Outcome validate(Item item) {
        if (item.error() != null && ERRORS.contains(item.error()) && item.svg() == null) {
            return Outcome.failed(item.error());
        }
        if (item.error() == null && item.svg() != null && item.widthEm() != null && item.widthEm() > 0 && item.widthEm() <= 1024 && item.heightEm() != null && item.heightEm() > 0
                && item.heightEm() <= 128 && item.depthEm() != null && Math.abs(item.depthEm()) <= 128 && MathSvgValidator.valid(item.svg())) {
            return new Outcome(item.svg(), item.widthEm(), item.heightEm(), item.depthEm(), null);
        }
        return Outcome.failed("UNAVAILABLE");
    }
}

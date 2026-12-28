package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Gatherers;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;

/**
 * The charts need a full calculation. Keep only the resulting table rows for paging, so a keystroke or sort
 * does not repeat the database reads and grading. A new visit always calculates fresh scores. Each instructor
 * has at most one snapshot per course or exam, and callers must authorize every request before reading it.
 */
@Lazy
@Service
@Profile(PROFILE_CORE)
public class ScorePageService {

    private final DistributedMap<String, String> snapshots;

    private final JsonMapper mapper;

    private static final int BLOCK_SIZE = 50;

    public ScorePageService(DistributedDataProvider provider, JsonMapper mapper) {
        this.snapshots = provider.getExpiringMap("instructor-score-pages", Duration.ofMinutes(5));
        this.mapper = mapper;
    }

    public record Table<T, S>(List<T> rows, S summary) {
    }

    private record Snapshot(UUID id, int total, String sort, boolean ascending) {
    }

    /**
     * Rebuild expired snapshots together with their statistics. Sort the matching rows before paging.
     *
     * @param <T>        row type
     * @param <S>        summary type
     * @param viewerId   authorized viewer for this request
     * @param scope      course or exam identifier scoped by the caller
     * @param request    zero-based page, filters and snapshot from the current view
     * @param rowType    type used to read stored rows
     * @param load       computes the complete roster and its statistics on a new visit or cache miss
     * @param matches    selects rows without changing the summary
     * @param order      ascending order of the requested column
     * @param tieBreaker fixed order for equal column values
     * @return the requested page, clamped to the last available page
     */
    public <T, S> ScorePageDTO<T, S> page(long viewerId, String scope, ScorePageRequestDTO request, Class<T> rowType, Supplier<Table<T, S>> load, Predicate<T> matches,
            Comparator<T> order, Comparator<T> tieBreaker) {
        // Old nodes store one JSON object. A different key lets those entries expire during a rolling update.
        var key = "v2:" + viewerId + ":" + scope;
        var comparator = (request.ascending() ? order : order.reversed()).thenComparing(tieBreaker);
        var stored = request.snapshot() == null ? null : snapshots.get(key);
        if (stored != null) {
            var header = mapper.readValue(stored.lines().findFirst().orElseThrow(), Snapshot.class);
            if (header.id().equals(request.snapshot())) {
                boolean sameOrder = header.sort().equals(request.sort()) && header.ascending() == request.ascending();
                boolean unfiltered = (request.search() == null || request.search().isBlank()) && request.minScore() == null && request.maxScore() == null
                        && request.submitted() == null;
                if (sameOrder && unfiltered) {
                    int page = clampedPage(request, header.total());
                    int from = page * request.size();
                    var rows = readRows(stored, rowType, from, Math.min(request.size(), header.total() - from));
                    return new ScorePageDTO<>(rows, header.total(), page, header.id(), null);
                }
                var matched = readRows(stored, rowType, 0, header.total()).stream().filter(matches);
                return slice(request, (sameOrder ? matched : matched.sorted(comparator)).toList(), header.id(), null);
            }
        }

        var table = load.get();
        var rows = table.rows().stream().sorted(comparator).toList();
        var header = new Snapshot(UUID.randomUUID(), rows.size(), request.sort(), request.ascending());
        if (rows.isEmpty()) {
            snapshots.remove(key);
        }
        else {
            // JSON Lines with a metadata record followed by blocks of rows. JSON escapes embedded newlines.
            var writer = mapper.writer().without(SerializationFeature.INDENT_OUTPUT);
            var encoded = new StringBuilder(writer.writeValueAsString(header));
            rows.stream().gather(Gatherers.windowFixed(BLOCK_SIZE)).forEach(block -> encoded.append('\n').append(writer.writeValueAsString(block)));
            snapshots.put(key, encoded.toString());
        }
        return slice(request, rows.stream().filter(matches).toList(), header.id(), table.summary());
    }

    private <T> List<T> readRows(String stored, Class<T> rowType, int from, int count) {
        int first = from / BLOCK_SIZE;
        int last = (from + count - 1) / BLOCK_SIZE;
        var type = mapper.getTypeFactory().constructCollectionType(List.class, rowType);
        return stored.lines().skip(1L + first).limit(last - first + 1L).flatMap(block -> mapper.<List<T>>readValue(block, type).stream()).skip(from % BLOCK_SIZE).limit(count)
                .toList();
    }

    private static int clampedPage(ScorePageRequestDTO request, int total) {
        return Math.min(request.page(), Math.max(0, total - 1) / request.size());
    }

    private static <T, S> ScorePageDTO<T, S> slice(ScorePageRequestDTO request, List<T> rows, UUID snapshot, S summary) {
        int page = clampedPage(request, rows.size());
        int from = page * request.size();
        return new ScorePageDTO<>(rows.subList(from, Math.min(from + request.size(), rows.size())), rows.size(), page, snapshot, summary);
    }

    /**
     * Missing grades and unassigned exercises have no numeric sort key.
     *
     * @param <T> row type
     * @param <U> comparable field type
     * @param key column value, possibly missing
     * @return an ascending comparator which puts missing values last
     */
    public static <T, U extends Comparable<? super U>> Comparator<T> by(Function<T, U> key) {
        return Comparator.comparing(key, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    public static BadRequestAlertException invalidSort() {
        return new BadRequestAlertException("Unknown score column", "scores", "invalidSort");
    }
}

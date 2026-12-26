package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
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

    private final UserRepository userRepository;

    public ScorePageService(DistributedDataProvider provider, JsonMapper mapper, UserRepository userRepository) {
        this.snapshots = provider.getExpiringMap("instructor-score-pages", Duration.ofMinutes(5));
        this.mapper = mapper;
        this.userRepository = userRepository;
    }

    public record Table<T, S>(List<T> rows, S summary) {
    }

    private record Snapshot<T>(UUID id, List<T> rows) {
    }

    /**
     * Rebuild expired snapshots together with their statistics. Sort the matching rows before paging.
     *
     * @param <T>        row type
     * @param <S>        summary type
     * @param scope      course or exam identifier scoped by the caller
     * @param request    zero-based page, filters and snapshot from the current view
     * @param rowType    type used to read stored rows
     * @param load       computes the complete roster and its statistics on a new visit or cache miss
     * @param matches    selects rows without changing the summary
     * @param order      ascending order of the requested column
     * @param tieBreaker fixed order for equal column values
     * @return the requested page, clamped to the last available page
     */
    public <T, S> ScorePageDTO<T, S> page(String scope, ScorePageRequestDTO request, Class<T> rowType, Supplier<Table<T, S>> load, Predicate<T> matches, Comparator<T> order,
            Comparator<T> tieBreaker) {
        var key = userRepository.getUserIdElseThrow() + ":" + scope;
        Snapshot<T> snapshot = null;
        S summary = null;
        if (request.snapshot() != null) {
            var stored = snapshots.get(key);
            if (stored != null) {
                snapshot = mapper.readValue(stored, mapper.getTypeFactory().constructParametricType(Snapshot.class, rowType));
            }
        }
        if (snapshot == null || !snapshot.id().equals(request.snapshot())) {
            var table = load.get();
            summary = table.summary();
            snapshot = new Snapshot<>(UUID.randomUUID(), table.rows());
            if (table.rows().isEmpty()) {
                snapshots.remove(key);
            }
            else {
                snapshots.put(key, mapper.writeValueAsString(snapshot));
            }
        }
        var comparator = request.ascending() ? order : order.reversed();
        var filtered = snapshot.rows().stream().filter(matches).sorted(comparator.thenComparing(tieBreaker)).toList();
        int page = Math.min(request.page(), Math.max(0, filtered.size() - 1) / request.size());
        int from = page * request.size();
        return new ScorePageDTO<>(filtered.subList(from, Math.min(from + request.size(), filtered.size())), filtered.size(), page, snapshot.id(), summary);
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

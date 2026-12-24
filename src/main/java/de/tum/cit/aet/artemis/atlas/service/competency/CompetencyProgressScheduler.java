package de.tum.cit.aet.artemis.atlas.service.competency;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE_AND_SCHEDULING;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository.PendingRefresh;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRefreshCursorRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRefreshCursorRepository.Change;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;

/**
 * Refresh derived progress on the scheduling node. No work is dispatched from result persistence.
 * Each page is replayable, including a failure between the competency and learning path writes.
 */
@Conditional(AtlasEnabled.class)
@Profile(PROFILE_CORE_AND_SCHEDULING)
@Lazy(false)
@Component
public class CompetencyProgressScheduler {

    private static final Logger log = LoggerFactory.getLogger(CompetencyProgressScheduler.class);

    private static final PageRequest PAGE = PageRequest.ofSize(128);

    private static final int MAX_PAGES = 16;

    private static final long BUDGET_NANOS = Duration.ofSeconds(2).toNanos();

    private final CompetencyRefreshCursorRepository cursors;

    private final CompetencyProgressRepository progress;

    private final CompetencyProgressService service;

    private final Clock clock;

    public CompetencyProgressScheduler(CompetencyRefreshCursorRepository cursors, CompetencyProgressRepository progress, CompetencyProgressService service, Optional<Clock> clock) {
        this.cursors = cursors;
        this.progress = progress;
        this.service = service;
        this.clock = clock.orElseGet(Clock::systemUTC);
    }

    /** Fixed delay prevents overlapping runs when the database is busy. */
    @Scheduled(fixedDelayString = "${artemis.atlas.progress-refresh-interval:60s}", initialDelayString = "${artemis.atlas.progress-refresh-interval:60s}")
    public void refresh() {
        SecurityUtils.runAsSystem(this::refreshChanges);
    }

    private void refreshChanges() {
        long start = System.nanoTime();
        // Auditing records modification time before commit. Allow a short settling period and replay the
        // tail of completed windows. A full page always advances by the exact (timestamp, id) key.
        var until = clock.instant().truncatedTo(ChronoUnit.MILLIS).minusSeconds(5);
        var cursor = cursors.findByIdElseThrow(1L);
        var after = cursor.getModifiedAt();
        long lastId = cursor.getLastResultId();
        boolean scanResults = after.isBefore(until);
        boolean scanDeletes = true;
        for (int page = 0; page < MAX_PAGES && (scanResults || scanDeletes); page++) {
            if (page > 0 && System.nanoTime() - start >= BUDGET_NANOS) {
                break;
            }
            Map<Long, Set<Long>> targets = new HashMap<>();
            List<PendingRefresh> pending = scanDeletes ? progress.findPendingRefreshes(PAGE) : List.of();
            scanDeletes = pending.size() == PAGE.getPageSize();
            pending.forEach(row -> targets.computeIfAbsent(row.competencyId(), ignored -> new HashSet<>()).add(row.userId()));
            List<Change> changes = scanResults ? cursors.findChanges(after, lastId, until, PAGE) : List.of();
            var ids = changes.stream().map(Change::id).toList();
            var changedTargets = ids.isEmpty() ? List.<CompetencyRefreshCursorRepository.Target>of() : cursors.findTargets(ids);
            changedTargets.forEach(row -> targets.computeIfAbsent(row.competencyId(), ignored -> new HashSet<>()).add(row.userId()));
            if (!targets.isEmpty()) {
                service.refreshCompetencies(targets, false);
                // A deletion before the first progress insert has no row to mark. Reconcile this page
                // once if a source disappeared during publication. Later deletes can mark the new row.
                if (!changedTargets.isEmpty() && cursors.countRemainingResults(ids) != ids.size()) {
                    service.refreshCompetencies(targets, false);
                }
            }
            if (!pending.isEmpty()) {
                // Keep the indexed token order for paging, but apply the writes in the same key order as progress refreshes.
                var ordered = pending.stream().sorted(Comparator.comparingLong(PendingRefresh::competencyId).thenComparingLong(PendingRefresh::userId)).toList();
                progress.acknowledgeRefreshes(ordered);
            }
            if (scanResults) {
                scanResults = changes.size() == PAGE.getPageSize();
                var next = scanResults ? changes.getLast() : new Change(0, until.minusSeconds(10));
                if (next.modified().isAfter(after) || next.modified().equals(after) && next.id() > lastId) {
                    if (cursors.advance(after, lastId, next.modified(), next.id()) == 0) {
                        return;
                    }
                    after = next.modified();
                    lastId = next.id();
                }
            }
        }
        log.debug("Refreshed result-based progress through {} in {} ms", after, Duration.ofNanos(System.nanoTime() - start).toMillis());
    }
}

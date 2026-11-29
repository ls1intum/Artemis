package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.util.TimeUtil.now;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Caffeine;

import de.tum.cit.aet.artemis.localvc.config.RepositoryArchiveScheduleProperties;
import de.tum.cit.aet.artemis.localvc.domain.RepositoryArchiveCursor;
import de.tum.cit.aet.artemis.localvc.domain.RepositoryArchiveCursor.Source;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveExamTimesDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveOwnerDTO;
import de.tum.cit.aet.artemis.localvc.repository.RepositoryArchiveCursorRepository;

@Service
@Lazy
@Profile("scheduling & localvc")
@ConditionalOnProperty(name = "artemis.version-control.repository-archive.scheduling-enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(RepositoryArchiveScheduleProperties.class)
public class RepositoryArchiveScheduleService {

    private static final int MAX_CACHED_PROJECTS = 1024;

    private static final Logger log = LoggerFactory.getLogger(RepositoryArchiveScheduleService.class);

    private final RepositoryArchiveCursorRepository inventory;

    private final LocalVCRepositoryStorageService storage;

    private final RepositoryArchiveScheduleProperties settings;

    private final RepositoryArchiveEligibility eligibility;

    private final URI baseUri;

    public RepositoryArchiveScheduleService(RepositoryArchiveCursorRepository inventory, LocalVCRepositoryStorageService storage, RepositoryArchiveScheduleProperties settings,
            @Value("${artemis.version-control.url}") URI baseUri) {
        this.inventory = inventory;
        this.storage = storage;
        this.settings = settings;
        this.eligibility = new RepositoryArchiveEligibility(inventory, settings);
        this.baseUri = baseUri;
    }

    /** Register the timer at startup, even on scheduling nodes that do not run deferred core initialization. */
    @Bean
    static SchedulingConfigurer repositoryArchiveSchedule(RepositoryArchiveScheduleProperties settings, ObjectProvider<RepositoryArchiveScheduleService> worker) {
        return tasks -> tasks.addFixedDelayTask(archiveDuringWindow(settings, worker::getObject), Duration.ofMinutes(1));
    }

    /** Resolve the inventory worker only when a tick falls inside the archiving window. */
    static Runnable archiveDuringWindow(RepositoryArchiveScheduleProperties settings, Supplier<RepositoryArchiveScheduleService> worker) {
        return () -> {
            LocalDate window = settings.windowAt(now());
            if (window != null && !Thread.currentThread().isInterrupted()) {
                worker.get().scan(window);
            }
        };
    }

    void scan(LocalDate window) {
        var cursors = new EnumMap<Source, RepositoryArchiveCursor>(Source.class);
        inventory.findAll().forEach(cursor -> cursors.put(cursor.getSource(), cursor));
        for (Source source : Source.values()) {
            cursors.computeIfAbsent(source, key -> inventory.saveAndFlush(new RepositoryArchiveCursor(key)));
        }
        // On restart the least recently visited source goes first, even when one repository consumes the entire window.
        var sources = cursors.values().stream().sorted(Comparator.comparing(RepositoryArchiveCursor::getLastVisited, Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(RepositoryArchiveCursor::getSource).toList();
        // Bound project discovery across pages. Every publication refreshes its project check directly from the database.
        var projects = Caffeine.newBuilder().maximumSize(MAX_CACHED_PROJECTS).<String, Boolean>build().asMap();
        while (within(window)) {
            boolean pending = false;
            for (Source source : sources) {
                var cursor = cursors.get(source);
                if (!window.equals(cursor.getCompletedWindow()) && within(window)) {
                    processPage(cursor, window, projects);
                    cursors.put(source, inventory.saveAndFlush(cursor));
                    pending = true;
                }
            }
            if (!pending) {
                return;
            }
        }
    }

    private void processPage(RepositoryArchiveCursor cursor, LocalDate window, Map<String, Boolean> projects) {
        var page = Pageable.ofSize(settings.pageSize());
        var candidates = switch (cursor.getSource()) {
            case STUDENT -> inventory.findStudents(cursor.getAfterId(), page);
            case TEMPLATE -> inventory.findTemplates(cursor.getAfterId(), page);
            case SOLUTION -> inventory.findSolutions(cursor.getAfterId(), page);
            case TESTS -> inventory.findTests(cursor.getAfterId(), page);
            case AUXILIARY -> inventory.findAuxiliaries(cursor.getAfterId(), page);
        };
        if (candidates.isEmpty()) {
            cursor.complete(window, now());
            return;
        }
        var owners = inventory.findOwners(candidates.stream().map(ArchiveCandidateDTO::uri).distinct().toList()).stream().collect(Collectors.groupingBy(ArchiveOwnerDTO::uri));
        var checked = new HashSet<String>();
        // Discovery shares one aggregate per real exam within this page. Publication always reads current working periods.
        var examTimes = new HashMap<Long, ArchiveExamTimesDTO>();
        long afterIdAtStart = cursor.getAfterId();
        int eligibleCount = 0;
        int archivedCount = 0;
        for (var candidate : candidates) {
            if (!within(window)) {
                break;
            }
            if (checked.add(candidate.uri())) {
                try {
                    var uri = new LocalVCRepositoryUri(candidate.uri());
                    // An old installation URL, extra path suffix or malformed URI must never select another repository on this volume.
                    var canonical = new LocalVCRepositoryUri(baseUri, uri.getRelativeRepositoryPath());
                    if (!candidate.uri().equals(canonical.toString())) {
                        if (projects.put(uri.getProjectKey(), false) != Boolean.FALSE) {
                            log.warn("LocalVC archive deferred project {} because it contains a noncanonical repository URL", uri.getProjectKey());
                        }
                    }
                    else if (eligibility.eligible(owners.getOrDefault(candidate.uri(), List.of()), uri.getProjectKey(), now(),
                            owner -> examTimes.computeIfAbsent(owner.examId(), ignored -> eligibility.sharedExamTimes(owner)))
                            && projects.computeIfAbsent(uri.getProjectKey(), key -> hasCanonicalProjectUris(uri))) {
                        eligibleCount++;
                        if (!settings.dryRun() && storage.archiveIfIdle(uri,
                                () -> within(window) && eligibility.eligible(inventory.findOwners(List.of(candidate.uri())), uri.getProjectKey(), now())
                                        && projects.compute(uri.getProjectKey(), (key, previous) -> hasCanonicalProjectUris(uri)) && within(window))) {
                            archivedCount++;
                        }
                    }
                }
                catch (IOException | RuntimeException ex) {
                    log.warn("LocalVC archiving deferred {} record {}", cursor.getSource(), candidate.id(), ex);
                }
            }
            if (!within(window)) {
                // If the first candidate alone ran out the window, revisit it on the next pass. Repeatedly starting the
                // next night with that same candidate could otherwise prevent the rest of its source from ever being scanned.
                if (cursor.getAfterId() == afterIdAtStart && !Thread.currentThread().isInterrupted()) {
                    cursor.checkpoint(candidate.id(), now());
                }
                break;
            }
            cursor.checkpoint(candidate.id(), now());
        }
        if (cursor.getAfterId() == candidates.getLast().id() && candidates.size() < page.getPageSize()) {
            cursor.complete(window, now());
        }
        log.info("LocalVC archive scan of {} after id {}: {} eligible, {} archived (dry run: {})", cursor.getSource(), cursor.getAfterId(), eligibleCount, archivedCount,
                settings.dryRun());
    }

    private boolean hasCanonicalProjectUris(LocalVCRepositoryUri uri) {
        String canonical = uri.toString();
        String prefix = canonical.substring(0, canonical.lastIndexOf('/') + 1);
        // PostgreSQL and MySQL accept escaped regex metacharacters. Java's quoted-literal syntax is engine-specific.
        StringBuilder pattern = new StringBuilder("^");
        for (char character : prefix.toCharArray()) {
            if ("\\.^$|?*+()[]{}".indexOf(character) >= 0) {
                pattern.append('\\');
            }
            pattern.append(character);
        }
        pattern.append("[A-Za-z0-9._~-]+[.]git$");
        if (inventory.findAmbiguousProjectUri(uri.getProjectKey(), prefix, pattern.toString()).isPresent()) {
            log.warn("LocalVC archive deferred project {} because its project key or repository URLs are ambiguous", uri.getProjectKey());
            return false;
        }
        return true;
    }

    private boolean within(LocalDate window) {
        return !Thread.currentThread().isInterrupted() && window.equals(settings.windowAt(now()));
    }
}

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
import java.util.Locale;
import java.util.Set;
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

    // Fetch one additional record to distinguish an exhaustive owner set from an incomplete one.
    private static final int MAX_OWNER_ROWS = 256;

    private static final Pageable OWNER_PAGE = Pageable.ofSize(MAX_OWNER_ROWS + 1);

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
        while (within(window)) {
            boolean pending = false;
            for (Source source : sources) {
                var cursor = cursors.get(source);
                if (!window.equals(cursor.getCompletedWindow()) && within(window)) {
                    processPage(cursor, window);
                    cursors.put(source, inventory.saveAndFlush(cursor));
                    pending = true;
                }
            }
            if (!pending) {
                return;
            }
        }
    }

    private void processPage(RepositoryArchiveCursor cursor, LocalDate window) {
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
        var batch = inventory.findOwners(candidates.stream().map(ArchiveCandidateDTO::uri).distinct().toList(), OWNER_PAGE);
        var ownersByUri = batch.stream().collect(Collectors.groupingBy(ArchiveOwnerDTO::uri));
        var checked = new HashSet<String>();
        // Discovery shares one aggregate per real exam within this page. Publication always reads current working periods.
        var examTimes = new HashMap<Long, ArchiveExamTimesDTO>();
        long afterIdAtStart = cursor.getAfterId();
        int count = 0;
        for (var candidate : candidates) {
            if (!within(window)) {
                break;
            }
            if (checked.add(candidate.uri())) {
                try {
                    var uri = new LocalVCRepositoryUri(candidate.uri());
                    var canonical = new LocalVCRepositoryUri(baseUri, uri.getRelativeRepositoryPath());
                    // A large owner set must not hide a still-open owner, or prevent the rest of the page from being checked.
                    var owners = batch.size() > MAX_OWNER_ROWS ? currentOwners(uri) : ownersByUri.getOrDefault(candidate.uri(), List.of());
                    if (candidate.uri().equals(canonical.toString()) && eligibility.eligible(owners, uri.getProjectKey(), now(), examTimes)) {
                        boolean counted = settings.dryRun() ? hasSingleAddress(uri)
                                : storage.archiveIfIdle(uri,
                                        () -> within(window) && eligibility.eligible(currentOwners(uri), uri.getProjectKey(), now()) && hasSingleAddress(uri) && within(window));
                        if (counted) {
                            count++;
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
        log.info("LocalVC archive scan of {} after id {}: {} {}", cursor.getSource(), cursor.getAfterId(), count, settings.dryRun() ? "eligible (dry run)" : "archived");
    }

    private List<ArchiveOwnerDTO> currentOwners(LocalVCRepositoryUri uri) {
        var owners = inventory.findOwners(List.of(uri.toString()), OWNER_PAGE);
        return owners.size() > MAX_OWNER_ROWS ? List.of() : owners;
    }

    /** Historical hosts can address the same folder. Leave ambiguous repositories live even if the known owners have closed. */
    private boolean hasSingleAddress(LocalVCRepositoryUri uri) {
        var keys = Set.of(uri.getRelativeRepositoryPath().getFileName().toString().toLowerCase(Locale.ROOT), "?" + uri.getProjectKey().toLowerCase(Locale.ROOT), "?");
        var addresses = inventory.findPhysicalRepositoryUris(keys, OWNER_PAGE);
        String folder = uri.folderNameForRepositoryUri();
        if (addresses.size() > MAX_OWNER_ROWS) {
            log.warn("LocalVC archive deferred {} because more than {} repository records match", folder, MAX_OWNER_ROWS);
            return false;
        }
        for (String address : addresses) {
            if (!uri.toString().equals(address)) {
                try {
                    if (folder.equalsIgnoreCase(new LocalVCRepositoryUri(address).folderNameForRepositoryUri())) {
                        log.warn("LocalVC archive deferred {} because multiple stored URLs refer to it", folder);
                        return false;
                    }
                }
                catch (RuntimeException ignored) {
                    // This record cannot open a LocalVC folder.
                }
            }
        }
        return true;
    }

    private boolean within(LocalDate window) {
        return !Thread.currentThread().isInterrupted() && window.equals(settings.windowAt(now()));
    }
}

package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;

/**
 * Archives the repositories that nobody can write to anymore, every night on the scheduling node, see {@link RepositoryArchivePolicy} for the rule.
 * <p>
 * The job keeps no state. It walks the programming exercises of ended courses in the order of their ids, looks at the repository folder of each, and archives what is due.
 * A run that is interrupted or stopped at the end of its time budget is continued by the next night, because what is archived is no longer a candidate. A repository that is
 * left with both its directory and its archive is repaired first, see {@link RepositoryArchive#repair}.
 */
@Service
@Lazy
@Profile("scheduling & localvc")
@ConditionalOnProperty(name = "artemis.version-control.repository-archive.enabled", havingValue = "true", matchIfMissing = true)
public class RepositoryArchiveScheduleService {

    private static final Logger log = LoggerFactory.getLogger(RepositoryArchiveScheduleService.class);

    private static final int PAGE_SIZE = 100;

    // An extension during a long run must not wait for the last repository in a large exercise.
    private static final int RECHECK_BATCH_SIZE = 16;

    /** Directories of an archiving or reading that was cut short, they are deleted when they are this old. */
    private static final Duration STALE_STAGING = Duration.ofDays(1);

    private static final String REPOSITORY_SUFFIX = ".git";

    private final ProgrammingExerciseRepository exerciseRepository;

    private final ProgrammingExerciseStudentParticipationRepository participationRepository;

    private final Path localVCBasePath;

    private final Duration margin;

    private final Duration maxDuration;

    private final boolean dryRun;

    public RepositoryArchiveScheduleService(ProgrammingExerciseRepository exerciseRepository, ProgrammingExerciseStudentParticipationRepository participationRepository,
            @Value("${artemis.version-control.local-vcs-repo-path}") Path localVCBasePath, @Value("${artemis.version-control.repository-archive.margin:P30D}") Duration margin,
            @Value("${artemis.version-control.repository-archive.max-duration:PT4H}") Duration maxDuration,
            @Value("${artemis.version-control.repository-archive.dry-run:false}") boolean dryRun) {
        this.exerciseRepository = exerciseRepository;
        this.participationRepository = participationRepository;
        this.localVCBasePath = localVCBasePath.normalize();
        this.margin = margin;
        this.maxDuration = maxDuration;
        this.dryRun = dryRun;
    }

    /** Registers the nightly run at startup, the service itself is only created when the run starts. */
    @Bean
    static SchedulingConfigurer repositoryArchiveSchedule(Environment environment, ObjectProvider<RepositoryArchiveScheduleService> service) {
        String cron = environment.getProperty("artemis.version-control.repository-archive.cron", "0 0 2 * * *");
        String zone = environment.getProperty("artemis.version-control.repository-archive.zone");
        CronTrigger trigger = zone == null || zone.isBlank() ? new CronTrigger(cron) : new CronTrigger(cron, ZoneId.of(zone));
        return tasks -> tasks.addCronTask(new CronTask(() -> service.getObject().archiveIdleRepositories(), trigger));
    }

    /**
     * Archives the repositories that are due, for as long as the time budget lasts.
     */
    public void archiveIdleRepositories() {
        var now = ZonedDateTime.now();
        var stopAt = Instant.now().plus(maxDuration);
        int archived = 0;
        long afterId = 0;
        log.info("Archiving the repositories whose deadline passed before {}{}", now.minus(margin), dryRun ? " (dry run)" : "");
        while (withinBudget(stopAt)) {
            List<ArchiveExerciseDTO> exercises = exerciseRepository.findArchiveCandidatesAfter(afterId, now.minus(margin), Pageable.ofSize(PAGE_SIZE));
            if (exercises.isEmpty()) {
                break;
            }
            for (ArchiveExerciseDTO exercise : exercises) {
                if (!withinBudget(stopAt)) {
                    break;
                }
                archived += archiveExercise(exercise, now, stopAt);
                afterId = exercise.id();
            }
        }
        log.info("Archived {} repositories{}", archived, dryRun ? " (dry run, none was changed)" : "");
    }

    private static boolean withinBudget(Instant stopAt) {
        return Instant.now().isBefore(stopAt) && !Thread.currentThread().isInterrupted();
    }

    private int archiveExercise(ArchiveExerciseDTO exercise, ZonedDateTime now, Instant stopAt) {
        Path projectDirectory = localVCBasePath.resolve(exercise.projectKey().toUpperCase(Locale.ROOT)).normalize();
        if (!projectDirectory.startsWith(localVCBasePath) || !Files.isDirectory(projectDirectory)) {
            return 0;
        }
        int archived = 0;
        var published = new HashMap<Path, Long>();
        try {
            List<Path> liveRepositories = prepareAndListLiveRepositories(projectDirectory);
            Map<String, ArchiveParticipationDTO> students = null;
            for (Path repository : liveRepositories) {
                if (!withinBudget(stopAt)) {
                    break;
                }
                if (students == null) {
                    students = RepositoryArchivePolicy.studentsByRepositoryFolder(participationRepository.findArchiveParticipationsByExerciseId(exercise.id()));
                }
                var student = students.get(repository.getFileName().toString());
                var deadline = RepositoryArchivePolicy.deadline(exercise, student);
                boolean eligible = RepositoryArchivePolicy.isEligible(deadline, now, margin);
                if (dryRun) {
                    if (eligible && !Files.exists(RepositoryArchive.zipPath(repository))) {
                        log.info("Would archive {}", repository);
                        archived++;
                    }
                    continue;
                }
                try {
                    if (archiveIfEligible(repository, eligible)) {
                        published.put(repository, student == null ? null : student.id());
                        archived++;
                        if (published.size() == RECHECK_BATCH_SIZE) {
                            archived -= recheckDeadlines(exercise.id(), published);
                            published.clear();
                        }
                    }
                }
                catch (IOException | RuntimeException e) {
                    // One repository that fails must not stop the others of the exercise, the next night tries again
                    log.warn("Could not archive or repair the repository {}", repository, e);
                }
            }
        }
        catch (IOException | RuntimeException e) {
            // The folder or the participations of one exercise cannot be read, the next night tries again
            log.warn("Could not archive the repositories of the exercise {}", exercise.id(), e);
        }
        return archived - recheckDeadlines(exercise.id(), published);
    }

    private int recheckDeadlines(long exerciseId, Map<Path, Long> published) {
        if (published.isEmpty()) {
            return 0;
        }
        try {
            return reopenExtendedRepositories(exerciseId, published);
        }
        catch (RuntimeException e) {
            log.error("Could not verify the current deadlines after archiving repositories of exercise {}", exerciseId, e);
            return 0;
        }
    }

    /** Returns true when archiving or repairing removed the live directory, so the final deadline check must include it. */
    private static boolean archiveIfEligible(Path repository, boolean eligible) throws IOException {
        var zip = RepositoryArchive.zipPath(repository);
        if (Files.exists(zip)) {
            // An extension can leave both copies in place because a repository with a live HEAD is already writable.
            RepositoryArchive.repair(repository, eligible);
            if (Files.exists(zip)) {
                return RepositoryArchive.isArchived(repository);
            }
        }
        if (!eligible) {
            return false;
        }
        if (!RepositoryArchive.archive(repository)) {
            log.warn("The repository {} cannot be archived and stays live", repository);
            return false;
        }
        return true;
    }

    private int reopenExtendedRepositories(long exerciseId, Map<Path, Long> published) {
        var current = exerciseRepository.findArchiveExerciseById(exerciseId);
        if (current.isEmpty()) {
            return 0;
        }
        var ids = published.values().stream().filter(Objects::nonNull).toList();
        var students = RepositoryArchivePolicy.studentsByRepositoryFolder(ids.isEmpty() ? List.of() : participationRepository.findArchiveParticipationsByIds(exerciseId, ids));
        var now = ZonedDateTime.now();
        int reopened = 0;
        for (Path repository : published.keySet()) {
            var deadline = RepositoryArchivePolicy.deadline(current.get(), students.get(repository.getFileName().toString()));
            if (!RepositoryArchivePolicy.isEligible(deadline, now, margin)) {
                try {
                    RepositoryArchive.reopen(repository);
                    reopened++;
                }
                catch (IOException | RuntimeException e) {
                    log.error("Could not reopen {} after its deadline changed", repository, e);
                }
            }
        }
        return reopened;
    }

    /** Whether a temporary directory is old enough to be left over. One that is removed while it is looked at belongs to a reading that just finished, and is not stale. */
    private static boolean isStale(Path staging) throws IOException {
        try {
            return Files.getLastModifiedTime(staging).toInstant().isBefore(Instant.now().minus(STALE_STAGING));
        }
        catch (NoSuchFileException e) {
            return false;
        }
    }

    /** Finishes an archiving that the server did not finish before it stopped. The directory may hold a push that the ZIP does not have, so it is never just deleted. */
    private static void recover(Path unverified) {
        try {
            RepositoryArchive.recover(unverified);
        }
        catch (IOException | RuntimeException e) {
            log.warn("Could not finish the archiving that left {} behind, the directory is kept", unverified, e);
        }
    }

    /** Cleans up staging directories. A live directory beside a ZIP needs a deadline check before repair. */
    private List<Path> prepareAndListLiveRepositories(Path projectDirectory) throws IOException {
        var live = new ArrayList<Path>();
        try (var entries = Files.list(projectDirectory)) {
            for (Path entry : entries.toList()) {
                String name = entry.getFileName().toString();
                if (RepositoryArchive.STAGING_NAME.matcher(name).matches() || RepositoryArchive.REOPEN_NAME.matcher(name).matches()) {
                    if (!dryRun && isStale(entry)) {
                        FileUtils.deleteQuietly(entry.toFile());
                    }
                }
                else if (RepositoryArchive.isUnverifiedDirectory(entry)) {
                    if (!dryRun) {
                        recover(entry);
                    }
                }
                else if (name.endsWith(REPOSITORY_SUFFIX) && Files.isDirectory(entry)) {
                    live.add(entry);
                }
            }
        }
        return live;
    }

}

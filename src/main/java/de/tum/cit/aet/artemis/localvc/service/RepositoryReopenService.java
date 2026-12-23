package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;

/**
 * Makes archived repositories live again before a date is moved into the future, so that they can be written to as soon as the date is saved.
 * <p>
 * A repository is archived once its deadline plus the margin has passed, see {@link RepositoryArchivePolicy}. A date that moves into the future can make that untrue. The
 * client asks how many archived repositories a change would affect, warns the instructor, and reopens them in one request that returns when they are all extracted. Only
 * then the new date is saved. Typical repositories are small, so the request extracts them in parallel threads and does not need a background job.
 */
@Service
@Lazy
@Profile(PROFILE_CORE)
public class RepositoryReopenService {

    private static final String REPOSITORY_SUFFIX = ".git";

    private final ProgrammingExerciseRepository exerciseRepository;

    private final ProgrammingExerciseStudentParticipationRepository participationRepository;

    private final Path localVCBasePath;

    private final Duration margin;

    private final int threads;

    public RepositoryReopenService(ProgrammingExerciseRepository exerciseRepository, ProgrammingExerciseStudentParticipationRepository participationRepository,
            @Value("${artemis.version-control.local-vcs-repo-path}") Path localVCBasePath, @Value("${artemis.version-control.repository-archive.margin:P30D}") Duration margin,
            @Value("${artemis.version-control.repository-archive.reopen-threads:8}") int threads) {
        this.exerciseRepository = exerciseRepository;
        this.participationRepository = participationRepository;
        this.localVCBasePath = localVCBasePath.normalize();
        this.margin = margin;
        this.threads = threads;
    }

    /**
     * Reopens the archived repositories of a course that the new end date of the course would leave archived although they are due to be writable.
     *
     * @param courseId   the course
     * @param newEndDate the new end date of the course, null if it shall have none
     * @param dryRun     whether to only count the repositories
     * @return the number of repositories that are or would be reopened
     */
    public int reopenForCourseEnd(long courseId, @Nullable ZonedDateTime newEndDate, boolean dryRun) {
        var exercises = exerciseRepository.findArchiveExercisesByCourseId(courseId).stream().map(exercise -> exercise.withCourseEndDate(newEndDate)).toList();
        return reopen(exercises, UnaryOperator.identity(), null, dryRun);
    }

    /**
     * Reopens the archived repositories of an exercise that the new due date of the exercise would leave archived although they are due to be writable.
     *
     * @param exerciseId the exercise
     * @param newDueDate the new due date of the exercise, null if it shall have none
     * @param dryRun     whether to only count the repositories
     * @return the number of repositories that are or would be reopened
     */
    public int reopenForExerciseDueDate(long exerciseId, @Nullable ZonedDateTime newDueDate, boolean dryRun) {
        var exercises = exerciseRepository.findArchiveExerciseById(exerciseId).map(exercise -> exercise.withDueDate(newDueDate)).stream().toList();
        // Saving the date removes the individual due dates that are before it, so that these students inherit the new date
        UnaryOperator<ArchiveParticipationDTO> dropIndividualDueDatesBeforeTheNewDate = student -> student.individualDueDate() != null
                && (newDueDate == null || student.individualDueDate().isBefore(newDueDate)) ? student.withIndividualDueDate(null) : student;
        return reopen(exercises, dropIndividualDueDatesBeforeTheNewDate, null, dryRun);
    }

    /**
     * Reopens the archived repositories of students whose individual due date is moved.
     *
     * @param exerciseId the exercise
     * @param newDates   the new individual due dates by participation id, a null date removes the individual due date
     * @param dryRun     whether to only count the repositories
     * @return the number of repositories that are or would be reopened
     */
    public int reopenForIndividualDueDates(long exerciseId, Map<Long, @Nullable ZonedDateTime> newDates, boolean dryRun) {
        var exercises = exerciseRepository.findArchiveExerciseById(exerciseId).stream().toList();
        return reopen(exercises, student -> newDates.containsKey(student.id()) ? student.withIndividualDueDate(newDates.get(student.id())) : student, newDates.keySet(), dryRun);
    }

    /**
     * Recheck persisted dates after a save. The nightly job may have published a ZIP after the pre-save check.
     *
     * @param exerciseId       exercise whose dates were saved
     * @param participationIds changed participations, or null for the whole exercise
     */
    public void reopenAfterDateChange(long exerciseId, @Nullable Set<Long> participationIds) {
        reopen(exerciseRepository.findArchiveExerciseById(exerciseId).stream().toList(), UnaryOperator.identity(), participationIds, false);
    }

    private int reopen(List<ArchiveExerciseDTO> exercises, UnaryOperator<ArchiveParticipationDTO> change, @Nullable Set<Long> onlyParticipations, boolean dryRun) {
        var now = ZonedDateTime.now();
        var toReopen = new ArrayList<Path>();
        for (ArchiveExerciseDTO exercise : exercises) {
            Path projectDirectory = localVCBasePath.resolve(exercise.projectKey().toUpperCase(Locale.ROOT)).normalize();
            if (!projectDirectory.startsWith(localVCBasePath) || !Files.isDirectory(projectDirectory)) {
                continue;
            }
            List<Path> archived = archivedRepositories(projectDirectory);
            if (archived.isEmpty()) {
                continue;
            }
            var students = RepositoryArchivePolicy.studentsByRepositoryFolder(participationRepository.findArchiveParticipationsByExerciseId(exercise.id()));
            for (Path repository : archived) {
                var student = students.get(repository.getFileName().toString());
                if (onlyParticipations != null && (student == null || !onlyParticipations.contains(student.id()))) {
                    continue;
                }
                var deadline = RepositoryArchivePolicy.deadline(exercise, student == null ? null : change.apply(student));
                if (!RepositoryArchivePolicy.isEligible(deadline, now, margin)) {
                    toReopen.add(repository);
                }
            }
        }
        if (!dryRun && !toReopen.isEmpty()) {
            reopenAll(toReopen);
        }
        return toReopen.size();
    }

    /** The repositories of a project folder that are archived: their directory is gone and their ZIP is left. */
    private List<Path> archivedRepositories(Path projectDirectory) {
        var archived = new ArrayList<Path>();
        try (var entries = Files.list(projectDirectory)) {
            for (Path entry : entries.toList()) {
                String name = entry.getFileName().toString();
                if (name.endsWith(REPOSITORY_SUFFIX + ".zip")) {
                    Path repository = projectDirectory.resolve(name.substring(0, name.length() - ".zip".length()));
                    if (RepositoryArchive.isArchived(repository)) {
                        archived.add(repository);
                    }
                }
            }
        }
        catch (IOException e) {
            throw new UncheckedIOException("Could not list the repositories in " + projectDirectory, e);
        }
        return archived;
    }

    private void reopenAll(List<Path> repositories) {
        try (var pool = new ForkJoinPool(Math.min(threads, repositories.size()))) {
            pool.submit(() -> repositories.parallelStream().forEach(repository -> {
                try {
                    RepositoryArchive.reopen(repository);
                }
                catch (IOException e) {
                    throw new UncheckedIOException("Could not reopen " + repository, e);
                }
            })).get();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reopening repositories", e);
        }
        catch (ExecutionException e) {
            throw new IllegalStateException("Could not reopen the repositories", e.getCause());
        }
    }
}

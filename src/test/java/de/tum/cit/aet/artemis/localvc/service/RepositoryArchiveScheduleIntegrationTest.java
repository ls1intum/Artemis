package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.localvc.service.RepositoryArchiveScheduleService.archiveDuringWindow;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Set;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.localvc.config.RepositoryArchiveScheduleProperties;
import de.tum.cit.aet.artemis.localvc.domain.RepositoryArchiveCursor.Source;
import de.tum.cit.aet.artemis.localvc.repository.RepositoryArchiveCursorRepository;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

class RepositoryArchiveScheduleIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    @Value("${artemis.version-control.url}")
    private URI baseUri;

    @Autowired
    private RepositoryArchiveCursorRepository inventory;

    @Autowired
    private ProgrammingExerciseUtilService exercises;

    @Autowired
    private ProgrammingExerciseTestRepository exerciseRepository;

    @Autowired
    private AuxiliaryRepositoryRepository auxiliaries;

    @Test
    void publishesEligibleRepositoriesAndResumesFromPersistedWindows(@TempDir Path volume) throws Exception {
        var opening = ZonedDateTime.parse("2026-11-10T02:00:00Z");
        var old = exercises.addCourseWithOneProgrammingExercise(false, "Old", "ARCHOLD");
        var recent = exercises.addCourseWithOneProgrammingExercise(false, "Recent", "ARCHNEW");
        old.setStartDate(opening.minusDays(90));
        old.setEndDate(opening.minusDays(30));
        recent.setStartDate(opening.minusDays(60));
        recent.setEndDate(opening.minusDays(15).plusMinutes(30));
        courseRepository.saveAndFlush(old);
        courseRepository.saveAndFlush(recent);
        var eligible = createTestsRepository(volume, old.getId());
        var deferred = createTestsRepository(volume, recent.getId());
        var settings = new RepositoryArchiveScheduleProperties(false, 1, Duration.ofDays(15), LocalTime.of(2, 0), LocalTime.of(6, 0), ZoneOffset.UTC,
                Set.of(old.getId(), recent.getId()));
        var storage = new LocalVCRepositoryStorageService(volume);
        storage.start();
        try {
            TimeUtil.setClock(Clock.fixed(opening.toInstant(), ZoneOffset.UTC));
            archiveDuringWindow(settings, () -> new RepositoryArchiveScheduleService(inventory, storage, settings, baseUri)).run();
            assertThat(eligible).doesNotExist();
            assertThat(RepositoryArchive.zipPath(eligible)).isRegularFile();
            assertThat(deferred.resolve("HEAD")).isRegularFile();
            assertThat(RepositoryArchive.zipPath(deferred)).doesNotExist();
            assertThat(inventory.findAll()).hasSize(Source.values().length).allSatisfy(cursor -> assertThat(cursor.getCompletedWindow()).isEqualTo(opening.toLocalDate()));

            // A fresh worker must see the completed window, even when another repository becomes eligible within it.
            var worker = new RepositoryArchiveScheduleService(inventory, storage, settings, baseUri);
            var restarted = archiveDuringWindow(settings, () -> worker);
            TimeUtil.setClock(Clock.fixed(opening.plusHours(1).toInstant(), ZoneOffset.UTC));
            restarted.run();
            assertThat(deferred.resolve("HEAD")).isRegularFile();

            // A legacy hostname on another owner can address the same physical repository after the base URL changed.
            var exercise = exerciseRepository.findAllWithCategoriesByCourseId(recent.getId()).getFirst();
            var alias = new AuxiliaryRepository();
            alias.setName("legacy");
            alias.setCheckoutDirectory("legacy");
            alias.setExercise(exercise);
            alias.setRepositoryUri("https://old.example" + URI.create(exercise.getTestRepositoryUri()).getPath());
            auxiliaries.saveAndFlush(alias);
            TimeUtil.setClock(Clock.fixed(opening.plusDays(1).toInstant(), ZoneOffset.UTC));
            restarted.run();
            assertThat(deferred.resolve("HEAD")).isRegularFile();
            assertThat(RepositoryArchive.zipPath(deferred)).doesNotExist();

            auxiliaries.deleteById(alias.getId());
            TimeUtil.setClock(Clock.fixed(opening.plusDays(2).toInstant(), ZoneOffset.UTC));
            restarted.run();
            assertThat(deferred).doesNotExist();
            assertThat(RepositoryArchive.zipPath(deferred)).isRegularFile();
            assertThat(inventory.findAll()).allSatisfy(cursor -> assertThat(cursor.getCompletedWindow()).isEqualTo(opening.plusDays(2).toLocalDate()));
        }
        finally {
            TimeUtil.resetClock();
            storage.stop();
            inventory.deleteAllInBatch();
        }
    }

    @Test
    void anOpenExerciseWithAnotherProjectKeyAndHostKeepsTheSharedRepositoryLive(@TempDir Path volume) throws Exception {
        var now = ZonedDateTime.parse("2026-11-10T03:00:00Z");
        var ended = exercises.addCourseWithOneProgrammingExercise(false, "Ended", "ARCHDONE");
        var open = exercises.addCourseWithOneProgrammingExercise(false, "Open", "ARCHOPEN");
        ended.setStartDate(now.minusMonths(3));
        ended.setEndDate(now.minusMonths(1));
        open.setStartDate(now.minusDays(5));
        open.setEndDate(now.plusMonths(1));
        courseRepository.saveAndFlush(ended);
        courseRepository.saveAndFlush(open);
        var live = createTestsRepository(volume, ended.getId());
        var closedExercise = exerciseRepository.findAllWithCategoriesByCourseId(ended.getId()).getFirst();
        var openExercise = exerciseRepository.findAllWithCategoriesByCourseId(open.getId()).getFirst();
        var legacy = new AuxiliaryRepository();
        legacy.setExercise(openExercise);
        legacy.setName("shared-fixtures");
        legacy.setCheckoutDirectory("fixtures");
        legacy.setRepositoryUri("https://legacy.example" + URI.create(closedExercise.getTestRepositoryUri()).getRawPath());
        auxiliaries.saveAndFlush(legacy);
        var settings = new RepositoryArchiveScheduleProperties(false, 20, Duration.ofDays(15), LocalTime.of(2, 0), LocalTime.of(6, 0), ZoneOffset.UTC, Set.of(ended.getId()));
        var storage = new LocalVCRepositoryStorageService(volume);
        storage.start();
        try {
            TimeUtil.setClock(Clock.fixed(now.toInstant(), ZoneOffset.UTC));
            var scheduler = archiveDuringWindow(settings, () -> new RepositoryArchiveScheduleService(inventory, storage, settings, baseUri));
            scheduler.run();
            assertThat(live.resolve("HEAD")).isRegularFile();
            assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
            auxiliaries.deleteById(legacy.getId());
            TimeUtil.setClock(Clock.fixed(now.plusDays(1).toInstant(), ZoneOffset.UTC));
            scheduler.run();
            assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        }
        finally {
            TimeUtil.resetClock();
            storage.stop();
            inventory.deleteAllInBatch();
        }
    }

    private Path createTestsRepository(Path volume, long courseId) throws Exception {
        var exercise = exerciseRepository.findAllWithCategoriesByCourseId(courseId).getFirst();
        var uri = new LocalVCRepositoryUri(baseUri, exercise.getProjectKey(), exercise.getProjectKey().toLowerCase(Locale.ROOT) + "-tests");
        exercise.setTestRepositoryUri(uri.toString());
        exercise.setBuildAndTestStudentSubmissionsAfterDueDate(null);
        exerciseRepository.saveAndFlush(exercise);
        Path live = uri.getLocalRepositoryPath(volume);
        try (var repository = Git.init().setBare(true).setDirectory(live.toFile()).setInitialBranch("main").call()) {
            assertThat(repository.getRepository().isBare()).isTrue();
        }
        return live;
    }
}

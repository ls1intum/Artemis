package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.tum.cit.aet.artemis.localvc.config.RepositoryArchiveScheduleProperties;
import de.tum.cit.aet.artemis.localvc.repository.RepositoryArchiveCursorRepository;

class RepositoryArchiveProfileTest {

    @TempDir
    Path volume;

    private ApplicationContextRunner node(String... profiles) {
        return new ApplicationContextRunner().withInitializer(context -> {
            context.getEnvironment().setActiveProfiles(profiles);
            context.getBeanFactory().registerSingleton("repositoryArchiveCursorRepository", mock(RepositoryArchiveCursorRepository.class));
        }).withPropertyValues("artemis.version-control.url=https://git.example", "artemis.version-control.local-vcs-repo-path=" + volume)
                .withUserConfiguration(RepositoryArchiveScheduleService.class, LocalVCRepositoryStorageService.class);
    }

    @Test
    void localVcSchedulingNodeConvertsAllCoursesByDefault() {
        node("localvc", "scheduling").run(context -> {
            assertThat(context).hasSingleBean(RepositoryArchiveScheduleService.class);
            var settings = context.getBean(RepositoryArchiveScheduleProperties.class);
            assertThat(settings.dryRun()).isFalse();
            assertThat(settings.courseIds()).isEmpty();
            assertThat(settings.delay()).isEqualTo(Duration.ofDays(15));
            assertThat(settings.pageSize()).isEqualTo(20);
            assertThat(settings.start()).isEqualTo(LocalTime.of(2, 0));
            assertThat(settings.end()).isEqualTo(LocalTime.of(6, 0));
            assertThat(settings.zone()).isEqualTo(ZoneId.of("UTC"));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "core", "localvc", "scheduling", "buildagent" })
    void aSingleProfileCannotStartTheWorker(String profile) {
        node(profile).run(context -> assertThat(context).doesNotHaveBean(RepositoryArchiveScheduleService.class));
    }

    @Test
    void endingOneContextKeepsTheSharedVolumeRegisteredForTheOther() {
        var live = volume.resolve("PROJECT/repo.git");
        node("localvc").run(serving -> {
            assertThat(serving).hasSingleBean(LocalVCRepositoryStorageService.class);
            node("core").run(core -> assertThat(core).hasSingleBean(LocalVCRepositoryStorageService.class));
            assertThat(LocalVCRepositoryStorageService.managed(live)).isTrue();
        });
        assertThat(LocalVCRepositoryStorageService.managed(live)).isFalse();
    }

    @Test
    void pausingTheSchedulerKeepsArchivedRepositoriesReadable() {
        node("localvc", "scheduling").withPropertyValues("artemis.version-control.repository-archive.scheduling-enabled=false").run(context -> {
            assertThat(context).doesNotHaveBean(RepositoryArchiveScheduleService.class);
            var live = volume.resolve("PROJECT/repo.git");
            assertThat(LocalVCRepositoryStorageService.managed(live)).isTrue();
            try (var ignored = Git.init().setBare(true).setDirectory(live.toFile()).call()) {
                // Create a repository on the same volume used by the configured storage service.
            }
            assertThat(RepositoryArchive.archive(live)).isTrue();
            try (var repo = LocalVCRepositoryStorageService.openRead(live)) {
                assertThat(repo.isBare()).isTrue();
            }
            assertThat(live).doesNotExist();
            assertThat(RepositoryArchive.zipPath(live)).exists();
        });
    }
}

package de.tum.cit.aet.artemis.lecture.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.lecture.repository.InteractiveSlidesRepository;

@Isolated("Repoints the process-wide upload root while other tests may read it")
class InteractiveSlidesCleanupSchedulerTest {

    private static final long UNIT_ID = 5;

    private static final String CURRENT = "11111111-1111-1111-1111-111111111111";

    private static final String OLD = "22222222-2222-2222-2222-222222222222";

    private static final String FRESH = "33333333-3333-3333-3333-333333333333";

    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    @TempDir
    Path uploadRoot;

    private Path originalFileUploadPath;

    private InteractiveSlidesRepository repository;

    private InteractiveSlidesCleanupScheduler scheduler;

    @BeforeEach
    void setUp() {
        originalFileUploadPath = FilePathConverter.getFileUploadPath();
        FilePathConverter.setFileUploadPath(uploadRoot);
        repository = mock(InteractiveSlidesRepository.class);
        scheduler = new InteractiveSlidesCleanupScheduler(repository);
    }

    @AfterEach
    void restoreFileUploadPath() {
        if (originalFileUploadPath != null) {
            FilePathConverter.setFileUploadPath(originalFileUploadPath);
        }
    }

    private Path version(long unitId, String version, Instant lastModified) throws IOException {
        Path directory = FilePathConverter.getInteractiveSlidesVersionFileSystemPath(unitId, version);
        FileUtils.writeStringToFile(directory.resolve("index.html").toFile(), "x", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(directory, FileTime.from(lastModified));
        return directory;
    }

    @Test
    void keepsTheCurrentVersionHoweverOldItIs() throws IOException {
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.of(CURRENT));
        Path current = version(UNIT_ID, CURRENT, NOW.minusSeconds(30L * 24 * 3600));

        scheduler.deleteFilesOfSlidesThatNoLongerExist(NOW);

        assertThat(current.resolve("index.html")).exists();
    }

    @Test
    void deletesOldVersionsThatAreNotCurrentAndKeepsFreshOnes() throws IOException {
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.of(CURRENT));
        Path current = version(UNIT_ID, CURRENT, NOW.minusSeconds(3600));
        Path old = version(UNIT_ID, OLD, NOW.minusSeconds(2L * 24 * 3600));
        // An upload that is still being unpacked has no row yet, and its directory is fresh
        Path fresh = version(UNIT_ID, FRESH, NOW.minusSeconds(60));

        scheduler.deleteFilesOfSlidesThatNoLongerExist(NOW);

        assertThat(old).doesNotExist();
        assertThat(current.resolve("index.html")).exists();
        assertThat(fresh.resolve("index.html")).exists();
    }

    @Test
    void deletesEverythingOfAUnitWithoutSlidesOnceItIsOldAndRemovesTheEmptyUnitDirectory() throws IOException {
        // The row went with its lecture, so no version is current
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.empty());
        version(UNIT_ID, OLD, NOW.minusSeconds(2L * 24 * 3600));
        version(UNIT_ID, CURRENT, NOW.minusSeconds(3L * 24 * 3600));

        scheduler.deleteFilesOfSlidesThatNoLongerExist(NOW);

        assertThat(FilePathConverter.getInteractiveSlidesUnitFileSystemPath(UNIT_ID)).doesNotExist();
    }

    @Test
    void leavesAUnitDirectoryWithAFreshVersionInPlace() throws IOException {
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.empty());
        Path fresh = version(UNIT_ID, FRESH, NOW.minusSeconds(60));

        scheduler.deleteFilesOfSlidesThatNoLongerExist(NOW);

        assertThat(fresh.resolve("index.html")).exists();
    }

    @Test
    void ignoresDirectoriesThatAreNotUnits() throws IOException {
        Path foreign = FilePathConverter.getInteractiveSlidesFileSystemPath().resolve("not-a-unit");
        Files.createDirectories(foreign.resolve("old"));
        Files.setLastModifiedTime(foreign.resolve("old"), FileTime.from(NOW.minusSeconds(30L * 24 * 3600)));

        scheduler.deleteFilesOfSlidesThatNoLongerExist(NOW);

        assertThat(foreign.resolve("old")).exists();
    }

    @Test
    void doesNothingWithoutAnyInteractiveSlides() {
        scheduler.deleteFilesOfSlidesThatNoLongerExist(NOW);

        assertThat(FilePathConverter.getInteractiveSlidesFileSystemPath()).doesNotExist();
    }
}

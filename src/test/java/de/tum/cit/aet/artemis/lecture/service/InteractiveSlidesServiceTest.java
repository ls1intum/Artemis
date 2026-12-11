package de.tum.cit.aet.artemis.lecture.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.InteractiveSlides;
import de.tum.cit.aet.artemis.lecture.repository.InteractiveSlidesRepository;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesService.ServedFile;

/**
 * Unit tests for {@link InteractiveSlidesService}: storing a bundle, and above all which files a request may reach.
 */
@Isolated("Repoints the process-wide upload root while other tests may read it")
class InteractiveSlidesServiceTest {

    private static final long UNIT_ID = 42;

    private static final String VERSION = "4b6f0e0c-55f1-4a4e-9a0e-6f7c0f6d2b11";

    private static final String INDEX = "<html><head><script src=\"" + InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER + "assets/app.js\"></script></head></html>";

    @TempDir
    Path uploadRoot;

    private InteractiveSlidesRepository repository;

    private FileService fileService;

    private InteractiveSlidesService service;

    private Path originalFileUploadPath;

    @BeforeEach
    void setUp() {
        originalFileUploadPath = FilePathConverter.getFileUploadPath();
        FilePathConverter.setFileUploadPath(uploadRoot);
        repository = mock(InteractiveSlidesRepository.class);
        fileService = mock(FileService.class);
        service = new InteractiveSlidesService(repository, fileService, new TempFileUtilService(uploadRoot.resolve("images").resolve("temp")));
    }

    @AfterEach
    void restoreFileUploadPath() {
        // The upload root is process-wide, so the deleted temporary directory must not stay behind as the root of later tests.
        if (originalFileUploadPath != null) {
            FilePathConverter.setFileUploadPath(originalFileUploadPath);
        }
    }

    private Path bundleDirectory(String version) {
        return FilePathConverter.getInteractiveSlidesVersionFileSystemPath(UNIT_ID, version);
    }

    private void storedBundle(String version, Map<String, String> files) throws IOException {
        for (var file : files.entrySet()) {
            FileUtils.writeStringToFile(bundleDirectory(version).resolve(file.getKey()).toFile(), file.getValue(), StandardCharsets.UTF_8);
        }
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.of(version));
    }

    private static MockMultipartFile archive(String filename, Map<String, String> files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return new MockMultipartFile("file", filename, "application/zip", bytes.toByteArray());
    }

    private static AttachmentVideoUnit unit() {
        AttachmentVideoUnit unit = new AttachmentVideoUnit();
        unit.setId(UNIT_ID);
        return unit;
    }

    @Test
    void findsTheStartPageForAnEmptyPath() throws IOException {
        storedBundle(VERSION, Map.of("index.html", INDEX, "assets/app.js", "x"));

        for (String requested : new String[] { null, "", "/" }) {
            ServedFile file = service.findFile(UNIT_ID, VERSION, requested).orElseThrow();
            assertThat(file.path()).isEqualTo(bundleDirectory(VERSION).resolve("index.html"));
            assertThat(file.type().rewritesBase()).isTrue();
        }
    }

    @Test
    void findsAFileBelowTheBundleWithItsType() throws IOException {
        storedBundle(VERSION, Map.of("index.html", INDEX, "assets/app.js", "x", "assets/logo.png", "x", "s/deck/slide.json", "{}"));

        ServedFile script = service.findFile(UNIT_ID, VERSION, "assets/app.js").orElseThrow();
        ServedFile image = service.findFile(UNIT_ID, VERSION, "/assets/logo.png").orElseThrow();

        assertThat(script.type().contentType()).startsWith("text/javascript");
        assertThat(script.type().rewritesBase()).isTrue();
        assertThat(image.type().contentType()).isEqualTo("image/png");
        assertThat(image.type().rewritesBase()).isFalse();
        assertThat(service.findFile(UNIT_ID, VERSION, "s/deck/slide.json")).isPresent();
    }

    @Test
    void answersARouteOfTheDeckWithItsStartPageButAMissingFileWithNothing() throws IOException {
        storedBundle(VERSION, Map.of("index.html", INDEX));

        // A deck that is a single page application shows its pages under paths without an extension and has to be reloadable there.
        assertThat(service.findFile(UNIT_ID, VERSION, "s/my-deck/presenter").orElseThrow().path()).isEqualTo(bundleDirectory(VERSION).resolve("index.html"));
        assertThat(service.findFile(UNIT_ID, VERSION, "assets/missing.js")).isEmpty();
        assertThat(service.findFile(UNIT_ID, VERSION, "missing.png")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "../index.html", "assets/../../index.html", "..", "assets/..", "./index.html", "assets/./app.js", "assets//app.js", "assets/", "assets\\app.js",
            "..\\index.html", "assets/app.js\0.png" })
    void doesNotLeaveTheBundleRoot(String requested) throws IOException {
        storedBundle(VERSION, Map.of("index.html", INDEX, "assets/app.js", "x"));
        // A neighbour that must not be reachable: the bundle of another version of the same unit, and a file of the upload root.
        FileUtils.writeStringToFile(uploadRoot.resolve("secret.js").toFile(), "secret", StandardCharsets.UTF_8);

        assertThat(service.findFile(UNIT_ID, VERSION, requested)).isEmpty();
    }

    @Test
    void doesNotServeAFolder() throws IOException {
        storedBundle(VERSION, Map.of("index.html", INDEX, "assets/app.js", "x"));

        // "assets" has no extension, so it is a route of the deck, which the start page answers, never the folder itself.
        ServedFile file = service.findFile(UNIT_ID, VERSION, "assets").orElseThrow();
        assertThat(file.path()).isEqualTo(bundleDirectory(VERSION).resolve("index.html"));
    }

    @Test
    void doesNotFollowALinkOutOfTheBundle() throws IOException {
        storedBundle(VERSION, Map.of("index.html", INDEX));
        Path outside = uploadRoot.resolve("outside.js");
        FileUtils.writeStringToFile(outside.toFile(), "secret", StandardCharsets.UTF_8);
        Files.createSymbolicLink(bundleDirectory(VERSION).resolve("link.js"), outside);

        assertThat(service.findFile(UNIT_ID, VERSION, "link.js")).isEmpty();
    }

    @Test
    void servesOnlyTheCurrentVersion() throws IOException {
        String previous = UUID.randomUUID().toString();
        storedBundle(previous, Map.of("index.html", INDEX));
        storedBundle(VERSION, Map.of("index.html", INDEX));

        // The files of the previous version are still on disk during the grace period, but the links to them are dead at once.
        assertThat(service.findFile(UNIT_ID, previous, "index.html")).isEmpty();
        assertThat(service.findFile(UNIT_ID, VERSION, "index.html")).isPresent();
    }

    @Test
    void servesNothingOnceTheSlidesAreRemoved() throws IOException {
        storedBundle(VERSION, Map.of("index.html", INDEX));
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.empty());

        assertThat(service.findFile(UNIT_ID, VERSION, "index.html")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "..", "../42/" + VERSION, "not-a-version", "4B6F0E0C-55F1-4A4E-9A0E-6F7C0F6D2B11", VERSION + "/../x", VERSION + "\n" })
    void refusesAVersionThatIsNotAnIdentifierWithoutAskingTheDatabase(String version) {
        assertThat(service.findFile(UNIT_ID, version, "index.html")).isEmpty();

        verify(repository, never()).findVersionByAttachmentVideoUnitId(UNIT_ID);
    }

    @Test
    void rewritesThePlaceholderByTheAddressOfTheSlides() {
        byte[] content = ("import(\"" + InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER + "assets/a.js\");new URL(\"" + InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER
                + "b.png\")").getBytes(StandardCharsets.UTF_8);

        byte[] rewritten = InteractiveSlidesService.rewriteBasePath(content, "/api/lecture/public/interactive-slides/token/");

        assertThat(new String(rewritten, StandardCharsets.UTF_8))
                .isEqualTo("import(\"/api/lecture/public/interactive-slides/token/assets/a.js\");new URL(\"/api/lecture/public/interactive-slides/token/b.png\")");
    }

    @Test
    void leavesAFileWithoutPlaceholderAsItIs() {
        byte[] content = "console.log('nothing to do')".getBytes(StandardCharsets.UTF_8);

        assertThat(InteractiveSlidesService.rewriteBasePath(content, "/x/")).isSameAs(content);
    }

    @Test
    void rewritesAFileWithAsManyPlaceholdersAsAnUploadMayHave() {
        byte[] content = InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER.repeat(InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE).getBytes(StandardCharsets.UTF_8);

        byte[] rewritten = InteractiveSlidesService.rewriteBasePath(content, "/x/");

        assertThat(new String(rewritten, StandardCharsets.UTF_8)).isEqualTo("/x/".repeat(InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE));
    }

    @Test
    void leavesAFileWithMorePlaceholdersThanAnUploadMayHaveAsItIs() {
        // Such a file cannot be uploaded. If one is stored anyway, serving it must not multiply its size in memory.
        byte[] content = InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER.repeat(InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE + 1).getBytes(StandardCharsets.UTF_8);

        assertThat(InteractiveSlidesService.rewriteBasePath(content, "/a-long-address-of-the-slides/")).isSameAs(content);
    }

    @Test
    void storesABundleAndRecordsWhatWasUnpacked() throws IOException {
        when(repository.findByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.empty());
        when(repository.save(any(InteractiveSlides.class))).thenAnswer(invocation -> invocation.getArgument(0));

        InteractiveSlides stored = service.store(unit(), archive("deck.zip", Map.of("index.html", INDEX, "s/deck/page.json", "{}")), "/s/deck");

        assertThat(stored.getEntryPath()).isEqualTo("s/deck");
        assertThat(stored.getFileCount()).isEqualTo(2);
        assertThat(stored.getSizeBytes()).isEqualTo(INDEX.length() + 2);
        assertThat(stored.getVersion()).matches("[0-9a-f-]{36}");
        assertThat(bundleDirectory(stored.getVersion()).resolve("index.html")).exists();
        // Nothing was stored before, so nothing is to be deleted.
        verify(fileService, never()).scheduleDirectoryPathForRecursiveDeletion(any(), eq(5L));
    }

    @Test
    void replacingTheSlidesSchedulesTheDeletionOfThePreviousVersion() throws IOException {
        InteractiveSlides existing = new InteractiveSlides();
        existing.setVersion(VERSION);
        when(repository.findByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.of(existing));
        when(repository.save(any(InteractiveSlides.class))).thenAnswer(invocation -> invocation.getArgument(0));

        InteractiveSlides stored = service.store(unit(), archive("deck.zip", Map.of("index.html", INDEX)), null);

        assertThat(stored.getVersion()).isNotEqualTo(VERSION);
        assertThat(stored.getEntryPath()).isNull();
        ArgumentCaptor<Path> deleted = ArgumentCaptor.forClass(Path.class);
        verify(fileService).scheduleDirectoryPathForRecursiveDeletion(deleted.capture(), eq(5L));
        assertThat(deleted.getValue()).isEqualTo(bundleDirectory(VERSION));
    }

    @Test
    void removingTheSlidesDeletesTheRowAndSchedulesTheDeletionOfTheCurrentVersionOnly() {
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.of(VERSION));

        service.remove(UNIT_ID);

        verify(repository).deleteByAttachmentVideoUnitId(UNIT_ID);
        // Slides that are uploaded again right afterwards live in a directory of their own, which the scheduled deletion must not reach
        verify(fileService).scheduleDirectoryPathForRecursiveDeletion(bundleDirectory(VERSION), 5L);
        verify(fileService, never()).scheduleDirectoryPathForRecursiveDeletion(FilePathConverter.getInteractiveSlidesUnitFileSystemPath(UNIT_ID), 5L);
    }

    @Test
    void removingSlidesThatDoNotExistSchedulesNoDeletion() {
        when(repository.findVersionByAttachmentVideoUnitId(UNIT_ID)).thenReturn(Optional.empty());

        service.remove(UNIT_ID);

        verify(fileService, never()).scheduleDirectoryPathForRecursiveDeletion(any(), anyLong());
    }

    @Test
    void removingTheSlidesOfADeletedUnitSchedulesTheDeletionOfAllVersions() {
        service.removeOfDeletedUnit(UNIT_ID);

        verify(repository).deleteByAttachmentVideoUnitId(UNIT_ID);
        verify(fileService).scheduleDirectoryPathForRecursiveDeletion(FilePathConverter.getInteractiveSlidesUnitFileSystemPath(UNIT_ID), 5L);
    }

    @Test
    void anArchiveWhoseFileIsAlsoAFolderIsRefusedAsDuplicate() throws IOException {
        // a.html is a file and the parent folder of a.html/b.html, which cannot both exist
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (String name : new String[] { "index.html", "a.html", "a.html/b.html" }) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write("x".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        MockMultipartFile collision = new MockMultipartFile("file", "deck.zip", "application/zip", bytes.toByteArray());

        assertThatThrownBy(() -> service.store(unit(), collision, null)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("same file twice");
        verify(repository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "deck.pdf", "deck", "deck.zip.exe", "deck.tar.gz" })
    void refusesAnUploadThatIsNotNamedLikeAZipArchive(String filename) throws IOException {
        MockMultipartFile upload = archive(filename, Map.of("index.html", INDEX));

        assertThatThrownBy(() -> service.store(unit(), upload, null)).isInstanceOf(BadRequestAlertException.class)
                .satisfies(thrown -> assertThat(((BadRequestAlertException) thrown).getErrorKey()).isEqualTo("interactiveSlidesZipRequired"));
        verify(repository, never()).save(any());
    }

    @Test
    void refusesAnEmptyUpload() {
        MockMultipartFile empty = new MockMultipartFile("file", "deck.zip", "application/zip", new byte[0]);

        assertThatThrownBy(() -> service.store(unit(), empty, null)).isInstanceOf(BadRequestAlertException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "../index.html", "s/../index.html", "s/deck?x=1", "s/deck#top", "s\\deck", "s//deck", "javascript:alert(1)", "https://example.org/", "s/de ck",
            "s/déck" })
    void refusesAStartPageThatIsNotAPlainPath(String entryPath) throws IOException {
        MockMultipartFile upload = archive("deck.zip", Map.of("index.html", INDEX));

        assertThatThrownBy(() -> service.store(unit(), upload, entryPath))
                .satisfies(thrown -> assertThat(((BadRequestAlertException) thrown).getErrorKey()).isEqualTo("interactiveSlidesInvalidEntryPath"));
        verify(repository, never()).save(any());
    }

    @Test
    void refusesAStartPageFileThatTheBundleDoesNotContain() throws IOException {
        MockMultipartFile upload = archive("deck.zip", Map.of("index.html", INDEX));

        assertThatThrownBy(() -> service.store(unit(), upload, "other.html"))
                .satisfies(thrown -> assertThat(((BadRequestAlertException) thrown).getErrorKey()).isEqualTo("interactiveSlidesEntryPathMissing"));
        verify(repository, never()).save(any());
    }

    @Test
    void aRefusedBundleLeavesNoFilesBehind() throws IOException {
        // The archive has no start page, so the extractor refuses it after it wrote the first file.
        MockMultipartFile upload = archive("deck.zip", Map.of("assets/app.js", "x"));

        assertThatThrownBy(() -> service.store(unit(), upload, null)).isInstanceOf(BadRequestAlertException.class);

        Path unitDirectory = FilePathConverter.getInteractiveSlidesUnitFileSystemPath(UNIT_ID);
        if (Files.exists(unitDirectory)) {
            try (var versions = Files.list(unitDirectory)) {
                assertThat(versions).isEmpty();
            }
        }
        verify(repository, never()).save(any());
    }
}

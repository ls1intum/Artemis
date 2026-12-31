package de.tum.cit.aet.artemis.core.service;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.domain.FileUpload;
import de.tum.cit.aet.artemis.core.domain.FileUploadEntityType;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.repository.FileUploadRepository;
import de.tum.cit.aet.artemis.core.repository.FileUploadRepository.FileUploadRow;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;

@ExtendWith(MockitoExtension.class)
class FileUploadServiceTest {

    @TempDir
    private Path directory;

    @Mock
    private FileUploadRepository fileUploadRepository;

    @Mock
    private FileService fileService;

    private FileUploadService fileUploadService;

    private final MockMultipartFile image = new MockMultipartFile("file", "my image.png", "image/png", "content".getBytes(StandardCharsets.UTF_8));

    @BeforeEach
    void setUp() {
        fileUploadService = new FileUploadService(fileUploadRepository, fileService, new TempFileUtilService(directory), new LocalDataProviderService());
    }

    @Test
    void savesMarkdownFileWithoutAssigningItToOrphanCleanup() {
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(directory);
            String uri = fileUploadService.saveMarkdownFile(image, true).toString();

            assertThat(uri).startsWith(ARTEMIS_FILE_PATH_PREFIX + "markdown/Markdown_").endsWith("_my_image.png");
            assertThat(directory.resolve(Path.of(uri).getFileName())).hasContent("content");
            verifyNoInteractions(fileUploadRepository);
        }
    }

    @Test
    void keepsBothMarkdownFilesUploadedWithTheSameNameInTheSameMillisecond() {
        var instant = ZonedDateTime.parse("2026-11-29T17:30:00Z");
        // The first generated name fills a 255-byte filesystem component.
        String originalName = "a".repeat(218) + ".png";
        var firstImage = new MockMultipartFile("file", originalName, "image/png", "first".getBytes(StandardCharsets.UTF_8));
        var secondImage = new MockMultipartFile("file", originalName, "image/png", "second".getBytes(StandardCharsets.UTF_8));
        try (var locations = mockStatic(FilePathConverter.class); var clock = mockStatic(ZonedDateTime.class, CALLS_REAL_METHODS)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(directory);
            clock.when(() -> ZonedDateTime.now(ZoneId.systemDefault())).thenReturn(instant);

            var first = fileUploadService.saveMarkdownFile(firstImage, true);
            var second = fileUploadService.saveMarkdownFile(secondImage, true);

            Path firstName = Path.of(first.getPath()).getFileName();
            Path secondName = Path.of(second.getPath()).getFileName();
            assertThat(firstName.toString()).isEqualTo("Markdown_2026-11-29T17-30-00-000_" + originalName);
            assertThat(secondName.toString()).matches("Markdown_[A-Za-z0-9]{22}_" + Pattern.quote(originalName));
            assertThat(directory.resolve(firstName)).hasContent("first");
            assertThat(directory.resolve(secondName)).hasContent("second");
        }
    }

    @Test
    void savesConversationFileAndTracksItsPublicUriAndDownloadName() {
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.getMarkdownFilePathForConversation(11, 22)).thenReturn(directory);
            String uri = fileUploadService.saveConversationFile(image, 11, 22).toString();
            String path = uri.substring(ARTEMIS_FILE_PATH_PREFIX.length());

            assertThat(path).startsWith("courses/11/conversations/22/").endsWith("_my_image.png");
            assertThat(directory.resolve(Path.of(uri).getFileName())).hasContent("content");
            verify(fileUploadRepository).save(argThat(upload -> upload.getPath().equals(path) && upload.getFilename().equals("my_image.png")
                    && upload.getEntityType() == FileUploadEntityType.CONVERSATION && upload.getEntityId().equals(22L)));
        }
    }

    @Test
    void longConversationAttachmentKeepsItsDownloadNameAndFitsTheStoredPath() throws IOException {
        String name = "a".repeat(220) + ".pdf";
        var attachment = new MockMultipartFile("file", name, "application/pdf", image.getBytes());
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.getMarkdownFilePathForConversation(11, 22)).thenReturn(directory);
            String path = fileUploadService.saveConversationFile(attachment, 11, 22).toString().substring(ARTEMIS_FILE_PATH_PREFIX.length());

            assertThat(path.length()).isLessThanOrEqualTo(255);
            assertThat(directory.resolve(Path.of(path).getFileName())).hasContent("content");
            verify(fileUploadRepository).save(argThat(upload -> upload.getPath().equals(path) && upload.getFilename().equals(name)));
        }
    }

    @Test
    void removesNewConversationFileIfSavingTheMetadataFails() {
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.getMarkdownFilePathForConversation(11, 22)).thenReturn(directory);
            var failure = new IllegalStateException("Database unavailable");
            when(fileUploadRepository.save(any(FileUpload.class))).thenThrow(failure);

            assertThatThrownBy(() -> fileUploadService.saveConversationFile(image, 11, 22)).isSameAs(failure);
            assertThat(directory).isEmptyDirectory();
        }
    }

    @Test
    void preservesMetadataFailureWhenConversationFileCleanupAlsoFails() {
        var failure = new IllegalStateException("Database unavailable");
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.getMarkdownFilePathForConversation(11, 22)).thenReturn(directory);
            when(fileUploadRepository.save(any(FileUpload.class))).thenAnswer(invocation -> {
                FileUpload upload = invocation.getArgument(0);
                Path path = directory.resolve(Path.of(upload.getPath()).getFileName());
                // A non-empty directory makes the subsequent deletion fail on every file system.
                Files.delete(path);
                Files.createFile(Files.createDirectory(path).resolve("child"));
                throw failure;
            });

            assertThatThrownBy(() -> fileUploadService.saveConversationFile(image, 11, 22)).isSameAs(failure);
            assertThat(failure.getSuppressed()).singleElement().isInstanceOf(DirectoryNotEmptyException.class);
        }
    }

    @Test
    void failedConversationUploadLeavesNoFileOrMetadata() throws IOException {
        MultipartFile interrupted = mock(MultipartFile.class);
        var failure = new IOException("Upload interrupted");
        when(interrupted.getOriginalFilename()).thenReturn(image.getOriginalFilename());
        when(interrupted.getInputStream()).thenThrow(failure);
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.getMarkdownFilePathForConversation(11, 22)).thenReturn(directory);

            assertThatThrownBy(() -> fileUploadService.saveConversationFile(interrupted, 11, 22)).isInstanceOf(InternalServerErrorException.class).hasCause(failure);
            assertThat(directory).isEmptyDirectory();
            verifyNoInteractions(fileUploadRepository);
        }
    }

    @Test
    void conversationUploadRemovesWrittenBytesWhenClosingTheInputFails() throws IOException {
        // A failure in the upload stream must not be mistaken for an existing destination.
        var failure = new FileAlreadyExistsException("multipart staging file");
        var interrupted = mock(MultipartFile.class);
        when(interrupted.getOriginalFilename()).thenReturn(image.getOriginalFilename());
        when(interrupted.getInputStream()).thenReturn(new ByteArrayInputStream(image.getBytes()) {

            @Override
            public void close() throws IOException {
                throw failure;
            }
        });
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.getMarkdownFilePathForConversation(11, 22)).thenReturn(directory);
            assertThatThrownBy(() -> fileUploadService.saveConversationFile(interrupted, 11, 22)).isInstanceOf(InternalServerErrorException.class).hasCause(failure);
            assertThat(directory).isEmptyDirectory();
            verify(interrupted).getInputStream();
            verifyNoInteractions(fileUploadRepository);
        }
    }

    @Test
    void reportsExamImageWriteFailure() throws IOException {
        Path blockedDirectory = directory.resolve("22");
        FileUtils.writeStringToFile(blockedDirectory.toFile(), "existing file", StandardCharsets.UTF_8);
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(FilePathConverter::getStudentImageFilePath).thenReturn(directory);

            assertThatThrownBy(() -> fileUploadService.saveExamUserImage(22, image.getBytes())).isInstanceOf(InternalServerErrorException.class)
                    .hasCauseInstanceOf(IOException.class);
            assertThat(blockedDirectory).hasContent("existing file");
        }
    }

    @Test
    void rejectsUnsupportedMarkdownExtensionBeforeWriting() {
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(directory);
            var file = new MockMultipartFile("file", "notes.txt", "text/plain", new byte[0]);
            assertThatThrownBy(() -> fileUploadService.saveMarkdownFile(file, true)).isInstanceOf(BadRequestAlertException.class);
            assertThat(directory).isEmptyDirectory();
            verifyNoInteractions(fileUploadRepository);
        }
    }

    @Test
    void concurrentArchiveRestoreKeepsItsImageWhenTheOtherUploadFails() throws IOException {
        var instant = ZonedDateTime.parse("2026-11-29T17:30:00Z");
        String filename = "Markdown_2026-11-29T17-30-00-000_diagram.png";
        Path entry = directory.resolve(filename);
        FileUtils.writeStringToFile(entry.toFile(), "archived image", StandardCharsets.UTF_8);
        Path uploads = Files.createDirectory(directory.resolve("uploads"));
        MultipartFile interrupted = mock(MultipartFile.class);
        when(interrupted.getOriginalFilename()).thenReturn("diagram.png");
        when(interrupted.getInputStream()).thenAnswer(_ -> {
            // Interleave the archive import with the first upload before its stream finishes.
            fileUploadService.restoreMarkdownFile(entry);
            throw new IOException("Upload interrupted");
        });
        try (var locations = mockStatic(FilePathConverter.class); var clock = mockStatic(ZonedDateTime.class, CALLS_REAL_METHODS)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(uploads);
            clock.when(() -> ZonedDateTime.now(ZoneId.systemDefault())).thenReturn(instant);

            assertThatThrownBy(() -> fileUploadService.saveMarkdownFile(interrupted, true)).isInstanceOf(InternalServerErrorException.class);
            assertThat(uploads.resolve(filename)).hasContent("archived image");
            try (var files = Files.list(uploads)) {
                assertThat(files).containsExactly(uploads.resolve(filename));
            }
        }
    }

    @Test
    void markdownUploadPicksANewNameWhenAnArchivePublishesItsTargetWhileItIsStaging() throws IOException {
        var instant = ZonedDateTime.parse("2026-11-29T17:30:00Z");
        String filename = "Markdown_2026-11-29T17-30-00-000_diagram.png";
        Path entry = directory.resolve(filename);
        FileUtils.writeStringToFile(entry.toFile(), "archived image", StandardCharsets.UTF_8);
        Path uploads = Files.createDirectory(directory.resolve("uploads"));
        MultipartFile pending = mock(MultipartFile.class);
        when(pending.getOriginalFilename()).thenReturn("diagram.png");
        when(pending.getInputStream()).thenAnswer(_ -> {
            fileUploadService.restoreMarkdownFile(entry);
            return image.getInputStream();
        });
        try (var locations = mockStatic(FilePathConverter.class); var clock = mockStatic(ZonedDateTime.class, CALLS_REAL_METHODS)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(uploads);
            clock.when(() -> ZonedDateTime.now(ZoneId.systemDefault())).thenReturn(instant);

            var uploaded = fileUploadService.saveMarkdownFile(pending, true);
            assertThat(uploads.resolve(Path.of(uploaded.getPath()).getFileName())).hasContent("content");
            assertThat(uploads.resolve(filename)).hasContent("archived image");
        }
    }

    @Test
    void submissionPathMustFitItsDatabaseColumnBeforeTheFileIsWritten() throws IOException {
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.buildFileUploadSubmissionPath(11L, 22L)).thenReturn(directory);
            String prefix = "file-upload-exercises/11/submissions/22/";
            String name = "a".repeat(255 - prefix.length() - 4) + ".pdf";
            var accepted = new MockMultipartFile("file", name, "application/pdf", image.getBytes());
            var rejected = new MockMultipartFile("file", "a" + name, "application/pdf", image.getBytes());

            assertThat(fileUploadService.saveSubmissionFile(accepted, 11, 22, false)).isEqualTo(prefix + name);
            assertThatThrownBy(() -> fileUploadService.saveSubmissionFile(rejected, 11, 22, true)).isInstanceOf(BadRequestAlertException.class);
            try (var files = Files.list(directory)) {
                assertThat(files).containsExactly(directory.resolve(name));
            }
        }
    }

    @Test
    void ignoresDirectoryEntriesWhenRestoringMarkdownAssets() throws IOException {
        Path entry = Files.createDirectory(directory.resolve("diagram.png"));
        Path uploads = Files.createDirectory(directory.resolve("uploads"));
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(uploads);

            fileUploadService.restoreMarkdownFile(entry);
            assertThat(uploads).isEmptyDirectory();
        }
    }

    @Test
    void reportsRestoreFailureWhenTheMarkdownDirectoryIsAFile() throws IOException {
        Path entry = directory.resolve("diagram.png");
        FileUtils.writeStringToFile(entry.toFile(), "archived image", StandardCharsets.UTF_8);
        Path blockedDirectory = directory.resolve("uploads");
        FileUtils.writeStringToFile(blockedDirectory.toFile(), "existing file", StandardCharsets.UTF_8);
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(blockedDirectory);

            assertThatThrownBy(() -> fileUploadService.restoreMarkdownFile(entry)).isInstanceOf(FileAlreadyExistsException.class);
            assertThat(blockedDirectory).hasContent("existing file");
        }
    }

    @Test
    void rejectsADanglingRestoreDestinationAndPreservesAReadableLinkedAsset() throws IOException {
        Path entry = directory.resolve("diagram.png");
        FileUtils.writeStringToFile(entry.toFile(), "archived image", StandardCharsets.UTF_8);
        Path uploads = Files.createDirectory(directory.resolve("uploads"));
        Path referent = directory.resolve("original.png");
        Path link = uploads.resolve("diagram.png");
        try {
            Files.createSymbolicLink(link, referent);
        }
        catch (UnsupportedOperationException | IOException e) {
            abort("Cannot create a symbolic link on this filesystem: " + e.getMessage());
        }
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(FilePathConverter::getMarkdownFilePath).thenReturn(uploads);

            assertThatThrownBy(() -> fileUploadService.restoreMarkdownFile(entry)).isInstanceOf(FileAlreadyExistsException.class);
            assertThat(Files.readSymbolicLink(link)).isEqualTo(referent);
            assertThat(referent).doesNotExist();

            FileUtils.writeStringToFile(referent.toFile(), "linked image", StandardCharsets.UTF_8);
            fileUploadService.restoreMarkdownFile(entry);
            assertThat(Files.readSymbolicLink(link)).isEqualTo(referent);
            assertThat(referent).hasContent("linked image");
        }
    }

    @Test
    void rejectsSubmissionWithoutAFilename() {
        var unnamed = mock(MultipartFile.class);
        assertThatThrownBy(() -> fileUploadService.saveSubmissionFile(unnamed, 11, 22, false)).isInstanceOf(IOException.class).hasMessage("Missing submission filename");
        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void interruptedSubmissionReplacementKeepsThePreviousFile() throws Exception {
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.buildFileUploadSubmissionPath(11L, 22L)).thenReturn(directory);
            String path = fileUploadService.saveSubmissionFile(image, 11, 22, false);
            Path previous = directory.resolve(Path.of(path).getFileName());

            MultipartFile interrupted = mock(MultipartFile.class);
            when(interrupted.getOriginalFilename()).thenReturn(image.getOriginalFilename());
            when(interrupted.getInputStream()).thenThrow(new IOException("Upload interrupted"));
            assertThatThrownBy(() -> fileUploadService.saveSubmissionFile(interrupted, 11, 22, true)).isInstanceOf(IOException.class);

            assertThat(previous).hasContent("content");
            try (var files = Files.list(directory)) {
                assertThat(files).containsExactly(previous);
            }
            verifyNoInteractions(fileService);
        }
    }

    @Test
    void looksUpOriginalDownloadNameAcrossUriPrefixes() {
        String path = "courses/11/conversations/22/upload.pdf";
        var legacy = new FileUploadRow(1L, "/api/files/" + path, "original.pdf", 22L, FileUploadEntityType.CONVERSATION);
        when(fileUploadRepository.findConversationUpload(22L, List.of(path, ARTEMIS_FILE_PATH_PREFIX + path, "/api/files/" + path))).thenReturn(Optional.of(legacy));
        assertThat(fileUploadService.conversationDownloadName(11, 22, "upload.pdf")).contains("original.pdf");
        assertThat(fileUploadService.conversationDownloadName(11, 22, "untracked.pdf")).isEmpty();
    }

    @Test
    void retriesUnsuccessfulDeletionAndDiscardsMetadataForAlreadyMissingFiles() throws IOException {
        var retry = new FileUploadRow(1L, "courses/11/conversations/22/upload.pdf", "file.pdf", 22L, FileUploadEntityType.CONVERSATION);
        var missing = new FileUploadRow(2L, "courses/11/conversations/22/missing.pdf", "file.pdf", 22L, FileUploadEntityType.CONVERSATION);
        // A non-empty directory at the file location makes deletion fail on every supported OS.
        Path child = Files.createFile(Files.createDirectory(directory.resolve("upload.pdf")).resolve("child"));
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.getMarkdownFilePathForConversation(11L, 22L)).thenReturn(directory);

            fileUploadService.deleteFileUploads(List.of(retry, missing));
            verify(fileUploadRepository).deleteAllByIdInBatch(List.of(2L));
            assertThat(child).exists();

            Files.delete(child);
            fileUploadService.deleteFileUploads(List.of(retry));
            verify(fileUploadRepository).deleteAllByIdInBatch(List.of(1L));
        }
    }

    @Test
    void discardsOrphanedMetadataWithAnInvalidUri() {
        var upload = new FileUploadRow(1L, "/invalid/path", "file.pdf", 22L, FileUploadEntityType.CONVERSATION);
        fileUploadService.deleteFileUploads(List.of(upload));
        verify(fileUploadRepository).deleteAllByIdInBatch(List.of(1L));
    }
}

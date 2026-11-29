package de.tum.cit.aet.artemis.core.service;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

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
import de.tum.cit.aet.artemis.core.repository.FileUploadRepository;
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
        fileUploadService = new FileUploadService(fileUploadRepository, fileService, new TempFileUtilService(directory));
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
        FileUpload legacy = new FileUpload("/api/files/" + path, "original.pdf", 22L, FileUploadEntityType.CONVERSATION);
        when(fileUploadRepository.findFirstByPathInOrderByIdDesc(List.of(path, ARTEMIS_FILE_PATH_PREFIX + path, "/api/files/" + path))).thenReturn(Optional.of(legacy));
        assertThat(fileUploadService.conversationDownloadName(11, 22, "upload.pdf")).contains("original.pdf");
        assertThat(fileUploadService.conversationDownloadName(11, 22, "untracked.pdf")).isEmpty();
    }

    @Test
    void retriesUnsuccessfulDeletionAndDiscardsMetadataForAlreadyMissingFiles() throws IOException {
        var retry = new FileUpload("courses/11/conversations/22/upload.pdf", "file.pdf", 22L, FileUploadEntityType.CONVERSATION);
        retry.setId(1L);
        var missing = new FileUpload("courses/11/conversations/22/missing.pdf", "file.pdf", 22L, FileUploadEntityType.CONVERSATION);
        missing.setId(2L);
        // A non-empty directory at the file location makes deletion fail on every supported OS.
        Path child = Files.createFile(directory.resolve("child"));
        try (var locations = mockStatic(FilePathConverter.class)) {
            locations.when(() -> FilePathConverter.conversationFilePath(retry.getPath())).thenReturn(directory);
            locations.when(() -> FilePathConverter.conversationFilePath(missing.getPath())).thenReturn(directory.resolve("missing.pdf"));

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
        var upload = new FileUpload("/invalid/path", "file.pdf", 22L, FileUploadEntityType.CONVERSATION);
        upload.setId(1L);
        fileUploadService.deleteFileUploads(List.of(upload));
        verify(fileUploadRepository).deleteAllByIdInBatch(List.of(1L));
    }
}

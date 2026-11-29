package de.tum.cit.aet.artemis.core.service.file;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Gatherers;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.FilePathType;
import de.tum.cit.aet.artemis.core.domain.FileUpload;
import de.tum.cit.aet.artemis.core.domain.FileUploadEntityType;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.repository.FileUploadRepository;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FilePathConverter.ConversationFile;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.core.util.PublicFileUrl;

@Lazy
@Service
@Profile(PROFILE_CORE)
public class FileUploadService {

    private static final Logger log = LoggerFactory.getLogger(FileUploadService.class);

    private final FileUploadRepository fileUploadRepository;

    private final FileService fileService;

    private final TempFileUtilService tempFileUtilService;

    public FileUploadService(FileUploadRepository fileUploadRepository, FileService fileService, TempFileUtilService tempFileUtilService) {
        this.fileUploadRepository = fileUploadRepository;
        this.fileService = fileService;
        this.tempFileUtilService = tempFileUtilService;
    }

    /**
     * Stores a course icon after determining its image type from the uploaded bytes.
     *
     * @param file the uploaded PNG or JPEG icon
     * @return the stored filename for the course
     */
    public String saveCourseIcon(MultipartFile file) {
        return FileUtil.saveImageFile(file, FilePathConverter.getCourseIconFilePath(), FilePathType.COURSE_ICON).getFileName().toString();
    }

    /**
     * Schedules the previous icon for removal after a course icon is replaced or cleared.
     *
     * @param filename the stored course icon filename
     */
    public void scheduleCourseIconDeletion(String filename) {
        fileService.schedulePathForDeletion(new FileSystemLocation.CourseIcon(filename).path(), 0);
    }

    /**
     * Stores a profile picture after determining its image type from the uploaded bytes.
     *
     * @param file the uploaded PNG or JPEG picture
     * @return the stored filename for the user
     */
    public String saveProfilePicture(MultipartFile file) {
        return FileUtil.saveImageFile(file, FilePathConverter.getProfilePictureFilePath(), FilePathType.PROFILE_PICTURE).getFileName().toString();
    }

    /**
     * Stores the signature collected for an exam participant.
     *
     * @param file the signature file
     * @return the stored filename for the exam user
     */
    public String saveExamUserSignature(MultipartFile file) {
        return FileUtil.saveFile(file, FilePathConverter.getExamUserSignatureFilePath(), FilePathType.EXAM_USER_SIGNATURE, false).getFileName().toString();
    }

    /**
     * Stores the identification photo extracted from an uploaded exam participant list directly in the registration's directory.
     *
     * @param examUserId the exam registration that owns the image
     * @param pngData    the PNG encoded by the exam PDF image extractor
     * @return the stored filename for the exam user
     */
    public String saveExamUserImage(long examUserId, byte[] pngData) {
        String filename = FileUtil.generateFilename(FileUtil.generateTargetFilenameBase(FilePathType.EXAM_USER_IMAGE), "student_image.png", true);
        Path target = new FileSystemLocation.ExamUserImage(examUserId, filename).path();
        try {
            tempFileUtilService.replaceFileAtomically(FilePathConverter.getStudentImageFilePath(), target, pngData);
        }
        catch (IOException e) {
            throw new InternalServerErrorException("Could not store the exam user's image", e);
        }
        return filename;
    }

    /**
     * Stores the primary attachment of a lecture unit and returns the filename for the attachment row.
     *
     * @param unitId       the attachment video unit that owns the file
     * @param file         the lecture material
     * @param keepFilename whether the generated name includes the uploaded name
     * @return the stored filename for the attachment
     */
    public String saveLectureUnitAttachment(long unitId, MultipartFile file, boolean keepFilename) {
        Path directory = FilePathConverter.getAttachmentVideoUnitFileSystemPath().resolve(String.valueOf(unitId));
        return FileUtil.saveFile(file, directory, FilePathType.ATTACHMENT_UNIT, keepFilename).getFileName().toString();
    }

    /**
     * Writes a student PDF under a fresh name so that the attachment can publish it after checking its version.
     *
     * @param unitId  the attachment video unit that owns the student version
     * @param pdfData the validated or regenerated student PDF
     * @return the filename ready to be published
     * @throws IOException if the new PDF cannot be installed
     */
    public String saveStudentVersion(long unitId, byte[] pdfData) throws IOException {
        String filename = FileUtil.generateFilename(FileUtil.generateTargetFilenameBase(FilePathType.STUDENT_VERSION_SLIDES), "student_version.pdf", false);
        Path target = new FileSystemLocation.StudentVersionSlides(unitId, filename).path();
        tempFileUtilService.replaceFileAtomically(FilePathConverter.getAttachmentVideoUnitFileSystemPath(), target, pdfData);
        return filename;
    }

    /**
     * Stores a background image of a drag-and-drop question.
     *
     * @param file the uploaded background
     * @return the stored filename for the question
     * @throws IOException if the image cannot be written
     */
    public String saveQuizBackground(MultipartFile file) throws IOException {
        return saveQuizImage(file, FilePathConverter.getDragAndDropBackgroundFilePath());
    }

    /**
     * Stores the image of a drag item in a quiz.
     *
     * @param file the uploaded picture
     * @return the stored filename for the drag item
     * @throws IOException if the image cannot be written
     */
    public String saveQuizDragItemImage(MultipartFile file) throws IOException {
        return saveQuizImage(file, FilePathConverter.getDragItemFilePath());
    }

    private String saveQuizImage(MultipartFile file, Path directory) throws IOException {
        String originalFilename = FileUtil.checkAndSanitizeFilename(file.getOriginalFilename());
        return writeNamedUpload(file, originalFilename, directory, "dnd_image_", true).getFileName().toString();
    }

    /**
     * Stages a lecture PDF for splitting and returns its lecture-scoped token.
     *
     * @param lectureId            the lecture whose editor uploaded the document
     * @param file                 the uploaded lecture document
     * @param minutesUntilDeletion the lifetime of the staged document
     * @return the token used to read the file in subsequent processing requests
     * @throws IOException if the document cannot be written
     */
    public String saveTemporaryLectureFile(long lectureId, MultipartFile file, int minutesUntilDeletion) throws IOException {
        String originalFilename = FileUtil.checkAndSanitizeFilename(file.getOriginalFilename());
        String filename = FileUtil.generateFilename("", originalFilename, false);
        Path path = getTemporaryLectureFilePath(lectureId, filename);
        writeNewUpload(file, path);
        fileService.schedulePathForDeletion(path, minutesUntilDeletion);
        return filename;
    }

    /**
     * Resolves a temporary PDF token within the lecture that staged it.
     *
     * @param lectureId the lecture whose editor uploaded the document
     * @param filename  the token returned by {@link #saveTemporaryLectureFile}
     * @return the local path of the staged document
     */
    public Path getTemporaryLectureFilePath(long lectureId, String filename) {
        String scopedFilename = "Temp_" + lectureId + "_" + FileUtil.sanitizeFilename(filename);
        return FileUtil.resolveWithinDirectoryElseThrow(FilePathConverter.getTempFilePath(), scopedFilename);
    }

    /**
     * Reads a staged PDF for slide processing within its owning lecture.
     *
     * @param lectureId the lecture that staged the file
     * @param filename  the token returned by the upload
     * @return the uploaded PDF bytes
     * @throws IOException if the file cannot be read
     */
    public byte[] readTemporaryLecturePdf(long lectureId, String filename) throws IOException {
        Path path = getTemporaryLectureFilePath(lectureId, filename);
        if (!Files.exists(path)) {
            throw new EntityNotFoundException("attachmentVideoUnit", path.toString());
        }
        if (!path.toString().endsWith(".pdf")) {
            throw new BadRequestAlertException("The file must be a pdf", "attachmentVideoUnit", "wrongFileType");
        }
        return fileService.getFileForPath(path);
    }

    /**
     * Stores an exercise submission under its student-facing filename. Verify the bytes before replacing a previously submitted file with the same name.
     *
     * @param file          the uploaded file, validated against the exercise's file pattern by the caller
     * @param exerciseId    the exercise that owns the submission
     * @param submissionId  the submission that owns the file
     * @param replacingFile whether this submission already owned a file
     * @return the relative path stored on the submission and served to the client
     * @throws IOException if the file could not be verified or stored
     */
    public String saveSubmissionFile(MultipartFile file, long exerciseId, long submissionId, boolean replacingFile) throws IOException {
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null) {
            throw new IOException("Missing submission filename");
        }
        // Some Windows clients include the local directory in the submitted filename.
        String filename = FileUtil.sanitizeFilename(originalFilename.substring(originalFilename.lastIndexOf('\\') + 1));
        if (filename.length() < 5) {
            filename = "file" + filename;
        }
        String clientPath = new PublicFileUrl.FileUploadSubmission(exerciseId, submissionId, filename).clientPath();
        Path target = new FileSystemLocation.FileUploadSubmission(exerciseId, submissionId, filename).path();
        Path submissionDirectory = FilePathConverter.buildFileUploadSubmissionPath(exerciseId, submissionId);
        Path staged = tempFileUtilService.createTempFile(submissionDirectory, ".submission-", ".tmp");
        try {
            var digest = DigestUtils.getSha256Digest();
            try (var input = new DigestInputStream(file.getInputStream(), digest)) {
                FileUtils.copyToFile(input, staged.toFile());
            }
            try (var stored = Files.newInputStream(staged)) {
                if (!MessageDigest.isEqual(digest.digest(), DigestUtils.sha256(stored))) {
                    throw new IOException("Could not verify the stored submission file " + filename);
                }
            }
            tempFileUtilService.moveReplacing(staged, target);
            // Returning to a previously used name can find cached bytes even after the old file was removed.
            if (replacingFile) {
                fileService.evictCacheForPath(target);
            }
        }
        finally {
            Files.deleteIfExists(staged);
        }
        return clientPath;
    }

    /**
     * Saves a markdown upload for a course editor or an administrator.
     *
     * @param file         the multipart upload
     * @param keepFilename whether to retain the sanitized original name in the URL
     * @return the URI clients use to retrieve the file
     */
    public URI saveMarkdownFile(MultipartFile file, boolean keepFilename) {
        String originalName = FileUtil.checkAndSanitizeFilename(file.getOriginalFilename());
        Path path = writeMarkdownFile(file, originalName, FilePathConverter.getMarkdownFilePath(), "Markdown_", keepFilename);
        return URI.create(ARTEMIS_FILE_PATH_PREFIX + "markdown/" + path.getFileName());
    }

    /**
     * Restores a Markdown asset extracted from an exercise archive. The problem statement references its archived filename.
     *
     * @param source the extracted archive entry
     * @throws IOException if the asset cannot be copied
     */
    public void restoreMarkdownFile(Path source) throws IOException {
        String filename = source.getFileName().toString();
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            log.warn("Skipping non-regular Markdown asset {}", filename);
            return;
        }
        try {
            FileUtil.validateExtension(filename, true);
        }
        catch (BadRequestAlertException e) {
            log.warn("Skipping Markdown asset {} with an unsupported extension", filename);
            return;
        }

        Path target = FileUtil.resolveWithinDirectoryElseThrow(FilePathConverter.getMarkdownFilePath(), filename);
        try (var input = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
            FileUtil.writeNewFileElseThrow(input, target);
        }
        catch (FileAlreadyExistsException e) {
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw e;
            }
            // Another exercise can already reference this name, including one imported concurrently.
        }
    }

    /**
     * Stores and tracks a conversation attachment under its public URI.
     *
     * @param file           the multipart upload
     * @param courseId       the course owning the conversation
     * @param conversationId the conversation owning the file
     * @return the URI clients use to retrieve the file
     */
    public URI saveConversationFile(MultipartFile file, long courseId, long conversationId) {
        String originalName = FileUtil.checkAndSanitizeFilename(file.getOriginalFilename());
        Path path = writeMarkdownFile(file, originalName, FilePathConverter.getMarkdownFilePathForConversation(courseId, conversationId), "", true);
        String publicPath = new ConversationFile(courseId, conversationId, path.getFileName().toString()).publicPath();
        try {
            fileUploadRepository.save(new FileUpload(publicPath, originalName, conversationId, FileUploadEntityType.CONVERSATION));
        }
        catch (RuntimeException failure) {
            try {
                Files.deleteIfExists(path);
            }
            catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        return URI.create(ARTEMIS_FILE_PATH_PREFIX + publicPath);
    }

    private static Path writeMarkdownFile(MultipartFile file, String originalName, Path directory, String prefix, boolean keepFilename) {
        FileUtil.validateExtension(originalName, true);
        try {
            return writeNamedUpload(file, originalName, directory, prefix, keepFilename);
        }
        catch (IOException e) {
            throw new InternalServerErrorException("Could not create file", e);
        }
    }

    private static Path writeNamedUpload(MultipartFile file, String originalName, Path directory, String prefix, boolean keepFilename) throws IOException {
        String filename = FileUtil.generateFilename(prefix, originalName, keepFilename);
        Path target = FileUtil.resolveWithinDirectoryElseThrow(directory, filename);
        try {
            writeNewUpload(file, target);
        }
        catch (FileAlreadyExistsException collision) {
            // Two uploads retaining the same name can arrive in the same millisecond.
            String uniqueFilename = FileUtil.generateFilename(prefix + UUID.randomUUID() + "_", originalName, keepFilename);
            target = FileUtil.resolveWithinDirectoryElseThrow(directory, uniqueFilename);
            writeNewUpload(file, target);
        }
        return target;
    }

    private static void writeNewUpload(MultipartFile file, Path target) throws IOException {
        try (var input = file.getInputStream()) {
            FileUtil.writeNewFileElseThrow(input, target);
        }
    }

    /**
     * Looks up the sanitized original download name. Rows predating the relative URI used either of the two previous API prefixes.
     *
     * @param courseId       the course owning the conversation
     * @param conversationId the conversation owning the file
     * @param filename       the stored filename from the request
     * @return the original filename, when upload metadata is available
     */
    public Optional<String> conversationDownloadName(long courseId, long conversationId, String filename) {
        return findConversationUpload(new ConversationFile(courseId, conversationId, filename)).map(FileUpload::getFilename);
    }

    private Optional<FileUpload> findConversationUpload(ConversationFile file) {
        return fileUploadRepository.findConversationUpload(file.conversationId(), file.storedUris());
    }

    /**
     * Deletes orphaned files before removing their metadata. A failed file deletion can be retried by the next cleanup run.
     *
     * @param fileUploads the orphaned uploads
     */
    public void deleteFileUploads(List<FileUpload> fileUploads) {
        List<Long> completed = new ArrayList<>();
        for (var upload : fileUploads) {
            try {
                var file = ConversationFile.ofStoredUri(upload.getPath(), upload.getEntityId());
                boolean unassigned = upload.getEntityId() == null || upload.getEntityType() == null;
                // Older rows can name the same file under different API prefixes. Expiring an unassigned row only retires its metadata if a conversation still owns the file.
                if (!unassigned || findConversationUpload(file).filter(owner -> owner.getEntityId() != null && owner.getEntityType() != null).isEmpty()) {
                    Files.deleteIfExists(file.path());
                }
            }
            catch (IOException e) {
                log.warn("Could not delete orphaned upload {}, keeping its metadata for retry", upload.getId(), e);
                continue;
            }
            catch (IllegalArgumentException e) {
                log.warn("Discarding orphaned metadata for invalid upload URI {}", upload.getPath(), e);
            }
            completed.add(upload.getId());
        }
        completed.stream().gather(Gatherers.windowFixed(500)).forEach(fileUploadRepository::deleteAllByIdInBatch);
    }
}

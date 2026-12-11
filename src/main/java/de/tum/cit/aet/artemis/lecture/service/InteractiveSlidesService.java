package de.tum.cit.aet.artemis.lecture.service;

import static de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER;
import static de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesBundleExtractor.ENTITY_NAME;
import static de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesBundleExtractor.START_PAGE;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.InteractiveSlides;
import de.tum.cit.aet.artemis.lecture.repository.InteractiveSlidesRepository;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesBundleExtractor.ExtractionResult;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesFileTypes.FileType;

/**
 * Stores the interactive HTML slides of attachment video units and finds the files of a stored bundle again.
 * <p>
 * Every upload is unpacked into a directory of its own, named by a new random version. The database row then points at the new version, and the directory of the previous
 * version is removed a few minutes later, so that a browser that is still loading files of the previous version is not cut off. Anything that went wrong before the row was
 * written leaves no directory behind.
 */
@Lazy
@Service
@Conditional(LectureEnabled.class)
public class InteractiveSlidesService {

    private static final Logger log = LoggerFactory.getLogger(InteractiveSlidesService.class);

    /**
     * How long the previous version of a bundle is kept after it was replaced or removed.
     */
    private static final long GRACE_PERIOD_MINUTES = 5;

    /**
     * Files that are rewritten when they are served are read into memory, so a larger file is served as it is.
     */
    public static final long MAX_REWRITTEN_FILE_BYTES = 16L * 1024 * 1024;

    /**
     * How often a file may contain the base path placeholder. The address that replaces it is many times longer, so without this limit a file full of placeholders would
     * grow to hundreds of megabytes in memory each time it is served. The limit lets a file name every file of the largest bundle once.
     */
    public static final int MAX_BASE_PLACEHOLDERS_PER_FILE = 5_000;

    private static final int MAX_ENTRY_PATH_LENGTH = 200;

    // Possessive quantifiers: a segment cannot contain a slash, so nothing is given back, and the engine matches the path without recursion.
    private static final Pattern ENTRY_PATH = Pattern.compile("[A-Za-z0-9._~\\-]++(?:/[A-Za-z0-9._~\\-]++)*+");

    private static final Pattern VERSION = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final InteractiveSlidesRepository interactiveSlidesRepository;

    private final FileService fileService;

    private final TempFileUtilService tempFileUtilService;

    public InteractiveSlidesService(InteractiveSlidesRepository interactiveSlidesRepository, FileService fileService, TempFileUtilService tempFileUtilService) {
        this.interactiveSlidesRepository = interactiveSlidesRepository;
        this.fileService = fileService;
        this.tempFileUtilService = tempFileUtilService;
    }

    /**
     * A file of a bundle that is to be served.
     *
     * @param path the file on disk
     * @param type how the file is served
     */
    public record ServedFile(Path path, FileType type) {
    }

    /**
     * @param attachmentVideoUnitId the unit
     * @return the interactive slides of the unit, or empty if it has none
     */
    public Optional<InteractiveSlides> find(long attachmentVideoUnitId) {
        return interactiveSlidesRepository.findByAttachmentVideoUnitId(attachmentVideoUnitId);
    }

    /**
     * Stores an uploaded bundle as the interactive slides of a unit. Slides the unit had before are replaced.
     *
     * @param unit      the unit the slides belong to
     * @param archive   the uploaded zip archive
     * @param entryPath the page that is opened first, relative to the bundle root, or null for the start page of the bundle
     * @return the stored slides
     * @throws BadRequestAlertException if the upload is not an acceptable bundle
     */
    public InteractiveSlides store(AttachmentVideoUnit unit, MultipartFile archive, @Nullable String entryPath) {
        String checkedEntryPath = checkedEntryPath(entryPath);
        String filename = archive.getOriginalFilename();
        if (archive.isEmpty() || filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            throw new BadRequestAlertException("The slides have to be uploaded as a zip archive", ENTITY_NAME, "interactiveSlidesZipRequired");
        }

        String version = UUID.randomUUID().toString();
        Path bundleDirectory = FilePathConverter.getInteractiveSlidesVersionFileSystemPath(unit.getId(), version);
        Path temporaryArchive = null;
        try {
            temporaryArchive = tempFileUtilService.createTempFile("interactive-slides-", ".zip");
            archive.transferTo(temporaryArchive);

            Files.createDirectories(bundleDirectory);
            ExtractionResult extracted = InteractiveSlidesBundleExtractor.extract(temporaryArchive, bundleDirectory);
            checkEntryPathExists(bundleDirectory, checkedEntryPath);

            InteractiveSlides slides = interactiveSlidesRepository.findByAttachmentVideoUnitId(unit.getId()).orElseGet(InteractiveSlides::new);
            String previousVersion = slides.getVersion();
            slides.setAttachmentVideoUnit(unit);
            slides.setVersion(version);
            slides.setEntryPath(checkedEntryPath);
            slides.setSizeBytes(extracted.totalBytes());
            slides.setFileCount(extracted.fileCount());
            slides.setUploadedDate(ZonedDateTime.now());
            InteractiveSlides saved = interactiveSlidesRepository.save(slides);

            if (previousVersion != null) {
                fileService.scheduleDirectoryPathForRecursiveDeletion(FilePathConverter.getInteractiveSlidesVersionFileSystemPath(unit.getId(), previousVersion),
                        GRACE_PERIOD_MINUTES);
            }
            return saved;
        }
        catch (IOException e) {
            deleteQuietly(bundleDirectory);
            // The message of the exception names paths of the server, so it is logged and not sent to the user
            log.error("The interactive slides of the attachment video unit {} could not be stored", unit.getId(), e);
            throw new InternalServerErrorException("The interactive slides could not be stored");
        }
        catch (RuntimeException e) {
            deleteQuietly(bundleDirectory);
            throw e;
        }
        finally {
            deleteQuietly(temporaryArchive);
        }
    }

    /**
     * Removes the interactive slides of a unit that stays, if it has any. The files of the current version are deleted after a short period, so that a browser that is
     * loading them is not cut off. Only that version is scheduled: slides that are uploaded again right afterwards get a directory of their own, which has to survive.
     *
     * @param attachmentVideoUnitId the unit
     */
    public void remove(long attachmentVideoUnitId) {
        Optional<String> version = interactiveSlidesRepository.findVersionByAttachmentVideoUnitId(attachmentVideoUnitId);
        interactiveSlidesRepository.deleteByAttachmentVideoUnitId(attachmentVideoUnitId);
        version.ifPresent(current -> fileService
                .scheduleDirectoryPathForRecursiveDeletion(FilePathConverter.getInteractiveSlidesVersionFileSystemPath(attachmentVideoUnitId, current), GRACE_PERIOD_MINUTES));
    }

    /**
     * Removes the interactive slides of a unit that is deleted, together with the files of all versions. As nothing can be uploaded for the unit again, its whole directory is
     * deleted after a short period.
     *
     * @param attachmentVideoUnitId the unit
     */
    public void removeOfDeletedUnit(long attachmentVideoUnitId) {
        interactiveSlidesRepository.deleteByAttachmentVideoUnitId(attachmentVideoUnitId);
        fileService.scheduleDirectoryPathForRecursiveDeletion(FilePathConverter.getInteractiveSlidesUnitFileSystemPath(attachmentVideoUnitId), GRACE_PERIOD_MINUTES);
    }

    /**
     * Finds the file of a stored bundle that a request asks for, if the version it names is still the current one.
     * <p>
     * A request that names no file asks for the start page. A request for a path without an extension that matches no file is answered with the start page too, because a
     * deck that is a single page application shows its own pages under such paths and has to be reloadable there. A request for a missing file with an extension is not.
     *
     * @param attachmentVideoUnitId the unit
     * @param version               the version of the bundle
     * @param requestedPath         the path below the bundle root, as the request names it
     * @return the file and how to serve it, or empty if there is no such file
     */
    public Optional<ServedFile> findFile(long attachmentVideoUnitId, String version, @Nullable String requestedPath) {
        // The token names a version, but only the current one is served: replacing or removing the slides ends every link to them at once, not when the old files are deleted
        if (!VERSION.matcher(version).matches() || !interactiveSlidesRepository.findVersionByAttachmentVideoUnitId(attachmentVideoUnitId).filter(version::equals).isPresent()) {
            return Optional.empty();
        }
        String relativePath = plainRelativePath(requestedPath);
        if (relativePath == null) {
            return Optional.empty();
        }
        Path root = FilePathConverter.getInteractiveSlidesVersionFileSystemPath(attachmentVideoUnitId, version).toAbsolutePath().normalize();
        Path candidate = root.resolve(relativePath.isEmpty() ? START_PAGE : relativePath).normalize();
        if (!candidate.startsWith(root)) {
            return Optional.empty();
        }
        if (isStoredFile(candidate)) {
            return InteractiveSlidesFileTypes.of(candidate.getFileName().toString()).map(type -> new ServedFile(candidate, type));
        }
        if (InteractiveSlidesFileTypes.extensionOf(relativePath).isEmpty()) {
            Path startPage = root.resolve(START_PAGE);
            if (isStoredFile(startPage)) {
                return InteractiveSlidesFileTypes.of(START_PAGE).map(type -> new ServedFile(startPage, type));
            }
        }
        return Optional.empty();
    }

    /**
     * Replaces the base path placeholder of a file by the address the slides run at. A file with more placeholders than an upload may have is returned as it is, so that
     * the result stays small whatever the stored file contains.
     *
     * @param content  the content of a file that can contain the placeholder
     * @param basePath the address the slides run at, with a leading and a trailing slash
     * @return the content with the address in place of the placeholder
     */
    public static byte[] rewriteBasePath(byte[] content, String basePath) {
        String text = new String(content, StandardCharsets.UTF_8);
        int placeholders = 0;
        for (int index = text.indexOf(BASE_PLACEHOLDER); index >= 0; index = text.indexOf(BASE_PLACEHOLDER, index + BASE_PLACEHOLDER.length())) {
            placeholders++;
            if (placeholders > MAX_BASE_PLACEHOLDERS_PER_FILE) {
                return content;
            }
        }
        if (placeholders == 0) {
            return content;
        }
        return text.replace(BASE_PLACEHOLDER, basePath).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Checks the page that the slides open first: it has to be plain, and the bundle has to contain it, either as a file or as a path of its single page application.
     */
    @Nullable
    private static String checkedEntryPath(@Nullable String entryPath) {
        if (entryPath == null || entryPath.isBlank()) {
            return null;
        }
        String trimmed = entryPath.strip();
        String withoutLeadingSlash = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
        if (withoutLeadingSlash.length() > MAX_ENTRY_PATH_LENGTH || !ENTRY_PATH.matcher(withoutLeadingSlash).matches() || withoutLeadingSlash.contains("..")) {
            throw new BadRequestAlertException("The start page is not a plain path", ENTITY_NAME, "interactiveSlidesInvalidEntryPath", Map.of());
        }
        return withoutLeadingSlash;
    }

    private static void checkEntryPathExists(Path bundleDirectory, @Nullable String entryPath) {
        if (entryPath == null || InteractiveSlidesFileTypes.extensionOf(entryPath).isEmpty()) {
            // A path without an extension is a page of the deck itself, which a bundle without a router answers with its start page
            return;
        }
        if (!Files.isRegularFile(bundleDirectory.resolve(entryPath))) {
            throw new BadRequestAlertException("The start page is not part of the bundle", ENTITY_NAME, "interactiveSlidesEntryPathMissing", Map.of("path", entryPath));
        }
    }

    /**
     * The path of a request below the bundle root without leading slash, empty for the root itself, or null if the path is not plain.
     */
    @Nullable
    private static String plainRelativePath(@Nullable String requestedPath) {
        if (requestedPath == null) {
            return "";
        }
        String path = requestedPath.startsWith("/") ? requestedPath.substring(1) : requestedPath;
        if (path.isEmpty()) {
            return "";
        }
        if (path.indexOf('\\') >= 0 || path.indexOf('\0') >= 0) {
            return null;
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                // A trailing slash names a folder, which a bundle never serves
                return null;
            }
        }
        return path;
    }

    private static boolean isStoredFile(Path path) {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
    }

    private static void deleteQuietly(@Nullable Path path) {
        if (path == null) {
            return;
        }
        try {
            if (Files.isDirectory(path)) {
                FileUtils.deleteDirectory(path.toFile());
            }
            else {
                Files.deleteIfExists(path);
            }
        }
        catch (IOException e) {
            log.warn("Could not delete {} after a failed upload of interactive slides: {}", path, e.getMessage());
        }
    }
}

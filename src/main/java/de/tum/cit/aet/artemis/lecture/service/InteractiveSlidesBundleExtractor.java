package de.tum.cit.aet.artemis.lecture.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;

/**
 * Checks an uploaded interactive slide bundle and unpacks it.
 * <p>
 * The bundle comes from a lecturer, but the files in it are run by every student in a browser, so nothing in the archive is trusted to be what it claims:
 * <ul>
 * <li>An entry is only written below the target directory, and only if its path is plain: no {@code ..}, no absolute path, no backslash, no unusual character. Entries that
 * are hidden files or the leftovers of an archiver ({@code __MACOSX}) are skipped.</li>
 * <li>The number of files, the size of each file and the total size are counted while unpacking, not read from the archive, because the archive can claim any size. This
 * bounds what a small archive that expands enormously can do.</li>
 * <li>Only kinds of files that a slide deck needs are accepted, see {@link InteractiveSlidesFileTypes}.</li>
 * <li>A bundle needs an {@code index.html} in its root. If the whole archive sits in one folder, as it does when someone compresses the build folder, that folder is
 * removed from the paths.</li>
 * <li>The start page may not reference files by a path from the root of the server ({@code src="/assets/app.js"}). Such a deck cannot work below the address it is served
 * at and would instead request files from Artemis itself. The build has to use the base path {@value #BASE_PLACEHOLDER}, which is replaced by the address of the slides when
 * the files are served.</li>
 * </ul>
 */
final class InteractiveSlidesBundleExtractor {

    static final String ENTITY_NAME = "interactiveSlides";

    /**
     * What a deck is built with as its base path, and what is replaced by the address of the slides when a file is served.
     */
    static final String BASE_PLACEHOLDER = "/__artemis_deck__/";

    static final String START_PAGE = "index.html";

    static final int MAX_FILES = 5_000;

    static final long MAX_FILE_BYTES = 150L * 1024 * 1024;

    static final long MAX_TOTAL_BYTES = 400L * 1024 * 1024;

    private static final int MAX_DEPTH = 12;

    private static final int MAX_SEGMENT_LENGTH = 120;

    /**
     * A path segment of a file. Letters and digits of any script, and the punctuation that file names of build tools and of ordinary pictures contain.
     */
    private static final Pattern SEGMENT = Pattern.compile("[\\p{L}\\p{N}._\\-~+@()\\[\\] ]+");

    /**
     * An attribute of the start page, quoted or not, that references a file from the root of the server instead of from the base path.
     */
    private static final Pattern ROOT_ABSOLUTE_URL = Pattern.compile("\\b(?:src|href)\\s*=\\s*[\"']?/(?!/|" + Pattern.quote(BASE_PLACEHOLDER.substring(1)) + ")",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("\\p{Cntrl}");

    private InteractiveSlidesBundleExtractor() {
    }

    /**
     * What was unpacked.
     *
     * @param totalBytes the size of all unpacked files
     * @param fileCount  the number of unpacked files
     */
    record ExtractionResult(long totalBytes, int fileCount) {
    }

    /**
     * Checks the archive and unpacks it into the target directory. If this fails, files may have been written already, so the caller removes the directory.
     *
     * @param archive         the uploaded archive
     * @param targetDirectory the directory to unpack into, which exists and is empty
     * @return what was unpacked
     * @throws IOException if the file system fails
     */
    static ExtractionResult extract(Path archive, Path targetDirectory) throws IOException {
        Path root = targetDirectory.toAbsolutePath().normalize();
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            List<ZipEntry> files = collectFiles(zip);
            String prefix = commonRootFolder(files);
            long totalBytes = 0;
            int fileCount = 0;
            for (ZipEntry entry : files) {
                if (!entry.getName().startsWith(prefix)) {
                    // Only a skipped file, such as .DS_Store in the root, can lie outside the folder that holds the deck
                    continue;
                }
                String relativePath = checkedRelativePath(entry.getName().substring(prefix.length()));
                if (relativePath == null) {
                    continue;
                }
                totalBytes += unpack(zip, entry, root, relativePath, totalBytes);
                fileCount++;
            }
            checkStartPage(root);
            return new ExtractionResult(totalBytes, fileCount);
        }
        catch (ZipException | IllegalArgumentException e) {
            // The JDK reports a malformed archive, such as an entry name that is not valid UTF-8, with one of these
            throw badRequest("The file is not a valid zip archive", "interactiveSlidesInvalidArchive", Map.of());
        }
    }

    private static List<ZipEntry> collectFiles(ZipFile zip) {
        if (zip.size() > 20 * MAX_FILES) {
            throw badRequest("The archive has too many entries", "interactiveSlidesTooManyFiles", Map.of("limit", MAX_FILES));
        }
        List<ZipEntry> files = new ArrayList<>();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory() || isArchiverLeftover(entry.getName())) {
                continue;
            }
            files.add(entry);
            if (files.size() > MAX_FILES) {
                throw badRequest("The archive has too many files", "interactiveSlidesTooManyFiles", Map.of("limit", MAX_FILES));
            }
        }
        return files;
    }

    private static boolean isHidden(String name) {
        return Arrays.stream(name.split("/")).anyMatch(segment -> segment.startsWith("."));
    }

    private static boolean isArchiverLeftover(String name) {
        return name.startsWith("__MACOSX/") || name.contains("/__MACOSX/");
    }

    /**
     * The folder that holds the whole archive, with a trailing slash, or the empty string. It is only a folder to strip if the start page is not in the root already.
     */
    private static String commonRootFolder(List<ZipEntry> files) {
        // Files that are skipped, such as .DS_Store in the root, do not belong to the deck and must not keep its folder from being found
        List<ZipEntry> kept = files.stream().filter(entry -> !isHidden(entry.getName())).toList();
        boolean startPageInRoot = kept.stream().anyMatch(entry -> START_PAGE.equals(entry.getName()));
        if (startPageInRoot || kept.isEmpty()) {
            return "";
        }
        String first = kept.getFirst().getName();
        int slash = first.indexOf('/');
        if (slash <= 0) {
            return "";
        }
        String prefix = first.substring(0, slash + 1);
        return kept.stream().allMatch(entry -> entry.getName().startsWith(prefix)) ? prefix : "";
    }

    /**
     * The path of a file in the bundle, or null if the file is skipped.
     *
     * @throws BadRequestAlertException if the path is not plain or the kind of the file is not accepted
     */
    private static String checkedRelativePath(String name) {
        if (name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.indexOf('\0') >= 0) {
            throw badRequest("The archive contains an invalid path", "interactiveSlidesInvalidPath", Map.of("path", printable(name)));
        }
        String[] segments = name.split("/", -1);
        if (segments.length > MAX_DEPTH) {
            throw badRequest("The archive contains a path that is nested too deeply", "interactiveSlidesInvalidPath", Map.of("path", printable(name)));
        }
        boolean hidden = false;
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment) || segment.length() > MAX_SEGMENT_LENGTH || !SEGMENT.matcher(segment).matches()) {
                throw badRequest("The archive contains an invalid path", "interactiveSlidesInvalidPath", Map.of("path", printable(name)));
            }
            hidden |= segment.startsWith(".");
        }
        if (hidden) {
            return null;
        }
        if (InteractiveSlidesFileTypes.of(name).isEmpty()) {
            throw badRequest("The archive contains a file of an unsupported type", "interactiveSlidesUnsupportedFileType", Map.of("path", printable(name)));
        }
        return name;
    }

    /**
     * Writes one entry, counting what is actually written.
     *
     * @return the number of bytes written
     */
    private static long unpack(ZipFile zip, ZipEntry entry, Path root, String relativePath, long totalSoFar) throws IOException {
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root)) {
            throw badRequest("The archive contains an invalid path", "interactiveSlidesInvalidPath", Map.of("path", printable(relativePath)));
        }
        try {
            Files.createDirectories(target.getParent());
        }
        catch (FileAlreadyExistsException e) {
            // A file of the archive is also used as a folder by another entry, as in a.html and a.html/b.html
            throw badRequest("The archive contains the same file twice", "interactiveSlidesDuplicateFile", Map.of("path", printable(relativePath)));
        }
        long written = 0;
        // A page, script, stylesheet or JSON file is read into memory to replace the base path when it is served, so it has a smaller limit than any other file
        boolean rewritten = InteractiveSlidesFileTypes.of(relativePath).map(InteractiveSlidesFileTypes.FileType::rewritesBase).orElse(false);
        long fileLimit = rewritten ? InteractiveSlidesService.MAX_REWRITTEN_FILE_BYTES : MAX_FILE_BYTES;
        PlaceholderCounter placeholders = new PlaceholderCounter();
        try (InputStream in = zip.getInputStream(entry); OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                written += read;
                if (written > fileLimit) {
                    String errorKey = rewritten ? "interactiveSlidesTextFileTooLarge" : "interactiveSlidesFileTooLarge";
                    throw badRequest("The archive contains a file that is too large", errorKey,
                            Map.of("path", printable(relativePath), "limitMegabytes", fileLimit / (1024 * 1024)));
                }
                if (totalSoFar + written > MAX_TOTAL_BYTES) {
                    throw badRequest("The archive is too large when unpacked", "interactiveSlidesTooLargeUnpacked", Map.of("limitMegabytes", MAX_TOTAL_BYTES / (1024 * 1024)));
                }
                if (rewritten && placeholders.count(buffer, read) > InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE) {
                    throw badRequest("The archive contains a file that uses the base path too often", "interactiveSlidesTooManyBasePaths",
                            Map.of("path", printable(relativePath), "limit", InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE));
                }
                out.write(buffer, 0, read);
            }
        }
        catch (FileAlreadyExistsException e) {
            throw badRequest("The archive contains the same file twice", "interactiveSlidesDuplicateFile", Map.of("path", printable(relativePath)));
        }
        return written;
    }

    /**
     * Counts the base path placeholders of a file that is read piece by piece, the way {@link String#replace} finds them when the file is served. A placeholder that is
     * split between two pieces is counted as well.
     */
    private static final class PlaceholderCounter {

        private static final byte[] PLACEHOLDER = BASE_PLACEHOLDER.getBytes(StandardCharsets.UTF_8);

        private int matched;

        private int found;

        /**
         * @return the number of placeholders in everything counted so far
         */
        int count(byte[] buffer, int length) {
            for (int i = 0; i < length; i++) {
                if (buffer[i] == PLACEHOLDER[matched]) {
                    matched++;
                    if (matched == PLACEHOLDER.length) {
                        found++;
                        matched = 0;
                    }
                }
                else {
                    // The placeholder contains its first character only at its start and at its end, so no other part of it can begin a new match
                    matched = buffer[i] == PLACEHOLDER[0] ? 1 : 0;
                }
            }
            return found;
        }
    }

    private static void checkStartPage(Path root) throws IOException {
        Path startPage = root.resolve(START_PAGE);
        if (!Files.isRegularFile(startPage)) {
            throw badRequest("The archive has no index.html in its root", "interactiveSlidesMissingStartPage", Map.of());
        }
        // The whole page is checked, a reference behind a limit would be accepted and then load a file of Artemis itself. A page is never larger than a file that is
        // rewritten when it is served, see unpack.
        String html = new String(Files.readAllBytes(startPage), StandardCharsets.UTF_8);
        if (ROOT_ABSOLUTE_URL.matcher(html).find()) {
            throw badRequest("The start page loads files by an absolute path, build the slides with the base path " + BASE_PLACEHOLDER, "interactiveSlidesRootAbsoluteUrls",
                    Map.of("basePath", BASE_PLACEHOLDER));
        }
    }

    /**
     * Keeps the path in a message short and free of control characters, because it comes from the archive.
     */
    private static String printable(String path) {
        String cleaned = CONTROL_CHARACTERS.matcher(path).replaceAll("?");
        return cleaned.length() > 100 ? cleaned.substring(0, 100) + "..." : cleaned;
    }

    private static BadRequestAlertException badRequest(String message, String errorKey, Map<String, Object> parameters) {
        return new BadRequestAlertException(message, ENTITY_NAME, errorKey, parameters);
    }
}

package de.tum.cit.aet.artemis.lecture.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesBundleExtractor.ExtractionResult;

/**
 * Unit tests for {@link InteractiveSlidesBundleExtractor}. The archive comes from a lecturer and its files run in the browsers of all students, so most of these tests
 * are hostile archives.
 */
class InteractiveSlidesBundleExtractorTest {

    private static final String INDEX = "<!doctype html><html><head><script type=\"module\" src=\"" + InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER
            + "assets/app.js\"></script></head><body></body></html>";

    @TempDir
    Path temp;

    private Path target;

    @BeforeEach
    void setUp() throws IOException {
        target = Files.createDirectory(temp.resolve("target"));
    }

    private Path zip(Map<String, byte[]> entries) throws IOException {
        Path archive = temp.resolve("bundle-" + System.nanoTime() + ".zip");
        try (OutputStream out = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return archive;
    }

    private static Map<String, byte[]> files(String... pathsAndContents) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (int i = 0; i < pathsAndContents.length; i += 2) {
            files.put(pathsAndContents[i], pathsAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return files;
    }

    private static String errorKey(Throwable thrown) {
        assertThat(thrown).isInstanceOf(BadRequestAlertException.class);
        return ((BadRequestAlertException) thrown).getErrorKey();
    }

    private long countFiles() throws IOException {
        try (Stream<Path> paths = Files.walk(target)) {
            return paths.filter(Files::isRegularFile).count();
        }
    }

    @Test
    void unpacksAWellFormedBundle() throws IOException {
        Path archive = zip(files("index.html", INDEX, "assets/app.js", "console.log(1)", "assets/style.css", "body{}", "s/deck/slide.json", "{}"));

        ExtractionResult result = InteractiveSlidesBundleExtractor.extract(archive, target);

        assertThat(result.fileCount()).isEqualTo(4);
        assertThat(result.totalBytes()).isEqualTo(INDEX.length() + "console.log(1)".length() + "body{}".length() + 2);
        assertThat(target.resolve("index.html")).exists();
        assertThat(target.resolve("assets/app.js")).hasContent("console.log(1)");
        assertThat(target.resolve("s/deck/slide.json")).exists();
    }

    @Test
    void stripsTheFolderThatHoldsTheWholeArchive() throws IOException {
        // This is what compressing the build folder produces.
        Path archive = zip(files("dist/index.html", INDEX, "dist/assets/app.js", "console.log(1)"));

        InteractiveSlidesBundleExtractor.extract(archive, target);

        assertThat(target.resolve("index.html")).exists();
        assertThat(target.resolve("assets/app.js")).exists();
        assertThat(target.resolve("dist")).doesNotExist();
    }

    @Test
    void stripsTheFolderThatHoldsTheWholeArchiveDespiteMetadataFilesInTheRoot() throws IOException {
        Path archive = zip(files("dist/index.html", INDEX, "dist/assets/app.js", "console.log(1)", ".DS_Store", "binary", "__MACOSX/dist/._index.html", "x"));

        InteractiveSlidesBundleExtractor.extract(archive, target);

        assertThat(target.resolve("index.html")).exists();
        assertThat(target.resolve("assets/app.js")).exists();
    }

    @Test
    void doesNotStripAFolderWhenTheStartPageIsInTheRoot() throws IOException {
        Path archive = zip(files("index.html", INDEX, "assets/app.js", "x"));

        InteractiveSlidesBundleExtractor.extract(archive, target);

        assertThat(target.resolve("assets/app.js")).exists();
    }

    @Test
    void skipsHiddenFilesAndTheLeftoversOfArchivers() throws IOException {
        Path archive = zip(files("index.html", INDEX, ".DS_Store", "binary", "assets/.hidden/secret.js", "x", "__MACOSX/._index.html", "x", "assets/__MACOSX/a.js", "x"));

        ExtractionResult result = InteractiveSlidesBundleExtractor.extract(archive, target);

        assertThat(result.fileCount()).isEqualTo(1);
        assertThat(countFiles()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = { "../evil.js", "assets/../../evil.js", "/etc/passwd.js", "assets/..\\..\\evil.js", "a//b.js", "assets/./app.js", "assets/ev\u0001il.js",
            "assets/<x>.js", "assets/a:b.js", "assets/a;b.js", "assets/a%2eb.js" })
    void refusesPathsThatAreNotPlain(String name) throws IOException {
        Path archive = zip(files("index.html", INDEX, name, "evil"));

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesInvalidPath"));

        assertThat(temp.resolve("evil.js")).doesNotExist();
        assertThat(temp.getParent().resolve("evil.js")).doesNotExist();
    }

    @Test
    void refusesAPathThatIsNestedTooDeeply() throws IOException {
        String deep = "a/b/c/d/e/f/g/h/i/j/k/l/m/n.js";
        Path archive = zip(files("index.html", INDEX, deep, "x"));

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesInvalidPath"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "assets/run.exe", "assets/page.php", "assets/shell.sh", "assets/app.wasm", "assets/data.xml", "assets/noextension", "assets/archive.zip",
            "assets/a.html.exe" })
    void refusesFilesOfATypeThatIsNotServed(String name) throws IOException {
        Path archive = zip(files("index.html", INDEX, name, "x"));

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesUnsupportedFileType"));
    }

    @Test
    void refusesAnArchiveWithoutAStartPageInItsRoot() throws IOException {
        Path archive = zip(files("assets/app.js", "x", "other/index.html", INDEX));

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesMissingStartPage"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "<script src=\"/assets/app.js\"></script>", "<link href='/assets/style.css' rel='stylesheet'>", "<SCRIPT SRC = \"/app.js\"></SCRIPT>",
            "<script src=/assets/app.js></script>", "<link rel=stylesheet href=/style.css>" })
    void refusesAStartPageThatLoadsFilesFromTheRootOfTheServer(String html) throws IOException {
        Path archive = zip(files("index.html", html));

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesRootAbsoluteUrls"));
    }

    @Test
    void refusesARootReferenceFarIntoTheStartPage() throws IOException {
        // The reference follows three megabytes of other content, a check of only the beginning of the page would miss it
        String html = "<!doctype html><html><head>" + " ".repeat(3 * 1024 * 1024) + "<script src=\"/assets/app.js\"></script></head></html>";
        Path archive = zip(files("index.html", html));

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesRootAbsoluteUrls"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "<script src=\"assets/app.js\"></script>", "<script src=\"./assets/app.js\"></script>", "<script src=\"//cdn.example/x.js\"></script>",
            "<a href=\"https://example.org/\">x</a>", "<script src=\"/__artemis_deck__/assets/app.js\"></script>" })
    void acceptsAStartPageWithRelativePlaceholderOrExternalUrls(String html) throws IOException {
        Path archive = zip(files("index.html", html));

        assertThat(InteractiveSlidesBundleExtractor.extract(archive, target).fileCount()).isEqualTo(1);
    }

    @Test
    void refusesTheSameFileTwice() throws IOException {
        // The writer of the JDK refuses a duplicate name, so the second name is changed in the finished archive, in its local header and in its directory entry.
        Path archive = zip(files("index.html", INDEX, "index.htmX", "<html></html>"));
        byte[] bytes = Files.readAllBytes(archive);
        byte[] original = "index.htmX".getBytes(StandardCharsets.UTF_8);
        byte[] duplicate = "index.html".getBytes(StandardCharsets.UTF_8);
        int replaced = 0;
        for (int i = 0; i <= bytes.length - original.length; i++) {
            if (Arrays.equals(Arrays.copyOfRange(bytes, i, i + original.length), original)) {
                System.arraycopy(duplicate, 0, bytes, i, duplicate.length);
                replaced++;
            }
        }
        assertThat(replaced).isEqualTo(2);
        FileUtils.writeByteArrayToFile(archive.toFile(), bytes);

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesDuplicateFile"));
    }

    @Test
    void refusesAnArchiveWithTooManyFiles() throws IOException {
        Map<String, byte[]> many = new LinkedHashMap<>(files("index.html", INDEX));
        for (int i = 0; i <= InteractiveSlidesBundleExtractor.MAX_FILES; i++) {
            many.put("assets/f" + i + ".js", new byte[0]);
        }
        Path archive = zip(many);

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesTooManyFiles"));
    }

    @Test
    void countsWhatIsWrittenNotWhatTheArchiveClaims() throws IOException {
        // A highly compressible file is tiny in the archive and enormous when unpacked.
        Path archive = temp.resolve("bomb.zip");
        try (OutputStream out = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("index.html"));
            zip.write(INDEX.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("assets/huge.mp4"));
            byte[] zeros = new byte[1024 * 1024];
            for (long written = 0; written <= InteractiveSlidesBundleExtractor.MAX_FILE_BYTES; written += zeros.length) {
                zip.write(zeros);
            }
            zip.closeEntry();
        }
        assertThat(Files.size(archive)).isLessThan(1024 * 1024);

        // The file limit names the limit of a file, not the 400 MB of the whole archive
        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target)).satisfies(thrown -> {
            assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesFileTooLarge");
            assertThat(((BadRequestAlertException) thrown).getBody().getProperties()).containsEntry("params", Map.of("path", "assets/huge.mp4", "limitMegabytes", 150L));
        });
    }

    @Test
    void refusesAPageOrScriptThatIsTooLargeToHaveItsBasePathReplaced() throws IOException {
        Path archive = temp.resolve("large-script.zip");
        try (OutputStream out = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("index.html"));
            zip.write(INDEX.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("assets/app.js"));
            byte[] spaces = new byte[1024 * 1024];
            Arrays.fill(spaces, (byte) ' ');
            for (long written = 0; written <= InteractiveSlidesService.MAX_REWRITTEN_FILE_BYTES; written += spaces.length) {
                zip.write(spaces);
            }
            zip.closeEntry();
        }

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target)).satisfies(thrown -> {
            assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesTextFileTooLarge");
            assertThat(((BadRequestAlertException) thrown).getBody().getProperties()).containsEntry("params", Map.of("path", "assets/app.js", "limitMegabytes", 16L));
        });
    }

    @Test
    void refusesAScriptWithMoreBasePathsThanCanBeReplaced() throws IOException {
        // Each placeholder becomes an address of a few hundred characters when the file is served, so a file full of them would use far more memory than its size
        String script = (InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER + "a.js\n").repeat(InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE + 1);
        Path archive = zip(files("index.html", INDEX, "assets/app.js", script));

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(archive, target)).satisfies(thrown -> {
            assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesTooManyBasePaths");
            assertThat(((BadRequestAlertException) thrown).getBody().getProperties()).containsEntry("params",
                    Map.of("path", "assets/app.js", "limit", InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE));
        });
    }

    @Test
    void acceptsAScriptWithAsManyBasePathsAsCanBeReplaced() throws IOException {
        // The script is longer than the pieces it is read in, so placeholders are split between two pieces. A doubled slash before a placeholder must not hide it.
        String script = ("/" + InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER + "assets/a-long-file-name.js\n").repeat(InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE);
        assertThat(script.length()).isGreaterThan(2 * 64 * 1024);
        Path archive = zip(files("index.html", INDEX, "assets/app.js", script));

        assertThat(InteractiveSlidesBundleExtractor.extract(archive, target).fileCount()).isEqualTo(2);
    }

    @Test
    void doesNotLimitBasePathsInAFileThatIsServedAsItIs() throws IOException {
        String text = InteractiveSlidesBundleExtractor.BASE_PLACEHOLDER.repeat(InteractiveSlidesService.MAX_BASE_PLACEHOLDERS_PER_FILE + 1);
        Path archive = zip(files("index.html", INDEX, "assets/notes.txt", text));

        assertThat(InteractiveSlidesBundleExtractor.extract(archive, target).fileCount()).isEqualTo(2);
    }

    @Test
    void refusesAFileThatIsNotAZipArchive() throws IOException {
        Path notAZip = temp.resolve("deck.zip");
        FileUtils.writeStringToFile(notAZip.toFile(), "this is not an archive", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(notAZip, target))
                .satisfies(thrown -> assertThat(errorKey(thrown)).isEqualTo("interactiveSlidesInvalidArchive"));
    }

    @Test
    void refusesAnEmptyArchive() throws IOException {
        Path empty = zip(Map.of());

        assertThatThrownBy(() -> InteractiveSlidesBundleExtractor.extract(empty, target)).isInstanceOf(BadRequestAlertException.class);
    }
}

package de.tum.cit.aet.artemis.admin.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.admin.dto.UpdateExerciseStatementStylesheetDTO;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;

class ExerciseStatementStylesheetServiceTest {

    @TempDir
    private Path runDirectory;

    private final LocalDataProviderService provider = new LocalDataProviderService();

    private ExerciseStatementStylesheetService service;

    private Path stylesheet;

    @BeforeEach
    void setUp() {
        service = new ExerciseStatementStylesheetService(runDirectory, provider);
        stylesheet = runDirectory.resolve("public/exercise-statement.css");
    }

    @Test
    void createsDeploymentFileOnFirstSaveAndCanClearIt() throws IOException {
        var initial = service.getStylesheet();
        assertThat(initial.css()).isEmpty();
        assertThat(initial.writable()).isTrue();
        assertThat(stylesheet.getParent()).doesNotExist();

        String css = "/* München */\n.hint { color: green; }\n";
        var saved = service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO(css, initial.revision()));
        assertThat(Files.readString(stylesheet)).isEqualTo(css);
        assertThat(saved.revision()).isNotEqualTo(initial.revision());
        assertThat(service.getStylesheet()).isEqualTo(saved);

        service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("", saved.revision()));
        assertThat(Files.size(stylesheet)).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void failedWriteRestoresThePreviousDeployment(boolean existing) throws IOException {
        if (existing) {
            FileUtils.writeStringToFile(stylesheet.toFile(), "/* deployed */", UTF_8);
        }
        var initial = service.getStylesheet();
        try (var channels = mockStatic(Channels.class)) {
            channels.when(() -> Channels.newInputStream(any(ReadableByteChannel.class))).thenCallRealMethod();
            channels.when(() -> Channels.newOutputStream(any(WritableByteChannel.class)))
                    .thenAnswer(invocation -> new FilterOutputStream((OutputStream) invocation.callRealMethod()) {

                        private boolean interrupted;

                        @Override
                        public void write(byte[] bytes, int offset, int length) throws IOException {
                            if (!interrupted) {
                                interrupted = true;
                                out.write(bytes, offset, 1);
                                throw new IOException("Simulated partial write");
                            }
                            out.write(bytes, offset, length);
                        }
                    });
            assertThatExceptionOfType(ResponseStatusException.class)
                    .isThrownBy(() -> service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("replacement", initial.revision())))
                    .extracting(ResponseStatusException::getStatusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        }
        if (existing) {
            assertThat(Files.readString(stylesheet)).isEqualTo(initial.css());
        }
        else {
            assertThat(stylesheet).doesNotExist();
        }
        assertThat(service.getStylesheet()).isEqualTo(initial);
    }

    @Test
    void keepsExternallyProvisionedFileDuringFirstSave() throws IOException {
        var initial = service.getStylesheet();
        Path directory = Files.createDirectory(stylesheet.getParent());
        // A deployment tool provisions the override after the service checks the revision, before it opens the path.
        try (var files = mockStatic(Files.class, CALLS_REAL_METHODS)) {
            files.when(() -> Files.createDirectories(directory)).thenAnswer(invocation -> {
                FileUtils.writeStringToFile(stylesheet.toFile(), "/* provisioned */", UTF_8);
                return directory;
            });
            assertThatExceptionOfType(ResponseStatusException.class)
                    .isThrownBy(() -> service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("replacement", initial.revision())))
                    .extracting(ResponseStatusException::getStatusCode).isEqualTo(HttpStatus.CONFLICT);
        }
        assertThat(Files.readString(stylesheet)).isEqualTo("/* provisioned */");
    }

    @Test
    void refusesToOverwriteADanglingDeploymentLink() throws IOException {
        var initial = service.getStylesheet();
        Files.createDirectory(stylesheet.getParent());
        var missing = runDirectory.resolve("missing.css");
        Files.createSymbolicLink(stylesheet, missing);
        assertThat(service.getStylesheet().writable()).isFalse();
        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("replacement", initial.revision())))
                .extracting(ResponseStatusException::getStatusCode).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(Files.readSymbolicLink(stylesheet)).isEqualTo(missing);
        assertThat(missing).doesNotExist();
    }

    @Test
    void preservesMountedFileAndRejectsEditsBasedOnExternalChanges() throws IOException {
        Path shared = Files.createDirectory(runDirectory.resolve("shared"));
        Files.createSymbolicLink(stylesheet.getParent(), shared);
        FileUtils.writeStringToFile(stylesheet.toFile(), "/* original */", UTF_8);
        Path mounted = Files.createLink(runDirectory.resolve("mounted.css"), stylesheet);
        var first = service.getStylesheet();
        FileUtils.writeStringToFile(mounted.toFile(), "/* deployed */", UTF_8);

        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("stale", first.revision())))
                .extracting(ResponseStatusException::getStatusCode).isEqualTo(HttpStatus.CONFLICT);
        assertThat(Files.readString(mounted)).isEqualTo("/* deployed */");

        var current = service.getStylesheet();
        service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("/* new */", current.revision()));
        assertThat(Files.readString(mounted)).isEqualTo("/* new */");
        assertThat(Files.isSameFile(mounted, stylesheet)).isTrue();
    }

    @Test
    void readOnlyDeploymentFileRemainsIntactInWritableDirectory() throws IOException {
        Files.createDirectory(stylesheet.getParent());
        FileUtils.writeStringToFile(stylesheet.toFile(), "/* managed by deployment */", UTF_8);
        Files.setPosixFilePermissions(stylesheet, PosixFilePermissions.fromString("r--r--r--"));

        var current = service.getStylesheet();
        assertThat(current.css()).isEqualTo("/* managed by deployment */");
        assertThat(current.writable()).isFalse();
        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("", current.revision())))
                .extracting(ResponseStatusException::getStatusCode).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(Files.readString(stylesheet)).isEqualTo(current.css());
    }

    @Test
    void missingFileInReadOnlyDirectoryRemainsAbsent() throws IOException {
        Files.createDirectory(stylesheet.getParent());
        Files.setPosixFilePermissions(stylesheet.getParent(), PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            var current = service.getStylesheet();
            assertThat(current.writable()).isFalse();
            assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("new", current.revision())))
                    .extracting(ResponseStatusException::getStatusCode).isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(stylesheet).doesNotExist();
        }
        finally {
            Files.setPosixFilePermissions(stylesheet.getParent(), PosixFilePermissions.fromString("rwx------"));
        }
    }

    @Test
    void publicReadSkipsTheLockForTheFallbackAndWaitsForAConfiguredFile() throws Exception {
        var writeLock = provider.getLock("exercise-statement-stylesheet");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<byte[]> snapshot;
            writeLock.lock();
            try {
                assertThat(executor.submit(service::readPublicStylesheet).get(5, TimeUnit.SECONDS)).isEmpty();

                FileUtils.writeStringToFile(stylesheet.toFile(), "/* incomplete", UTF_8);
                var started = new CountDownLatch(1);
                snapshot = executor.submit(() -> {
                    started.countDown();
                    return service.readPublicStylesheet();
                });
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> snapshot.get(100, TimeUnit.MILLISECONDS));
                FileUtils.writeStringToFile(stylesheet.toFile(), "/* complete */", UTF_8);
            }
            finally {
                writeLock.unlock();
            }
            assertThat(new String(snapshot.get(5, TimeUnit.SECONDS), UTF_8)).isEqualTo("/* complete */");
        }
    }

    @Test
    void concurrentFirstSavesOnSharedDirectoryOnlyAcceptOneEditor() throws Exception {
        var otherNode = new ExerciseStatementStylesheetService(runDirectory, provider);
        String revision = service.getStylesheet().revision();
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> saveOnSignal(start, service, "first", revision));
            var second = executor.submit(() -> saveOnSignal(start, otherNode, "second", revision));
            start.countDown();
            assertThat(first.get()).isNotEqualTo(second.get());
            assertThat(Files.readString(stylesheet)).isEqualTo(first.get() ? "first" : "second");
        }
    }

    private static boolean saveOnSignal(CountDownLatch start, ExerciseStatementStylesheetService service, String css, String revision) throws InterruptedException {
        start.await();
        try {
            service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO(css, revision));
            return true;
        }
        catch (ResponseStatusException ex) {
            assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            return false;
        }
    }
}

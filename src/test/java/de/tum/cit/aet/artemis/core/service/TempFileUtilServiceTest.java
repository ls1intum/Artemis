package de.tum.cit.aet.artemis.core.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.spi.FileSystemProvider;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.security.auth.module.UnixSystem;

class TempFileUtilServiceTest {

    @TempDir
    private Path tempDirectory;

    @Test
    void replaceFileAtomicallyCreatesAndReplacesTargetWithoutLeavingTemporaryFiles() throws Exception {
        TempFileUtilService tempFileUtilService = new TempFileUtilService(tempDirectory);
        Path targetPath = tempDirectory.resolve("student").resolve("student-version.pdf");

        tempFileUtilService.replaceFileAtomically(tempDirectory, targetPath, "first version".getBytes(UTF_8));
        assertThat(Files.readString(targetPath)).isEqualTo("first version");

        tempFileUtilService.replaceFileAtomically(tempDirectory, targetPath, "second version".getBytes(UTF_8));
        assertThat(Files.readString(targetPath)).isEqualTo("second version");
        try (var files = Files.list(targetPath.getParent())) {
            assertThat(files.map(Path::getFileName).map(Path::toString)).containsExactly("student-version.pdf");
        }
    }

    @Test
    void publishedFilesUseOrdinaryCreationPermissionsAndRetainCustomPermissionsOnReplacement() throws Exception {
        assumeTrue(Files.getFileStore(tempDirectory).supportsFileAttributeView("posix"));
        TempFileUtilService service = new TempFileUtilService(tempDirectory);
        Path ordinary = Files.createFile(tempDirectory.resolve("ordinary"));
        Path target = tempDirectory.resolve("upload");

        service.replaceFileAtomically(tempDirectory, target, "first".getBytes(UTF_8));
        assertThat(Files.getPosixFilePermissions(target)).isEqualTo(Files.getPosixFilePermissions(ordinary));

        var permissions = PosixFilePermissions.fromString("r--r-----");
        Files.setPosixFilePermissions(target, permissions);
        service.replaceFileAtomically(tempDirectory, target, "second".getBytes(UTF_8));
        assertThat(Files.getPosixFilePermissions(target)).isEqualTo(permissions);
        assertThat(Files.readString(target)).isEqualTo("second");
    }

    @Test
    void preservesTheSharedGroupWhenReplacingAnUpload() throws Exception {
        assumeTrue(Files.getFileStore(tempDirectory).supportsFileAttributeView("posix"));
        Path target = Files.createFile(tempDirectory.resolve("submission"));
        var attributes = Files.getFileAttributeView(target, PosixFileAttributeView.class);
        var initialGroup = attributes.readAttributes().group();
        var groups = target.getFileSystem().getUserPrincipalLookupService();
        for (long groupId : new UnixSystem().getGroups()) {
            var sharedGroup = groups.lookupPrincipalByGroupName(Long.toString(groupId));
            if (!sharedGroup.equals(initialGroup)) {
                attributes.setGroup(sharedGroup);
                var mode = PosixFilePermissions.fromString("rw-rw----");
                attributes.setPermissions(mode);
                new TempFileUtilService(tempDirectory).replaceFileAtomically(tempDirectory, target, "replacement".getBytes(UTF_8));
                assertThat(attributes.readAttributes().group()).isEqualTo(sharedGroup);
                assertThat(attributes.readAttributes().permissions()).isEqualTo(mode);
                return;
            }
        }
        abort("The test account needs a supplementary POSIX group");
    }

    @Test
    void publishedFileReplacesSymbolicLinkWithoutUsingItsReferentsPermissions() throws Exception {
        assumeTrue(Files.getFileStore(tempDirectory).supportsFileAttributeView("posix"));
        TempFileUtilService service = new TempFileUtilService(tempDirectory);
        Path ordinary = Files.createFile(tempDirectory.resolve("ordinary"));
        Path referent = tempDirectory.resolve("referent");
        FileUtils.writeStringToFile(referent.toFile(), "original", UTF_8);
        Files.setPosixFilePermissions(referent, PosixFilePermissions.fromString("rwx------"));
        Path target = Files.createSymbolicLink(tempDirectory.resolve("upload"), referent);

        service.replaceFileAtomically(tempDirectory, target, "replacement".getBytes(UTF_8));

        assertThat(Files.isSymbolicLink(target)).isFalse();
        assertThat(Files.getPosixFilePermissions(target)).isEqualTo(Files.getPosixFilePermissions(ordinary));
        assertThat(Files.readString(referent)).isEqualTo("original");
    }

    @Test
    void replaceFileAtomicallyRejectsTargetsOutsideTrustedRoot() {
        TempFileUtilService tempFileUtilService = new TempFileUtilService(tempDirectory);
        Path trustedRoot = tempDirectory.resolve("student");
        Path escapedTarget = trustedRoot.resolve("..").resolve("outside.pdf");

        assertThatThrownBy(() -> tempFileUtilService.replaceFileAtomically(trustedRoot, escapedTarget, "content".getBytes(UTF_8))).isInstanceOf(java.io.IOException.class)
                .hasMessageContaining("trusted root");
        assertThat(escapedTarget).doesNotExist();
    }

    @Test
    void replaceFileAtomicallySupportsLongTargetFilenames() throws Exception {
        TempFileUtilService tempFileUtilService = new TempFileUtilService(tempDirectory);
        Path targetPath = tempDirectory.resolve("a".repeat(240) + ".pdf");

        tempFileUtilService.replaceFileAtomically(tempDirectory, targetPath, "content".getBytes(UTF_8));

        assertThat(Files.readString(targetPath)).isEqualTo("content");
        try (var files = Files.list(tempDirectory)) {
            assertThat(files).containsExactly(targetPath);
        }
    }

    @Test
    void reportsTheRequiredGroupBeforeMovingAReplacementItCannotPublish() throws Exception {
        var service = new TempFileUtilService(tempDirectory);
        Path source = mock(Path.class);
        Path target = mock(Path.class);
        FileSystem fileSystem = mock(FileSystem.class);
        FileSystemProvider provider = mock(FileSystemProvider.class);
        when(source.getFileSystem()).thenReturn(fileSystem);
        when(target.getFileSystem()).thenReturn(fileSystem);
        when(fileSystem.provider()).thenReturn(provider);
        var stagedView = mock(PosixFileAttributeView.class);
        var targetView = mock(PosixFileAttributeView.class);
        when(provider.getFileAttributeView(source, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)).thenReturn(stagedView);
        when(provider.getFileAttributeView(target, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)).thenReturn(targetView);
        var stagedAttributes = mock(PosixFileAttributes.class);
        var targetAttributes = mock(PosixFileAttributes.class);
        GroupPrincipal sharedGroup = () -> "artemis-shared";
        when(stagedView.readAttributes()).thenReturn(stagedAttributes);
        when(targetView.readAttributes()).thenReturn(targetAttributes);
        when(targetAttributes.isRegularFile()).thenReturn(true);
        when(stagedAttributes.group()).thenReturn(() -> "publisher");
        when(targetAttributes.group()).thenReturn(sharedGroup);
        var denied = new AccessDeniedException("group change denied");
        doThrow(denied).when(stagedView).setGroup(sharedGroup);

        assertThatThrownBy(() -> service.moveReplacing(source, target)).isInstanceOf(java.io.IOException.class).hasMessageContaining("artemis-shared").hasCause(denied);
        verify(provider, never()).move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        verify(provider, never()).move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void moveReplacingFallsBackWhenAtomicMoveCannotReplaceExistingTarget() throws Exception {
        TempFileUtilService tempFileUtilService = new TempFileUtilService(tempDirectory);
        Path source = mock(Path.class);
        Path target = mock(Path.class);
        FileSystem fileSystem = mock(FileSystem.class);
        FileSystemProvider provider = mock(FileSystemProvider.class);
        when(source.getFileSystem()).thenReturn(fileSystem);
        when(target.getFileSystem()).thenReturn(fileSystem);
        when(fileSystem.provider()).thenReturn(provider);
        doThrow(new FileAlreadyExistsException("target.pdf")).when(provider).move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

        tempFileUtilService.moveReplacing(source, target);

        var inOrder = inOrder(provider);
        inOrder.verify(provider).move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        inOrder.verify(provider).move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }
}

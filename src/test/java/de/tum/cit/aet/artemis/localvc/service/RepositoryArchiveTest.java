package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.SystemUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.transport.RefSpec;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import io.github.classgraph.ClassGraph;

class RepositoryArchiveTest {

    @TempDir
    Path temp;

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void readsHistoryAndUnreachableObjectsThenRestoresMetadata(boolean packed) throws Exception {
        var live = temp.resolve("sample.git");
        ObjectId tip;
        ObjectId unreachable;
        var reflog = live.resolve("logs/refs/heads/main");
        try (var source = Git.init().setDirectory(temp.resolve("work").toFile()).setInitialBranch("main").call();
                var bare = Git.init().setBare(true).setDirectory(live.toFile()).setInitialBranch("main").call()) {
            FileUtils.writeStringToFile(temp.resolve("work/code").toFile(), "historical code", StandardCharsets.UTF_8);
            source.add().addFilepattern("code").call();
            tip = GitService.commit(source).setMessage("initial").setAuthor("Author", "a@example.org").setCommitter("Author", "a@example.org").call().copy();
            source.tag().setName("release").setAnnotated(false).call();
            source.push().setRemote(live.toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main"), new RefSpec("refs/tags/release:refs/tags/release")).call();
            Files.createDirectories(reflog.getParent());
            FileUtils.writeStringToFile(reflog.toFile(), ObjectId.zeroId().name() + " " + tip.name() + " Author <a@example.org> 1710000000 +0100\tfirst submission\n",
                    StandardCharsets.UTF_8);
            if (packed) {
                bare.gc().call();
            }
            try (var insert = bare.getRepository().newObjectInserter()) {
                unreachable = insert.insert(Constants.OBJ_BLOB, new byte[] { 0, 1, 2 });
                insert.flush();
            }
        }
        FileUtils.writeStringToFile(live.resolve("ORIG_HEAD").toFile(), tip.name() + "\n", StandardCharsets.UTF_8);
        var hook = live.resolve("hooks/custom-hook");
        Files.createDirectories(hook.getParent());
        FileUtils.writeStringToFile(hook.toFile(), "hook contents", StandardCharsets.UTF_8);
        var mode = PosixFilePermissions.fromString("rwxr-x---");
        Files.setPosixFilePermissions(hook, mode);
        byte[] reflogBytes = Files.readAllBytes(reflog);
        var objectsModified = Files.getLastModifiedTime(live.resolve("objects"));
        assertThat(RepositoryArchive.archive(live)).isTrue();
        try (var cold = RepositoryArchive.open(live); var walk = new org.eclipse.jgit.revwalk.RevWalk(cold)) {
            assertThat(cold.exactRef(Constants.HEAD).getTarget().getName()).isEqualTo("refs/heads/main");
            assertThat(cold.resolve("release")).isEqualTo(tip);
            assertThat(cold.resolve("ORIG_HEAD")).isEqualTo(tip);
            assertThat(cold.getRefDatabase().getAdditionalRefs()).extracting(org.eclipse.jgit.lib.Ref::getName).contains("ORIG_HEAD");
            assertThat(walk.parseCommit(tip).getFullMessage()).isEqualTo("initial");
            assertThat(cold.open(cold.resolve("HEAD:code")).getBytes()).isEqualTo("historical code".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThat(cold.open(unreachable).getBytes()).containsExactly(0, 1, 2);
            var request = new java.io.ByteArrayOutputStream();
            var packets = new org.eclipse.jgit.transport.PacketLineOut(request);
            packets.writeString("want " + tip.name() + "\n");
            packets.end();
            packets.writeString("done\n");
            var response = new java.io.ByteArrayOutputStream();
            var upload = new org.eclipse.jgit.transport.UploadPack(cold);
            upload.setBiDirectionalPipe(false);
            upload.upload(new java.io.ByteArrayInputStream(request.toByteArray()), response, null);
            try (var destination = Git.init().setDirectory(temp.resolve("fetched.git").toFile()).setBare(true).call();
                    var insert = destination.getRepository().newObjectInserter()) {
                var received = new java.io.ByteArrayInputStream(response.toByteArray());
                assertThat(new org.eclipse.jgit.transport.PacketLineIn(received).readString()).isEqualTo("NAK");
                insert.newPackParser(received).parse(org.eclipse.jgit.lib.NullProgressMonitor.INSTANCE);
                insert.flush();
                assertThat(destination.getRepository().open(tip).getType()).isEqualTo(Constants.OBJ_COMMIT);
            }
            assertThat(live).doesNotExist();
        }
        RepositoryArchive.restore(live);
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        assertThat(Files.getLastModifiedTime(live.resolve("objects"))).isEqualTo(objectsModified);
        assertThat(hook).hasContent("hook contents");
        assertThat(Files.getPosixFilePermissions(hook)).isEqualTo(mode);
        assertThat(Files.readAllBytes(reflog)).containsExactly(reflogBytes);
        try (var git = Git.open(live.toFile())) {
            assertThat(git.getRepository().resolve(Constants.HEAD)).isEqualTo(tip);
            assertThat(git.getRepository().open(unreachable).getBytes()).containsExactly(0, 1, 2);
        }
    }

    @Test
    void firstArchiveInAFreshJvmPreservesTheObjectsDirectoryTimestamp() throws Exception {
        var live = temp.resolve("first.git");
        try (var git = Git.init().setBare(true).setDirectory(live.toFile()).call(); var insert = git.getRepository().newObjectInserter()) {
            var blob = insert.insert(Constants.OBJ_BLOB, new byte[] { 1, 2, 3 });
            insert.flush();
            var tag = git.getRepository().updateRef("refs/tags/sample");
            tag.setNewObjectId(blob);
            tag.update();
        }
        var objectsModified = Files.getLastModifiedTime(live.resolve("objects"));
        // Both JGit's process-wide cache and its persisted filesystem measurements must be empty for a first access.
        var home = Files.createDirectory(temp.resolve("home"));
        var output = temp.resolve("archiver.log");
        var classpath = new ClassGraph().enableClasspath().enableClassLoaders(getClass().getClassLoader()).getClasspath();
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Duser.home=" + home, "-cp", classpath, FirstArchive.class.getName(),
                live.toString()).redirectErrorStream(true).redirectOutput(output.toFile());
        builder.environment().put("HOME", home.toString());
        builder.environment().put("XDG_CONFIG_HOME", home.toString());
        builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
        var process = builder.start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("first archive completed").isTrue();
            assertThat(process.exitValue()).as(Files.readString(output)).isZero();
        }
        finally {
            process.destroyForcibly();
        }
        assertThat(live).doesNotExist();
        RepositoryArchive.restore(live);
        assertThat(Files.getLastModifiedTime(live.resolve("objects"))).isEqualTo(objectsModified);
    }

    public static final class FirstArchive {

        public static void main(String[] args) throws Exception {
            if (!RepositoryArchive.archive(Path.of(args[0]))) {
                throw new AssertionError("First archival was deferred");
            }
        }
    }

    @Test
    void defersLockedAndLinkedRepositories() throws Exception {
        var live = temp.resolve("busy.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            var lock = Files.createFile(live.resolve("packed-refs.lock"));
            assertThat(RepositoryArchive.archive(live)).isFalse();
            Files.delete(lock);
            Files.createSymbolicLink(live.resolve("external"), temp);
            assertThat(RepositoryArchive.archive(live)).isFalse();
            assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        }
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.MAC })
    void defersRepositoryWithAnExtendedAccessAcl() throws Exception {
        var live = temp.resolve("course + 50%\nacl.git");
        try (var ignored = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            var file = Files.createDirectories(live.resolve("custom")).resolve("protected");
            FileUtils.writeStringToFile(file.toFile(), "contents", StandardCharsets.UTF_8);
            addAcl(file, false);
            assertThat(RepositoryArchive.archive(live)).isFalse();
            assertThat(file).hasContent("contents");
            assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        }
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.MAC })
    void keepsArchiveWhenRestoredFilesInheritAnAcl() throws Exception {
        var project = Files.createDirectory(temp.resolve("project"));
        var live = project.resolve("acl.git");
        try (var ignored = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        addAcl(project, true);
        assertThatThrownBy(() -> RepositoryArchive.restore(live)).isInstanceOf(ArchiveContents.UnsupportedRepositoryException.class);
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.MAC })
    void nativePermissionScanPreservesTrailingNewlinesInRepositoryPaths() throws Exception {
        var plain = Files.createDirectory(temp.resolve("a course + 50%"));
        var withNewline = Files.createDirectory(temp.resolve("a course + 50%\n"));
        var guard = new RepositoryArchive.StagingGuard(() -> true);
        addAcl(withNewline, false);

        ArchiveFilePermissions.verify(plain, guard);
        assertThatThrownBy(() -> ArchiveFilePermissions.verify(withNewline, guard)).isInstanceOf(ArchiveContents.UnsupportedRepositoryException.class);
    }

    private static void addAcl(Path path, boolean inherited) throws Exception {
        List<String> command;
        if (SystemUtils.IS_OS_MAC) {
            command = List.of("/bin/chmod", "+a", inherited ? "everyone allow read,file_inherit,directory_inherit" : "everyone allow read", path.toString());
        }
        else if (Files.isExecutable(Path.of("/usr/bin/setfacl"))) {
            command = List.of("/usr/bin/setfacl", "-m", (inherited ? "d:" : "") + "u:65534:r--", "--", path.toString());
        }
        else {
            // Linux ACL v2, owner rwx, uid 65534 r--, group r-x, mask r-x, other ---.
            String value = "0200000001000700ffffffff02000400feff000004000500ffffffff10000500ffffffff20000000ffffffff";
            String name = "system.posix_acl_" + (inherited ? "default" : "access");
            if (Files.isExecutable(Path.of("/usr/bin/setfattr"))) {
                command = List.of("/usr/bin/setfattr", "-n", name, "-v", "0x" + value, "--", path.toString());
            }
            else {
                Assumptions.assumeTrue(Files.isExecutable(Path.of("/usr/bin/python3")), "Linux ACL fixtures require setfacl, setfattr or python3");
                command = List.of("/usr/bin/python3", "-I", "-c", "import os,sys; os.setxattr(sys.argv[1], sys.argv[2], bytes.fromhex(sys.argv[3]))", path.toString(), name, value);
            }
        }
        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(output).isZero();
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void defersMacNativeExtendedAttributes() throws Exception {
        var live = temp.resolve("finder.git");
        try (var ignored = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            var process = new ProcessBuilder("/usr/bin/xattr", "-w", "com.example.course", "preserve", live.resolve("HEAD").toString()).start();
            assertThat(process.waitFor()).isZero();
            assertThat(RepositoryArchive.archive(live)).isFalse();
            assertThat(live.resolve("HEAD")).isRegularFile();
            assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        }
    }

    @Test
    void readerArrivingDuringTheEligibilityCheckPreventsPublication() throws Exception {
        var live = temp.resolve("reader.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        assertThat(RepositoryArchive.archive(live, () -> true, () -> null)).isFalse();
        assertThat(live.resolve("HEAD")).isRegularFile();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void neverPublishesAStaleArchiveWhenAPushCompletesBeforeExclusiveAdmission() throws Exception {
        var live = temp.resolve("pushed.git");
        Git.init().setBare(true).setDirectory(live.toFile()).call().close();
        var staged = temp.resolve("pushed.git.archive-staging/repository.zip");
        var zip = RepositoryArchive.zipPath(live);
        var main = new RefSpec("refs/heads/main:refs/heads/main");
        ObjectId accepted;
        try (var source = Git.init().setDirectory(temp.resolve("writer").toFile()).setInitialBranch("main").call()) {
            GitService.commit(source).setAllowEmpty(true).setMessage("First").setAuthor("Author", "author@example.org").call();
            source.push().setRemote(live.toUri().toString()).setRefSpecs(main).call();
            accepted = GitService.commit(source).setAllowEmpty(true).setMessage("Accepted during staging").setAuthor("Author", "author@example.org").call().getId();
            // The final on-disk state also looks correct after a successful rollback. Observe publication itself to cover a crash before rollback.
            try (var publication = Mockito.mockStatic(TempFileUtilService.class, Mockito.CALLS_REAL_METHODS)) {
                assertThatThrownBy(() -> RepositoryArchive.archive(live, () -> true, () -> {
                    try {
                        source.push().setRemote(live.toUri().toString()).setRefSpecs(main).call();
                    }
                    catch (GitAPIException e) {
                        throw new IOException(e);
                    }
                    return RepositoryStorageLocks.UNGUARDED;
                })).isInstanceOf(IOException.class);
                publication.verify(() -> TempFileUtilService.publishAtomically(staged, zip), Mockito.never());
            }
        }
        try (var reopened = Git.open(live.toFile())) {
            assertThat(reopened.getRepository().resolve("refs/heads/main")).isEqualTo(accepted);
        }
        assertThat(zip).doesNotExist();
    }

    @Test
    void preservesUnknownContentAtTheStagingPath() throws Exception {
        var live = temp.resolve("foreign.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        var scratch = Files.createDirectory(temp.resolve("foreign.git.archive-staging"));
        var existing = Files.createFile(scratch.resolve("keep"));
        assertThatThrownBy(() -> RepositoryArchive.archive(live)).isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
        assertThat(existing).isRegularFile();
        assertThat(live.resolve("HEAD")).isRegularFile();
    }

    @Test
    void interruptedStagingRollsBackBeforeRestoringInterruptStatus() throws Exception {
        var live = temp.resolve("cancelled.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        try {
            assertThat(RepositoryArchive.archive(live, () -> {
                if (Files.exists(temp.resolve("cancelled.git.archive-staging"))) {
                    Thread.currentThread().interrupt();
                    return false;
                }
                return true;
            })).isFalse();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        }
        finally {
            Thread.interrupted();
        }
        assertThat(live.resolve("HEAD")).isRegularFile();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void derivedEntriesAndManifestShareTheSourceByteLimit() throws Exception {
        var live = temp.resolve("budget.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var insert = git.getRepository().newObjectInserter()) {
            insert.insert(Constants.OBJ_BLOB, new byte[] { 1, 2, 3 });
            insert.flush();
            var guard = new RepositoryArchive.StagingGuard(() -> true);
            var reference = temp.resolve("reference.zip");
            ArchiveContents.write(git.getRepository(), live, reference, guard);
            try (var archive = ZipFile.builder().setPath(reference).get()) {
                long total = 0;
                int derivedEntries = 0;
                for (var iterator = archive.getEntriesInPhysicalOrder().asIterator(); iterator.hasNext();) {
                    var entry = iterator.next();
                    total += entry.getSize();
                    if (!entry.getName().startsWith(ArchiveContents.TREE)) {
                        long limit = total - 1;
                        var stage = temp.resolve("limited-" + derivedEntries++ + ".zip");
                        assertThatThrownBy(() -> ArchiveContents.write(git.getRepository(), live, stage, guard, limit)).as(entry.getName())
                                .isInstanceOf(ArchiveContents.UnsupportedRepositoryException.class);
                        assertThat(Files.size(stage)).isLessThan(entry.getDataOffset() + entry.getSize());
                    }
                }
                assertThat(derivedEntries).isEqualTo(4);
                ArchiveContents.write(git.getRepository(), live, temp.resolve("exact-budget.zip"), guard, total);
            }
        }
    }

    @Test
    void cancelledPublicationKeepsOnlyLiveDirectory() throws Exception {
        var live = temp.resolve("cancel.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            assertThat(RepositoryArchive.archive(live, () -> calls.incrementAndGet() == 1)).isFalse();
        }
        assertThat(live.resolve("HEAD")).isRegularFile();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void keepsAnUnbornHeadAndPinsTheGenerationAcrossRestore() throws Exception {
        var live = temp.resolve("empty.git");
        ObjectId detached;
        try (var git = Git.init().setDirectory(live.toFile()).setInitialBranch("future").setBare(true).call(); var inserter = git.getRepository().newObjectInserter()) {
            detached = inserter.insert(Constants.OBJ_BLOB, new byte[] { 1, 2, 3 });
            inserter.flush();
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var closes = new java.util.concurrent.atomic.AtomicInteger();
        try (var old = RepositoryArchive.open(live, closes::incrementAndGet)) {
            RepositoryArchive.restore(live);
            assertThat(old.resolve(Constants.HEAD)).isNull();
            assertThat(old.exactRef(Constants.HEAD).getTarget().getName()).isEqualTo("refs/heads/future");
            assertThat(old.open(detached).getBytes()).containsExactly(1, 2, 3);
            assertThat(closes.get()).isZero();
        }
        assertThat(closes.get()).isOne();
    }

    @Test
    void transitionsAreIdempotentAndRejectConflictingGenerations() throws Exception {
        var live = temp.resolve("course archive with spaces.git");
        var zip = RepositoryArchive.zipPath(live);
        assertThat(RepositoryArchive.archive(live)).isFalse();
        assertThatThrownBy(() -> RepositoryArchive.restore(live)).isInstanceOf(NoSuchFileException.class);
        Git.init().setDirectory(live.toFile()).setBare(true).setInitialBranch("main").call().close();

        assertThat(RepositoryArchive.archive(live)).isTrue();
        byte[] generation = Files.readAllBytes(zip);
        assertThat(RepositoryArchive.archive(live)).isFalse();
        Path interrupted = Files.createDirectories(live.resolveSibling(live.getFileName() + ".restore-staging").resolve("repository"));
        FileUtils.writeStringToFile(interrupted.resolve("partial").toFile(), "unfinished extraction", StandardCharsets.UTF_8);
        RepositoryArchive.restore(live);
        RepositoryArchive.restore(live);
        assertThat(live.resolve("HEAD")).hasContent("ref: refs/heads/main");

        FileUtils.writeByteArrayToFile(zip.toFile(), generation);
        assertThatThrownBy(() -> RepositoryArchive.archive(live)).isInstanceOf(IOException.class).hasMessageContaining("Conflicting repository generations");
        assertThatThrownBy(() -> RepositoryArchive.restore(live)).isInstanceOf(IOException.class).hasMessageContaining("Conflicting repository generations");
        assertThat(Files.readAllBytes(zip)).isEqualTo(generation);
        assertThat(live.resolve("HEAD")).hasContent("ref: refs/heads/main");
    }

    @Test
    void failedArchiveVerificationKeepsTheSourceForRepair() throws Exception {
        var live = temp.resolve("incomplete-history.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        var branch = live.resolve("refs/heads/missing");
        String missing = "1111111111111111111111111111111111111111";
        FileUtils.writeStringToFile(branch.toFile(), missing + "\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> RepositoryArchive.archive(live)).isInstanceOf(MissingObjectException.class);
        assertThat(branch).hasContent(missing);
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void defersArchivesThatDependOnExternalConfigurationOrHardLinks() throws Exception {
        var live = temp.resolve("dependent.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            var config = git.getRepository().getConfig();
            config.setString("include", null, "path", "../course-config");
            config.save();
            assertThat(RepositoryArchive.archive(live)).isFalse();
            assertThat(live.resolve("config")).content().contains("../course-config");

            config.unset("include", null, "path");
            config.save();
            var shared = Files.createFile(temp.resolve("course-hook"));
            var hook = Files.createLink(live.resolve("hooks/course-hook"), shared);
            assertThat(RepositoryArchive.archive(live)).isFalse();
            assertThat(Files.isSameFile(hook, shared)).isTrue();
        }
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
    }

    @Test
    void damagedManifestNeverPublishesRestoredFiles(@TempDir Path isolated) throws Exception {
        var live = isolated.resolve("tampered.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        var zip = RepositoryArchive.zipPath(live);
        long manifestOffset;
        try (var archive = org.apache.commons.compress.archivers.zip.ZipFile.builder().setPath(zip).get()) {
            var manifest = archive.getEntry("META-INF/artemis-localvc-v1");
            manifestOffset = manifest.getDataOffset() + manifest.getSize() - 1;
        }
        // Flip a timestamp bit. All bare file contents and all per-file digests remain valid.
        try (var file = new java.io.RandomAccessFile(zip.toFile(), "rw")) {
            file.seek(manifestOffset);
            int value = file.readUnsignedByte();
            file.seek(manifestOffset);
            file.write(value ^ 1);
        }
        assertThatThrownBy(() -> RepositoryArchive.restore(live)).isInstanceOf(IOException.class);
        assertThat(zip).isRegularFile();
        assertThat(live).doesNotExist();
    }

    @Test
    void rejectsCorruptSoleCopyWithoutPublishingDirectory() throws Exception {
        var live = temp.resolve("corrupt.git");
        var zip = RepositoryArchive.zipPath(live);
        FileUtils.writeStringToFile(zip.toFile(), "incomplete", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> RepositoryArchive.restore(live)).isInstanceOf(IOException.class);
        assertThat(zip).hasContent("incomplete");
        assertThat(live).doesNotExist();
    }
}

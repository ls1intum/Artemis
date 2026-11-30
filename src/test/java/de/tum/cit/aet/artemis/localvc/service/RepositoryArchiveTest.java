package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.SystemUtils;
import org.eclipse.jgit.api.Git;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.core.util.FileUtil;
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
        try (var source = Git.init().setDirectory(temp.resolve("work").toFile()).setInitialBranch("main").call();
                var bare = Git.init().setBare(true).setDirectory(live.toFile()).setInitialBranch("main").call()) {
            FileUtils.writeStringToFile(temp.resolve("work/code").toFile(), "historical code", StandardCharsets.UTF_8);
            source.add().addFilepattern("code").call();
            tip = GitService.commit(source).setMessage("initial").setAuthor("Author", "a@example.org").setCommitter("Author", "a@example.org").call().copy();
            source.tag().setName("release").setAnnotated(false).call();
            source.push().setRemote(live.toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main"), new RefSpec("refs/tags/release:refs/tags/release")).call();
            var reflog = live.resolve("logs/refs/heads/main");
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
            assertThat(cold.getReflogReader("refs/heads/main").getLastEntry().getComment()).isEqualTo("first submission");
            assertThat(cold.resolve("main@{0}")).isEqualTo(tip);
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
        var guard = new RepositoryArchive.StagingGuard(() -> true, () -> false);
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
        var waiting = new AtomicBoolean();
        assertThat(RepositoryArchive.archive(live, () -> {
            assertThat(temp.resolve("reader.git.archive-transition")).doesNotExist();
            waiting.set(Files.exists(temp.resolve("reader.git.archive-staging")));
            return true;
        }, waiting::get)).isFalse();
        assertThat(live.resolve("HEAD")).isRegularFile();
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
    }

    @Test
    void preservesUnknownContentAtTheStagingPath() throws Exception {
        var live = temp.resolve("foreign.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        var scratch = Files.createDirectory(temp.resolve("foreign.git.archive-staging"));
        var existing = Files.createFile(scratch.resolve("keep"));
        assertThatThrownBy(() -> RepositoryArchive.archive(live)).isInstanceOf(java.nio.file.DirectoryNotEmptyException.class);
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
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
    }

    @Test
    void derivedEntriesAndManifestShareTheSourceByteLimit() throws Exception {
        var live = temp.resolve("budget.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var insert = git.getRepository().newObjectInserter()) {
            insert.insert(Constants.OBJ_BLOB, new byte[] { 1, 2, 3 });
            insert.flush();
            var guard = new RepositoryArchive.StagingGuard(() -> true, () -> false);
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
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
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
        RepositoryArchive.restore(live);
        RepositoryArchive.restore(live);
        assertThat(live.resolve("HEAD")).hasContent("ref: refs/heads/main");

        FileUtils.writeByteArrayToFile(zip.toFile(), generation);
        assertThatThrownBy(() -> RepositoryArchive.archive(live)).isInstanceOf(IOException.class).hasMessageContaining("Conflicting repository generations");
        assertThatThrownBy(() -> RepositoryArchive.restore(live)).isInstanceOf(IOException.class).hasMessageContaining("Conflicting repository generations");
        assertThat(Files.readAllBytes(zip)).isEqualTo(generation);
        assertThat(live.resolve("HEAD")).hasContent("ref: refs/heads/main");
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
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
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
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
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
    }

    private enum RestoredTree {
        VERIFIED, EXTRA_FILE, CHANGED_MODE, CHANGED_CONTENT
    }

    @ParameterizedTest
    @EnumSource(RestoredTree.class)
    void interruptedRestoreOnlyRetiresTheArchiveAfterVerifyingThePublishedTree(RestoredTree state) throws Exception {
        var live = temp.resolve("restoring.git");
        Git.init().setBare(true).setDirectory(live.toFile()).call().close();
        var hook = live.resolve("hooks/course-hook");
        FileUtils.writeStringToFile(hook.toFile(), "original", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(hook, PosixFilePermissions.fromString("rwxr-x---"));
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var zip = RepositoryArchive.zipPath(live);
        byte[] baseline = Files.readAllBytes(zip);
        RepositoryArchive.restore(live);
        // Model the crash after the verified trial directory was renamed into place and before the ZIP was unlinked.
        FileUtils.writeByteArrayToFile(zip.toFile(), baseline);
        var tx = Files.createDirectory(temp.resolve("restoring.git.archive-transition"));
        Files.createFile(tx.resolve("restore"));
        switch (state) {
            case VERIFIED -> {
                RepositoryArchive.recover(live);
                assertThat(zip).doesNotExist();
                assertThat(tx).doesNotExist();
                assertThat(hook).hasContent("original");
                return;
            }
            case EXTRA_FILE -> Files.createFile(live.resolve("extra"));
            case CHANGED_MODE -> Files.setPosixFilePermissions(hook, PosixFilePermissions.fromString("rw-------"));
            case CHANGED_CONTENT -> {
                var modified = Files.getLastModifiedTime(hook);
                FileUtils.writeStringToFile(hook.toFile(), "modified", StandardCharsets.UTF_8);
                Files.setLastModifiedTime(hook, modified);
            }
        }

        assertThatThrownBy(() -> RepositoryArchive.recover(live)).isInstanceOf(IOException.class);
        assertThat(Files.readAllBytes(zip)).isEqualTo(baseline);
        assertThat(tx.resolve("restore")).isRegularFile();
        assertThat(live).isDirectory();
    }

    @ParameterizedTest
    @CsvSource({ "false, false", "true, false", "false, true", "true, true" })
    void recoveryOfACorruptPublishedZipRequiresTheExactRetiredTree(boolean incomplete, boolean legacyJournal) throws Exception {
        var live = temp.resolve("retirement.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        var retained = "unreachable-metadata";
        FileUtils.writeStringToFile(live.resolve(retained).toFile(), "historical data", StandardCharsets.UTF_8);
        var tx = temp.resolve("retirement.git.archive-transition");
        var retired = tx.resolve("retired");
        var interrupted = new AssertionError("Simulated process exit after the live directory rename");
        try (var disk = org.mockito.Mockito.mockStatic(FileUtil.class, call -> {
            var result = call.callRealMethod();
            if (call.getMethod().getName().equals("publishAtomically") && retired.equals(call.getArgument(1))) {
                throw interrupted;
            }
            return result;
        })) {
            assertThatThrownBy(() -> RepositoryArchive.archive(live)).isSameAs(interrupted);
        }
        var zip = RepositoryArchive.zipPath(live);
        if (legacyJournal) {
            // An older archive has no separate fingerprint. Its manifest can remain intact even if a payload fails its checksum.
            Files.delete(tx.resolve("retired.sha256"));
            try (var contents = ZipFile.builder().setPath(zip).get(); var channel = FileChannel.open(zip, StandardOpenOption.WRITE)) {
                channel.write(ByteBuffer.wrap(new byte[] { 0 }), contents.getEntry("tree/" + retained).getDataOffset());
            }
        }
        else {
            FileUtils.writeByteArrayToFile(zip.toFile(), new byte[] { 1, 2, 3 });
        }
        if (incomplete) {
            Files.delete(retired.resolve(retained));
            assertThatThrownBy(() -> RepositoryArchive.recover(live)).isInstanceOf(IOException.class);
            assertThat(retired.resolve("HEAD")).isRegularFile();
            assertThat(zip).isRegularFile();
            assertThat(live).doesNotExist();
        }
        else {
            RepositoryArchive.recover(live);
            assertThat(live.resolve(retained)).hasContent("historical data");
            assertThat(tx).doesNotExist();
            assertThat(zip).doesNotExist();
            try (var repo = Git.open(live.toFile())) {
                assertThat(repo.getRepository().isBare()).isTrue();
            }
        }
    }

    @Test
    void recoversCommittedArchiveWithPartiallyRetiredDirectory() throws Exception {
        var live = temp.resolve("interrupted.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        var tx = Files.createDirectory(live.resolveSibling("interrupted.git.archive-transition"));
        Files.createFile(tx.resolve("archive"));
        Files.createDirectory(tx.resolve("retired"));
        FileUtils.writeStringToFile(tx.resolve("retired/HEAD").toFile(), "partial", StandardCharsets.UTF_8);
        RepositoryArchive.recover(live);
        assertThat(tx).doesNotExist();
        assertThat(live).doesNotExist();
        RepositoryArchive.restore(live);
        assertThat(live.resolve("HEAD")).isRegularFile();
    }

    @Test
    void legacyReceiveJournalRecoversChangedRefsWithoutAnAcceptanceRecord() throws Exception {
        var live = temp.resolve("first.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        try (var cold = RepositoryArchive.open(live)) {
            RepositoryArchive.prepareReceive(live, cold);
            RepositoryArchive.recover(live);
            assertThat(live).doesNotExist();
            RepositoryArchive.prepareReceive(live, cold);
            // Older releases used the single receive marker and inferred a complete push from changed refs.
            var journal = live.resolveSibling("first.git.archive-transition");
            FileUtil.publishAtomically(journal.resolve("receive-v2-pending"), journal.resolve("receive"));
            try (var git = Git.open(live.toFile()); var insert = git.getRepository().newObjectInserter()) {
                var id = insert.insert(Constants.OBJ_BLOB, new byte[] { 7 });
                insert.flush();
                var update = git.getRepository().updateRef("refs/tags/accepted");
                update.setNewObjectId(id);
                assertThat(update.update()).isEqualTo(org.eclipse.jgit.lib.RefUpdate.Result.NEW);
            }
            RepositoryArchive.recover(live);
            assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
            try (var git = Git.open(live.toFile())) {
                assertThat(git.getRepository().open(git.getRepository().resolve("accepted")).getBytes()).containsExactly(7);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void recoversColdBaselineIfAnInterruptedPushLeftAMissingChildObject(boolean legacyJournal) throws Exception {
        var live = Files.createDirectory(temp.resolve("project")).resolve("incomplete.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        try (var before = RepositoryArchive.open(live)) {
            RepositoryArchive.prepareReceive(live, before);
        }
        try (var git = Git.open(live.toFile()); var insert = git.getRepository().newObjectInserter()) {
            var tree = new org.eclipse.jgit.lib.TreeFormatter();
            tree.append("missing", org.eclipse.jgit.lib.FileMode.REGULAR_FILE, ObjectId.fromString("1111111111111111111111111111111111111111"));
            var treeId = insert.insert(tree);
            insert.flush();
            Files.createDirectories(live.resolve("refs/tags"));
            FileUtils.writeStringToFile(live.resolve("refs/tags/incomplete").toFile(), treeId.name() + "\n", StandardCharsets.UTF_8);
        }
        if (legacyJournal) {
            var journal = live.resolveSibling("incomplete.git.archive-transition");
            FileUtil.publishAtomically(journal.resolve("receive-v2-pending"), journal.resolve("receive"));
        }
        else {
            assertThatThrownBy(() -> RepositoryArchive.finishAcceptedReceive(live)).isInstanceOf(MissingObjectException.class);
        }
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        var storage = new LocalVCRepositoryStorageService(temp);
        storage.start();
        try (var firstRead = LocalVCRepositoryStorageService.openRead(live)) {
            assertThat(RepositoryArchive.isArchived(firstRead)).isTrue();
            assertThat(firstRead.exactRef("refs/tags/incomplete")).isNull();
        }
        finally {
            storage.stop();
        }
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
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
    void preservesRestoreStagingWhenBothPublishedGenerationsAreMissing() throws Exception {
        var live = temp.resolve("lost.git");
        var tx = Files.createDirectory(temp.resolve("lost.git.archive-transition"));
        Files.createFile(tx.resolve("restore"));
        var trial = Files.createDirectory(tx.resolve("trial"));
        FileUtils.writeStringToFile(trial.resolve("HEAD").toFile(), "last copy", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> RepositoryArchive.recover(live)).isInstanceOf(IOException.class);
        assertThat(trial.resolve("HEAD")).hasContent("last copy");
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

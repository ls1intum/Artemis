package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ArchivedGitRepositoryTest {

    @TempDir
    Path temp;

    @Test
    void closesTheSuppliedZipChannelWhenOpeningMetadataFails() throws Exception {
        var live = temp.resolve("failure.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var path = RepositoryArchive.zipPath(live);
        // The directory preflight succeeds, then the newly opened descriptor sees an empty file.
        try (var truncated = new SeekableInMemoryByteChannel(); var fs = mockStatic(Files.class, call -> {
            if (call.getMethod().getName().equals("newByteChannel") && path.equals(call.getArgument(0))) {
                return truncated;
            }
            return call.callRealMethod();
        })) {
            assertThatThrownBy(() -> {
                try (var ignored = ArchiveContents.open(path)) {
                    // A metadata open must fail when its descriptor cannot read the ZIP.
                }
            }).isInstanceOf(IOException.class);
            assertThat(truncated.isOpen()).isFalse();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void archiveReadsTheSameConfigEncodingAsLiveGitAndRestoresItsOriginalBytes(boolean bom) throws Exception {
        var live = temp.resolve("config.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        var path = live.resolve("config");
        String text = Files.readString(path) + "\n[course]\n\ttitle = Prüfung\n";
        byte[] bytes = bom ? ("\ufeff" + text).getBytes(UTF_8) : text.getBytes(StandardCharsets.ISO_8859_1);
        FileUtils.writeByteArrayToFile(path.toFile(), bytes);
        try (var original = Git.open(live.toFile())) {
            assertThat(original.getRepository().getConfig().getString("course", null, "title")).isEqualTo("Prüfung");
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        try (var archived = RepositoryArchive.open(live)) {
            assertThat(archived.getConfig().getString("course", null, "title")).isEqualTo("Prüfung");
        }
        RepositoryArchive.restore(live);
        assertThat(Files.readAllBytes(path)).containsExactly(bytes);
    }

    @Test
    void rejectsSameLengthChangesToReflogBytesOnThePinnedGeneration() throws Exception {
        var live = temp.resolve("reflog.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        var log = Files.createDirectories(live.resolve("logs")).resolve("HEAD");
        var line = ObjectId.zeroId().name() + " " + ObjectId.zeroId().name() + " Tutor <t@example.org> 1710000000 +0000\tgraded\n";
        FileUtils.writeStringToFile(log.toFile(), line, UTF_8);
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var zip = RepositoryArchive.zipPath(live);
        try (var archive = RepositoryArchive.open(live); var contents = ArchiveContents.open(zip); var disk = FileChannel.open(zip, StandardOpenOption.WRITE)) {
            assertThat(archive.getReflogReader(Constants.HEAD).getLastEntry().getComment()).isEqualTo("graded");
            var entry = contents.entries().get(ArchiveContents.TREE + "logs/HEAD");
            disk.write(ByteBuffer.wrap(new byte[] { 's' }), entry.getDataOffset() + entry.getSize() - 2);
            assertThatThrownBy(() -> archive.getReflogReader(Constants.HEAD)).isInstanceOf(IOException.class).hasMessageContaining("checksum");
        }
    }

    @Test
    void resolvesSymbolicAdditionalRefsAndKeepsThemOutOfTheAdvertisedNamespace() throws Exception {
        var live = temp.resolve("history.git");
        ObjectId tip;
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var inserter = git.getRepository().newObjectInserter()) {
            tip = inserter.insert(Constants.OBJ_BLOB, "submission".getBytes(UTF_8));
            inserter.flush();
            var ref = git.getRepository().updateRef("refs/tags/submission");
            ref.setNewObjectId(tip);
            assertThat(ref.update()).isEqualTo(RefUpdate.Result.NEW);
            FileUtils.writeStringToFile(live.resolve(Constants.ORIG_HEAD).toFile(), "ref: refs/tags/submission\n", StandardCharsets.UTF_8);
            assertThat(git.getRepository().exactRef(Constants.ORIG_HEAD).getObjectId()).isEqualTo(tip);
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        try (var archive = RepositoryArchive.open(live)) {
            var original = archive.exactRef(Constants.ORIG_HEAD);
            assertThat(original.isSymbolic()).isTrue();
            assertThat(original.getTarget().getName()).isEqualTo("refs/tags/submission");
            assertThat(original.getObjectId()).isEqualTo(tip);
            assertThat(archive.getRefDatabase().getAdditionalRefs()).extracting(Ref::getObjectId).contains(tip);
            assertThat(archive.getRefDatabase().getRefs()).extracting(Ref::getName).doesNotContain(Constants.ORIG_HEAD);
        }
    }

    @Test
    void readsNamedReflogsAndDeclinesDirectWritesWithoutRestoring() throws Exception {
        var live = temp.resolve("submission.git");
        ObjectId tip;
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var inserter = git.getRepository().newObjectInserter()) {
            tip = inserter.insert(Constants.OBJ_BLOB, "submitted work".getBytes(UTF_8));
            inserter.flush();
            var ref = git.getRepository().updateRef("refs/tags/submitted");
            ref.setNewObjectId(tip);
            assertThat(ref.update()).isEqualTo(RefUpdate.Result.NEW);
            var log = live.resolve("logs/refs/tags/submitted");
            Files.createDirectories(log.getParent());
            FileUtils.writeStringToFile(log.toFile(), ObjectId.zeroId().name() + " " + tip.name() + " Ada <ada@example.org> 1710000000 +0100\tsubmitted\n", StandardCharsets.UTF_8);
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var zip = RepositoryArchive.zipPath(live);
        var closes = new AtomicInteger();
        try (var archive = ArchivedGitRepository.open(zip, closes::incrementAndGet); var insert = archive.newObjectInserter()) {
            var ref = archive.exactRef("refs/tags/submitted");
            assertThat(archive.getRefDatabase().getReflogReader(ref).getLastEntry().getNewId()).isEqualTo(tip);
            assertThat(archive.getReflogReader("refs/heads/unknown")).isNull();
            assertThat(archive.getObjectDatabase().getApproximateObjectCount()).isNegative();
            assertThatThrownBy(() -> insert.insert(Constants.OBJ_BLOB, "new work".getBytes(UTF_8))).isInstanceOf(IOException.class);
            var copy = archive.updateRef("refs/tags/copy");
            copy.setNewObjectId(tip);
            assertThatThrownBy(copy::update).isInstanceOf(IOException.class);
            var deletion = archive.updateRef(ref.getName());
            deletion.setForceUpdate(true);
            assertThatThrownBy(deletion::delete).isInstanceOf(IOException.class);
            assertThat(archive.exactRef(ref.getName()).getObjectId()).isEqualTo(tip);
            assertThat(archive.open(tip).getBytes()).isEqualTo("submitted work".getBytes(UTF_8));
        }
        assertThat(closes.get()).isOne();
        assertThat(zip).isRegularFile();
        assertThat(live).doesNotExist();
    }

    @Test
    void refusesToOpenAnArchivedSnapshotWithAnInvalidGitConfig() throws Exception {
        var source = temp.resolve("source.git");
        var snapshot = temp.resolve("snapshot.git");
        var archive = temp.resolve("snapshot.zip");
        try (var git = Git.init().setDirectory(source.toFile()).setBare(true).call(); var ignored = Git.init().setDirectory(snapshot.toFile()).setBare(true).call()) {
            FileUtils.writeStringToFile(snapshot.resolve("config").toFile(), "[unclosed\n", StandardCharsets.UTF_8);
            ArchiveContents.write(git.getRepository(), snapshot, archive, new RepositoryArchive.StagingGuard(() -> true, () -> false));
        }
        assertThatThrownBy(() -> ArchivedGitRepository.open(archive, () -> {
        })).isInstanceOf(IOException.class).hasMessageContaining("Git config");
    }

    @Test
    void refusesAPackWithoutItsCompanionIndex() throws Exception {
        var live = temp.resolve("packs.git");
        var archive = temp.resolve("incomplete.zip");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            Files.createFile(live.resolve("objects/pack/pack-" + ObjectId.zeroId().name() + ".pack"));
            ArchiveContents.write(git.getRepository(), live, archive, new RepositoryArchive.StagingGuard(() -> true, () -> false));
        }
        assertThatThrownBy(() -> ArchivedGitRepository.open(archive, () -> {
        })).isInstanceOf(IOException.class).hasMessageContaining("pack index");
    }

    @Test
    void aSeekableEntryEndsAtItsZipMemberAndCanCloseIndependentlyOfOtherReaders() throws Exception {
        var live = temp.resolve("member.git");
        try (var ignored = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            FileUtils.writeStringToFile(live.resolve("description").toFile(), "repository history", StandardCharsets.UTF_8);
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var zip = RepositoryArchive.zipPath(live);
        try (var archive = ArchivedGitRepository.open(zip, () -> {
        }); var contents = ArchiveContents.open(zip)) {
            var entry = contents.entries().get(ArchiveContents.TREE + "description");
            try (var first = archive.openEntry(entry); var second = archive.openEntry(entry)) {
                var buffer = ByteBuffer.allocate(16);
                assertThat(first.size()).isEqualTo("repository history".length());
                first.position(first.size() - 7);
                assertThat(first.read(buffer)).isEqualTo(7);
                assertThat(first.position()).isEqualTo(first.size());
                assertThat(first.read(buffer)).isEqualTo(-1);
                assertThat(first.read(ByteBuffer.allocate(0))).isZero();
                assertThat(buffer.limit()).isEqualTo(16);
                assertThat(UTF_8.decode(buffer.flip()).toString()).isEqualTo("history");
                assertThatThrownBy(() -> first.position(-1)).isInstanceOf(IOException.class);
                first.close();
                assertThat(first.isOpen()).isFalse();
                assertThatThrownBy(() -> first.read(buffer)).isInstanceOf(ClosedChannelException.class);
                assertThat(second.read(buffer.clear())).isEqualTo(16);
                assertThat(UTF_8.decode(buffer.flip()).toString()).isEqualTo("repository histo");
            }
        }
    }

    @Test
    void reportsAnIncompleteReadWhenTheArchiveIsTruncatedAfterOpening() throws Exception {
        var live = temp.resolve("truncated.git");
        try (var ignored = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            Files.createDirectories(live.resolve("logs"));
            FileUtils.writeStringToFile(live.resolve("logs/HEAD").toFile(),
                    ObjectId.zeroId().name() + " " + ObjectId.zeroId().name() + " Ada <ada@example.org> 1710000000 +0100\tcreated\n", StandardCharsets.UTF_8);
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        try (var archive = RepositoryArchive.open(live); var file = FileChannel.open(RepositoryArchive.zipPath(live), StandardOpenOption.WRITE)) {
            file.truncate(0);
            assertThatThrownBy(() -> archive.getReflogReader(Constants.HEAD)).isInstanceOf(IOException.class).hasMessageContaining("Truncated");
        }
    }
}

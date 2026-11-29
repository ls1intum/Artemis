package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchivedReceivePackTest {

    @Test
    void aRejectedRefUpdatePreservesTheZipAndReturnsNormalGitStatus(@TempDir Path root) throws Exception {
        var live = root.resolve("exam.git");
        ObjectId before;
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var insert = git.getRepository().newObjectInserter()) {
            before = insert.insert(Constants.OBJ_BLOB, new byte[] { 1 });
            insert.flush();
            var ref = git.getRepository().updateRef("refs/tags/old");
            ref.setNewObjectId(before);
            ref.update();
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var input = new ByteArrayOutputStream();
        var packets = new PacketLineOut(input);
        packets.writeString(before.name() + " " + ObjectId.zeroId().name() + " refs/tags/old\0report-status\n");
        packets.end();
        try (var archive = RepositoryArchive.open(live)) {
            var receive = new ArchivedReceivePack(archive, live, writable -> {
                var pack = new StorageReceivePack(writable);
                pack.setPreReceiveHook((rp, commands) -> commands.forEach(cmd -> cmd.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, "policy")));
                return pack;
            });
            receive.setBiDirectionalPipe(false);
            var reply = new ByteArrayOutputStream();
            receive.receiveWithExceptionPropagation(new ByteArrayInputStream(input.toByteArray()), reply, null);
            assertThat(reply.toString(java.nio.charset.StandardCharsets.UTF_8)).contains("ng refs/tags/old policy");
        }
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        assertThat(live).doesNotExist();
    }

    @Test
    void successfulRefStatusFollowsDurablePublication(@TempDir Path root) throws Exception {
        var live = root.resolve("status.git");
        ObjectId before;
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var insert = git.getRepository().newObjectInserter()) {
            before = insert.insert(Constants.OBJ_BLOB, new byte[] { 7 });
            insert.flush();
            var ref = git.getRepository().updateRef("refs/tags/old");
            ref.setNewObjectId(before);
            ref.update();
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var request = new ByteArrayOutputStream();
        var packets = new PacketLineOut(request);
        packets.writeString(before.name() + " " + ObjectId.zeroId().name() + " refs/tags/old\0report-status\n");
        packets.end();
        try (var archive = RepositoryArchive.open(live)) {
            var receive = new ArchivedReceivePack(archive, live, StorageReceivePack::new);
            receive.setBiDirectionalPipe(false);
            var reply = new ByteArrayOutputStream() {

                @Override
                public synchronized void write(byte[] bytes, int offset, int length) {
                    super.write(bytes, offset, length);
                    if (toString(java.nio.charset.StandardCharsets.UTF_8).contains("ok refs/tags/old")) {
                        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
                        assertThat(live.resolve("refs/tags/old")).doesNotExist();
                    }
                }
            };
            receive.receiveWithExceptionPropagation(new ByteArrayInputStream(request.toByteArray()), reply, null);
            assertThat(reply.toString(java.nio.charset.StandardCharsets.UTF_8)).contains("ok refs/tags/old");
        }
    }

    @Test
    void malformedRefNameAndAdvertisementNeverOpenWritableStore(@TempDir Path root) throws Exception {
        var live = root.resolve("malformed.git");
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        var opens = new AtomicInteger();
        try (var archive = RepositoryArchive.open(live)) {
            var input = new ByteArrayOutputStream();
            var packets = new PacketLineOut(input);
            packets.writeString(ObjectId.zeroId().name() + " " + ObjectId.zeroId().name() + " invalid ref\n");
            packets.end();
            var receive = new ArchivedReceivePack(archive, live, writable -> {
                opens.incrementAndGet();
                return new StorageReceivePack(writable);
            });
            assertThatThrownBy(() -> receive.receive(new ByteArrayInputStream(input.toByteArray()), new ByteArrayOutputStream(), null)).isInstanceOf(IOException.class);
            assertThat(opens.get()).isZero();
            assertThat(live).doesNotExist();
        }
    }
}

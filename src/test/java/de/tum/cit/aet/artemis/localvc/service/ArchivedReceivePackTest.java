package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.RefAdvertiser.PacketLineOutRefAdvertiser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ArchivedReceivePackTest {

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void negotiatesAndPublishesAnAtomicPushFromEitherGeneration(boolean archived, @TempDir Path root) throws Exception {
        var live = root.resolve("atomic.git");
        ObjectId tip;
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var insert = git.getRepository().newObjectInserter()) {
            tip = insert.insert(Constants.OBJ_BLOB, new byte[] { 1 });
            insert.flush();
            var ref = git.getRepository().updateRef("refs/tags/old");
            ref.setNewObjectId(tip);
            ref.update();
        }
        if (archived) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        try (var repository = archived ? RepositoryArchive.open(live) : new FileRepository(live.toFile())) {
            var receive = archived ? new ArchivedReceivePack(repository, live, ReceivePack::new, null) : new ReceivePack(repository);
            var advertisement = new ByteArrayOutputStream();
            receive.sendAdvertisedRefs(new PacketLineOutRefAdvertiser(new PacketLineOut(advertisement)));
            assertThat(advertisement.toString(StandardCharsets.UTF_8)).containsPattern("[\\x00 ]atomic[ \\n]");
            if (archived) {
                assertThat(live).doesNotExist();
                assertThat(repository.getRefDatabase().performsAtomicTransactions()).isFalse();
            }
            var request = new ByteArrayOutputStream();
            var packets = new PacketLineOut(request);
            packets.writeString(tip.name() + " " + ObjectId.zeroId().name() + " refs/tags/old\0report-status atomic\n");
            packets.end();
            receive.setBiDirectionalPipe(false);
            var reply = new ByteArrayOutputStream();
            receive.receiveWithExceptionPropagation(new ByteArrayInputStream(request.toByteArray()), reply, null);
            assertThat(reply.toString(StandardCharsets.UTF_8)).contains("ok refs/tags/old");
        }
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var writable = new FileRepository(live.toFile())) {
            assertThat(writable.exactRef("refs/tags/old")).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void anAtomicPushWithOneRejectedRefKeepsBothRefs(boolean archived, @TempDir Path root) throws Exception {
        var live = root.resolve("atomic-rejected.git");
        var names = List.of("refs/tags/first", "refs/tags/second");
        ObjectId tip;
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var insert = git.getRepository().newObjectInserter()) {
            tip = insert.insert(Constants.OBJ_BLOB, new byte[] { 1 });
            insert.flush();
            for (String name : names) {
                var update = git.getRepository().updateRef(name);
                update.setNewObjectId(tip);
                update.update();
            }
        }
        if (archived) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        try (var repository = archived ? RepositoryArchive.open(live) : new FileRepository(live.toFile())) {
            ArchivedReceivePack.Factory factory = target -> {
                var pack = new ReceivePack(target);
                pack.setPreReceiveHook((ignored, commands) -> commands.stream().filter(command -> names.getLast().equals(command.getRefName()))
                        .forEach(command -> command.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, "ref refused")));
                return pack;
            };
            var receive = archived ? new ArchivedReceivePack(repository, live, factory, null) : factory.create(repository);
            receive.setBiDirectionalPipe(false);
            var input = new ByteArrayOutputStream();
            var packets = new PacketLineOut(input);
            packets.writeString(tip.name() + " " + ObjectId.zeroId().name() + " " + names.getFirst() + "\0report-status atomic\n");
            packets.writeString(tip.name() + " " + ObjectId.zeroId().name() + " " + names.getLast() + "\n");
            packets.end();
            var reply = new ByteArrayOutputStream();
            receive.receiveWithExceptionPropagation(new ByteArrayInputStream(input.toByteArray()), reply, null);
            assertThat(reply.toString(StandardCharsets.UTF_8)).contains("ng " + names.getFirst(), "ng " + names.getLast());
        }
        assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        try (var repository = new FileRepository(live.toFile())) {
            for (String name : names) {
                assertThat(repository.resolve(name)).isEqualTo(tip);
            }
        }
    }

    @Test
    void writeAccessRevokedAfterAdvertisementKeepsTheZip(@TempDir Path root) throws Exception {
        var live = root.resolve("exam.git");
        var tag = "refs/tags/old";
        var request = deleteTagRequest(archiveWithTag(live, tag), tag);
        try (var archive = RepositoryArchive.open(live)) {
            var receive = new ArchivedReceivePack(archive, live, ReceivePack::new, () -> {
                throw new IllegalStateException("Write access closed");
            });
            receive.setBiDirectionalPipe(false);
            assertThatThrownBy(() -> receive.receiveWithExceptionPropagation(new ByteArrayInputStream(request), new ByteArrayOutputStream(), null))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Write access closed");
        }
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        assertThat(live).doesNotExist();
    }

    private static ObjectId archiveWithTag(Path live, String tag) throws Exception {
        ObjectId object;
        try (var git = Git.init().setDirectory(live.toFile()).setBare(true).call(); var objects = git.getRepository().newObjectInserter()) {
            object = objects.insert(Constants.OBJ_BLOB, new byte[] { 1 });
            objects.flush();
            var ref = git.getRepository().updateRef(tag);
            ref.setNewObjectId(object);
            ref.update();
        }
        assertThat(RepositoryArchive.archive(live)).isTrue();
        return object;
    }

    private static byte[] deleteTagRequest(ObjectId before, String tag) throws IOException {
        var request = new ByteArrayOutputStream();
        var packets = new PacketLineOut(request);
        packets.writeString(before.name() + " " + ObjectId.zeroId().name() + " " + tag + "\0report-status\n");
        packets.end();
        return request.toByteArray();
    }

    @Test
    void aDisconnectedOrShallowClientWithoutARefCommandLeavesTheArchiveCold(@TempDir Path root) throws Exception {
        var live = root.resolve("negotiation.git");
        try (var bare = Git.init().setDirectory(live.toFile()).setBare(true).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        try (var archive = RepositoryArchive.open(live)) {
            ArchivedReceivePack.Factory unexpectedRestore = writable -> {
                throw new AssertionError("Negotiation opened a writable repository");
            };
            var disconnected = new ArchivedReceivePack(archive, live, unexpectedRestore, null);
            disconnected.setBiDirectionalPipe(false);
            disconnected.receiveWithExceptionPropagation(InputStream.nullInputStream(), new ByteArrayOutputStream(), null);

            var shallowRequest = new ByteArrayOutputStream();
            var packets = new PacketLineOut(shallowRequest);
            packets.writeString("shallow " + ObjectId.zeroId().name() + "\n");
            packets.end();
            var shallow = new ArchivedReceivePack(archive, live, unexpectedRestore, null);
            shallow.setBiDirectionalPipe(false);
            shallow.receive(new ByteArrayInputStream(shallowRequest.toByteArray()), new ByteArrayOutputStream(), null);

            var partial = new ArchivedReceivePack(archive, live, unexpectedRestore, null);
            partial.setBiDirectionalPipe(false);
            assertThatThrownBy(() -> partial.receive(new ByteArrayInputStream(new byte[] { '0', '0' }), new ByteArrayOutputStream(), null)).isInstanceOf(EOFException.class);
        }
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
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
                return new ReceivePack(writable);
            }, null);
            assertThatThrownBy(() -> receive.receive(new ByteArrayInputStream(input.toByteArray()), new ByteArrayOutputStream(), null)).isInstanceOf(IOException.class);
            assertThat(opens.get()).isZero();
            assertThat(live).doesNotExist();
        }
    }
}

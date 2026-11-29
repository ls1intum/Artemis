package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.RefAdvertiser.PacketLineOutRefAdvertiser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.core.util.FileUtil;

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
            var receive = archived ? new ArchivedReceivePack(repository, live, StorageReceivePack::new) : new StorageReceivePack(repository);
            var advertisement = new ByteArrayOutputStream();
            receive.sendAdvertisedRefs(new PacketLineOutRefAdvertiser(new PacketLineOut(advertisement)));
            assertThat(advertisement.toString(java.nio.charset.StandardCharsets.UTF_8)).containsPattern("[\\x00 ]atomic[ \\n]");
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
            assertThat(reply.toString(java.nio.charset.StandardCharsets.UTF_8)).contains("ok refs/tags/old");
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
                var pack = new StorageReceivePack(target);
                pack.setPreReceiveHook((ignored, commands) -> commands.stream().filter(command -> names.getLast().equals(command.getRefName()))
                        .forEach(command -> command.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, "ref refused")));
                return pack;
            };
            var receive = archived ? new ArchivedReceivePack(repository, live, factory) : factory.create(repository);
            receive.setBiDirectionalPipe(false);
            var input = new ByteArrayOutputStream();
            var packets = new PacketLineOut(input);
            packets.writeString(tip.name() + " " + ObjectId.zeroId().name() + " " + names.getFirst() + "\0report-status atomic\n");
            packets.writeString(tip.name() + " " + ObjectId.zeroId().name() + " " + names.getLast() + "\n");
            packets.end();
            var reply = new ByteArrayOutputStream();
            receive.receiveWithExceptionPropagation(new ByteArrayInputStream(input.toByteArray()), reply, null);
            assertThat(reply.toString(java.nio.charset.StandardCharsets.UTF_8)).contains("ng " + names.getFirst(), "ng " + names.getLast());
        }
        assertThat(RepositoryArchive.zipPath(live).toFile().isFile()).isEqualTo(archived);
        try (var repository = archived ? RepositoryArchive.open(live) : new FileRepository(live.toFile())) {
            for (String name : names) {
                assertThat(repository.resolve(name)).isEqualTo(tip);
            }
        }
    }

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

    private enum PublicationFailure {
        LIVE_FSYNC, CREATE_ACCEPTANCE, JOURNAL_FSYNC
    }

    @ParameterizedTest
    @EnumSource(PublicationFailure.class)
    void failedDurabilityCheckRejectsAcceptedCommandBeforePostReceive(PublicationFailure fault, @TempDir Path root) throws Exception {
        Path live = root.resolve("durability.git");
        String tag = "refs/tags/old";
        ObjectId before = archiveWithTag(live, tag);
        var request = deleteTagRequest(before, tag);
        var accepted = new AtomicReference<ReceiveCommand>();
        var submitted = new AtomicInteger();
        try (var archive = RepositoryArchive.open(live)) {
            var receiver = new ArchivedReceivePack(archive, live, writable -> {
                var pack = new StorageReceivePack(writable);
                pack.setPreReceiveHook((ignored, commands) -> accepted.set(commands.iterator().next()));
                pack.setPostReceiveHook((ignored, commands) -> submitted.addAndGet(commands.size()));
                return pack;
            });
            receiver.setBiDirectionalPipe(false);
            var reply = new ByteArrayOutputStream();
            Path journal = live.resolveSibling("durability.git.archive-transition");
            Path record = journal.resolve("receive-v2-accepted");
            var failed = new AtomicBoolean();
            try (var disk = mockStatic(RepositoryArchive.class, CALLS_REAL_METHODS); var filesystem = mockStatic(Files.class, call -> {
                if (fault == PublicationFailure.CREATE_ACCEPTANCE && call.getMethod().getName().equals("move") && record.equals(call.getArgument(1))) {
                    failed.set(true);
                    throw new IOException("Could not create the acceptance record");
                }
                return call.callRealMethod();
            })) {
                Path failedPath = fault == PublicationFailure.LIVE_FSYNC ? live.resolve("HEAD") : journal;
                disk.when(() -> RepositoryArchive.force(failedPath)).thenAnswer(call -> {
                    if (accepted.get() != null && !failed.get()
                            && (fault == PublicationFailure.LIVE_FSYNC || (fault == PublicationFailure.JOURNAL_FSYNC && Files.exists(record)))) {
                        failed.set(true);
                        throw new IOException("Simulated fsync failure");
                    }
                    return call.callRealMethod();
                });
                receiver.receiveWithExceptionPropagation(new ByteArrayInputStream(request), reply, null);
                assertThat(failed.get()).isTrue();
            }
            assertThat(reply.toString(StandardCharsets.UTF_8)).contains("ng " + tag + " Could not verify durable repository publication.").doesNotContain("ok " + tag);
            assertThat(accepted.get().getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
            assertThat(accepted.get().getMessage()).contains("durable repository publication");
            assertThat(submitted.get()).isZero();
        }
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
        try (var archived = RepositoryArchive.open(live)) {
            assertThat(archived.resolve(tag)).isEqualTo(before);
            var retry = new ArchivedReceivePack(archived, live, writable -> {
                var pack = new StorageReceivePack(writable);
                pack.setPostReceiveHook((ignored, commands) -> submitted.addAndGet(commands.size()));
                return pack;
            });
            retry.setBiDirectionalPipe(false);
            var reply = new ByteArrayOutputStream();
            retry.receiveWithExceptionPropagation(new ByteArrayInputStream(request), reply, null);
            assertThat(reply.toString(StandardCharsets.UTF_8)).contains("ok " + tag);
            assertThat(submitted.get()).isOne();
        }
        try (var recovered = Git.open(live.toFile())) {
            assertThat(recovered.getRepository().exactRef(tag)).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void unconfirmedDecisionAbortsWithoutRefStatusAndRecoversTheSurvivingRename(boolean renameSurvived, @TempDir Path root) throws Exception {
        Path live = root.resolve("uncertain.git");
        Path journal = root.resolve("uncertain.git.archive-transition");
        Path accepted = journal.resolve("receive-v2-accepted");
        Path pending = journal.resolve("receive-v2-pending");
        String tag = "refs/tags/old";
        var original = archiveWithTag(live, tag);
        var request = deleteTagRequest(original, tag);
        var submitted = new AtomicInteger();
        var reply = new ByteArrayOutputStream();
        try (var cold = RepositoryArchive.open(live); var disk = mockStatic(RepositoryArchive.class, call -> {
            if (call.getMethod().getName().equals("force") && journal.equals(call.getArgument(0)) && Files.exists(accepted)) {
                throw new IOException("Could not sync the acceptance rename");
            }
            return call.callRealMethod();
        }); var filesystem = mockStatic(Files.class, call -> {
            if (call.getMethod().getName().equals("move") && accepted.equals(call.getArgument(0))) {
                throw new IOException("Could not roll back the acceptance rename");
            }
            return call.callRealMethod();
        })) {
            var pack = new ArchivedReceivePack(cold, live, writable -> {
                var receive = new StorageReceivePack(writable);
                receive.setPostReceiveHook((ignored, commands) -> submitted.addAndGet(commands.size()));
                return receive;
            });
            pack.setBiDirectionalPipe(false);
            assertThatThrownBy(() -> pack.receiveWithExceptionPropagation(new ByteArrayInputStream(request), reply, null)).isInstanceOf(IOException.class)
                    .hasMessage("Could not sync the acceptance rename");
            assertThat(reply.toString(StandardCharsets.UTF_8)).doesNotContain("ng " + tag, "ok " + tag);
            assertThat(submitted.get()).isZero();
            assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
            assertThat(live).isDirectory();
        }
        if (!renameSurvived) {
            // A crash before a directory fsync may leave the original name.
            FileUtil.publishAtomically(accepted, pending);
        }
        RepositoryArchive.recover(live);
        try (var authoritative = renameSurvived ? Git.open(live.toFile()).getRepository() : RepositoryArchive.open(live)) {
            assertThat(authoritative.resolve(tag)).isEqualTo(renameSurvived ? null : original);
        }
        assertThat(journal).doesNotExist();
    }

    @Test
    void ambiguousLegacyTwoMarkerJournalKeepsBothGenerationsFenced(@TempDir Path root) throws Exception {
        var live = root.resolve("legacy.git");
        String tag = "refs/tags/old";
        var original = archiveWithTag(live, tag);
        try (var cold = RepositoryArchive.open(live)) {
            RepositoryArchive.prepareReceive(live, cold);
            var accepted = Files.createFile(root.resolve("legacy.git.archive-transition/receive-v2-accepted"));
            assertThatThrownBy(() -> RepositoryArchive.recover(live)).isInstanceOf(IOException.class).hasMessageContaining("Indeterminate receive decision");
            assertThat(accepted).isRegularFile();
            assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
            assertThat(live).isDirectory();
            assertThat(cold.resolve(tag)).isEqualTo(original);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void receiveAndRecoveryFailuresPreserveTheirCausalOrder(boolean receiveFails, @TempDir Path root) throws Exception {
        var live = root.resolve("errors.git");
        String tag = "refs/tags/old";
        var request = deleteTagRequest(archiveWithTag(live, tag), tag);
        var receiveError = new IOException("Failed creating the writable receiver");
        var recoveryError = new IOException("Failed recovering the interrupted receive");
        try (var cold = RepositoryArchive.open(live); var disk = mockStatic(RepositoryArchive.class, CALLS_REAL_METHODS)) {
            disk.when(() -> RepositoryArchive.recover(live)).thenAnswer(call -> {
                if (Files.isDirectory(live)) {
                    throw recoveryError;
                }
                return call.callRealMethod();
            });
            var pack = new ArchivedReceivePack(cold, live, writable -> {
                if (receiveFails) {
                    throw receiveError;
                }
                var receiver = new StorageReceivePack(writable);
                receiver.setPreReceiveHook((ignored, commands) -> commands.forEach(command -> command.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON)));
                return receiver;
            });
            pack.setBiDirectionalPipe(false);
            assertThatThrownBy(() -> pack.receiveWithExceptionPropagation(new ByteArrayInputStream(request), new ByteArrayOutputStream(), null))
                    .isSameAs(receiveFails ? receiveError : recoveryError);
            if (receiveFails) {
                assertThat(receiveError.getSuppressed()).containsExactly(recoveryError);
            }
        }
        RepositoryArchive.recover(live);
        try (var cold = RepositoryArchive.open(live)) {
            assertThat(cold.resolve(tag)).isNotNull();
        }
    }

    @Test
    void acceptedRecordSelectsTheNewGenerationAfterInterruptedZipRemoval(@TempDir Path root) throws Exception {
        Path live = root.resolve("completed.git");
        String tag = "refs/tags/old";
        var request = deleteTagRequest(archiveWithTag(live, tag), tag);
        var zip = RepositoryArchive.zipPath(live);
        var journal = root.resolve("completed.git.archive-transition");
        var reply = new ByteArrayOutputStream();
        try (var cold = RepositoryArchive.open(live); var filesystem = mockStatic(Files.class, call -> {
            if (call.getMethod().getName().equals("deleteIfExists") && zip.equals(call.getArgument(0))) {
                throw new IOException("Could not unlink the old archive");
            }
            return call.callRealMethod();
        })) {
            var pack = new ArchivedReceivePack(cold, live, StorageReceivePack::new);
            pack.setBiDirectionalPipe(false);
            pack.receiveWithExceptionPropagation(new ByteArrayInputStream(request), reply, null);
            assertThat(reply.toString(StandardCharsets.UTF_8)).contains("ok " + tag);
            assertThat(journal.resolve("receive-v2-accepted")).isRegularFile();
            assertThat(journal.resolve("receive-v2-pending")).doesNotExist();
            assertThat(zip).isRegularFile();
        }
        RepositoryArchive.recover(live);
        assertThat(zip).doesNotExist();
        assertThat(journal).doesNotExist();
        try (var retained = Git.open(live.toFile())) {
            assertThat(retained.getRepository().resolve(tag)).isNull();
        }
    }

    @Test
    void retryRetainsRestoreMarkerUntilTheProjectDirectoryIsDurable(@TempDir Path root) throws Exception {
        var live = root.resolve("restored.git");
        Git.init().setBare(true).setDirectory(live.toFile()).call().close();
        var journal = Files.createDirectory(root.resolve("restored.git.archive-transition"));
        var marker = Files.createFile(journal.resolve("restore"));
        try (var disk = mockStatic(RepositoryArchive.class, CALLS_REAL_METHODS)) {
            disk.when(() -> RepositoryArchive.force(root)).thenThrow(new IOException("Could not sync the ZIP unlink"));
            assertThatThrownBy(() -> RepositoryArchive.recover(live)).isInstanceOf(IOException.class);
            assertThat(marker).isRegularFile();
        }
        RepositoryArchive.recover(live);
        assertThat(journal).doesNotExist();
        assertThat(live.resolve("HEAD")).isRegularFile();
    }

    private enum PostReceiveFailure {
        CLEANUP_FSYNC, JOURNAL_STAT, LOCK_DOWNGRADE
    }

    @ParameterizedTest
    @EnumSource(PostReceiveFailure.class)
    @Timeout(60)
    void acknowledgedReceiveDispatchesTheSubmissionEvenIfPinningFails(PostReceiveFailure fault, @TempDir Path root) throws Exception {
        var live = Files.createDirectories(root.resolve("PROJECT")).resolve("project-test.git");
        String tag = "refs/tags/old";
        var request = deleteTagRequest(archiveWithTag(live, tag), tag);
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        var submitted = new AtomicInteger();
        var failed = new AtomicBoolean();
        var reply = new ByteArrayOutputStream();
        try (var archive = RepositoryArchive.open(live);
                var disk = mockStatic(RepositoryArchive.class, CALLS_REAL_METHODS);
                var admission = mockStatic(LocalVCRepositoryStorageService.class, call -> {
                    Object result = call.callRealMethod();
                    if (fault == PostReceiveFailure.LOCK_DOWNGRADE && call.getMethod().getName().equals("transition")) {
                        return failingDowngrade((RepositoryStorageLocks.Lease) result, failed);
                    }
                    return result;
                })) {
            if (fault == PostReceiveFailure.CLEANUP_FSYNC) {
                disk.when(() -> RepositoryArchive.force(live.getParent())).thenAnswer(call -> {
                    if (Files.notExists(RepositoryArchive.zipPath(live)) && failed.compareAndSet(false, true)) {
                        throw new IOException("Simulated cleanup fsync failure");
                    }
                    return call.callRealMethod();
                });
            }
            else if (fault == PostReceiveFailure.JOURNAL_STAT) {
                disk.when(() -> RepositoryArchive.needsRecovery(live)).thenAnswer(call -> {
                    if (reply.toString(StandardCharsets.UTF_8).contains("ok " + tag) && failed.compareAndSet(false, true)) {
                        throw new IOException("Simulated journal stat failure");
                    }
                    return call.callRealMethod();
                });
            }
            var receiver = new ArchivedReceivePack(archive, live, writable -> {
                var pack = new StorageReceivePack(writable);
                pack.setPostReceiveHook((ignored, commands) -> {
                    assertThat(reply.toString(StandardCharsets.UTF_8)).contains("ok " + tag);
                    try (var accepted = LocalVCRepositoryStorageService.openRead(live)) {
                        assertThat(accepted.exactRef(tag)).isNull();
                    }
                    catch (IOException e) {
                        throw new AssertionError(e);
                    }
                    submitted.addAndGet(commands.size());
                });
                return pack;
            });
            receiver.setBiDirectionalPipe(false);
            receiver.receiveWithExceptionPropagation(new ByteArrayInputStream(request), reply, null);
            assertThat(failed.get()).isTrue();
            assertThat(submitted.get()).isOne();
            assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
        }
        finally {
            storage.stop();
        }
    }

    private static RepositoryStorageLocks.Lease failingDowngrade(RepositoryStorageLocks.Lease realLease, AtomicBoolean failed) {
        return new RepositoryStorageLocks.Lease() {

            @Override
            public void downgrade() throws IOException {
                failed.set(true);
                throw new IOException("Simulated file lock conversion failure");
            }

            @Override
            public void close() {
                realLease.close();
            }
        };
    }

    @Test
    void recoveryDiscardsAValidRefThatWasNeverAcknowledged(@TempDir Path root) throws Exception {
        Path live = root.resolve("interrupted.git");
        String tag = "refs/tags/old";
        ObjectId before = archiveWithTag(live, tag);
        try (var cold = RepositoryArchive.open(live)) {
            RepositoryArchive.prepareReceive(live, cold);
            try (var writable = Git.open(live.toFile())) {
                new StorageReceivePack(writable.getRepository()).finishRestoredPushAt(live);
                writable.tagDelete().setTags("old").call();
                assertThat(writable.getRepository().exactRef(tag)).isNull();
            }
        }
        RepositoryArchive.recover(live);
        assertThat(live).doesNotExist();
        try (var cold = RepositoryArchive.open(live)) {
            assertThat(cold.resolve(tag)).isEqualTo(before);
        }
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
            var disconnected = new ArchivedReceivePack(archive, live, unexpectedRestore);
            disconnected.setBiDirectionalPipe(false);
            disconnected.receiveWithExceptionPropagation(InputStream.nullInputStream(), new ByteArrayOutputStream(), null);

            var shallowRequest = new ByteArrayOutputStream();
            var packets = new PacketLineOut(shallowRequest);
            packets.writeString("shallow " + ObjectId.zeroId().name() + "\n");
            packets.end();
            var shallow = new ArchivedReceivePack(archive, live, unexpectedRestore);
            shallow.setBiDirectionalPipe(false);
            shallow.receive(new ByteArrayInputStream(shallowRequest.toByteArray()), new ByteArrayOutputStream(), null);

            var partial = new ArchivedReceivePack(archive, live, unexpectedRestore);
            partial.setBiDirectionalPipe(false);
            assertThatThrownBy(() -> partial.receive(new ByteArrayInputStream(new byte[] { '0', '0' }), new ByteArrayOutputStream(), null)).isInstanceOf(EOFException.class);
        }
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        assertThat(RepositoryArchive.needsRecovery(live)).isFalse();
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

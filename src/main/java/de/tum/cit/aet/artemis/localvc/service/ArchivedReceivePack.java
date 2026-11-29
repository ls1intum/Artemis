package de.tum.cit.aet.artemis.localvc.service;

import static org.eclipse.jgit.transport.GitProtocolConstants.CAPABILITY_ATOMIC;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.commons.io.input.TeeInputStream;
import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.internal.transport.parser.FirstCommand;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.PacketLineIn;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.RefAdvertiser;
import org.eclipse.jgit.transport.RefAdvertiser.PacketLineOutRefAdvertiser;
import org.eclipse.jgit.util.io.InterruptTimer;
import org.eclipse.jgit.util.io.TimeoutInputStream;
import org.eclipse.jgit.util.io.TimeoutOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Advertises from the pinned ZIP and keeps that ZIP authoritative until an accepted push changes a ref. */
final class ArchivedReceivePack extends ReceivePack {

    private static final Logger log = LoggerFactory.getLogger(ArchivedReceivePack.class);

    @FunctionalInterface
    interface Factory {

        ReceivePack create(Repository live) throws IOException;
    }

    private final Path live;

    private final Factory factory;

    ArchivedReceivePack(Repository archive, Path live, Factory factory) {
        super(archive);
        this.live = live;
        this.factory = factory;
    }

    @Override
    public void sendAdvertisedRefs(RefAdvertiser advertiser) throws IOException {
        // Commands are executed by the restored FileRepository, whose ref database supports atomic transactions.
        advertiser.advertiseCapability(CAPABILITY_ATOMIC);
        super.sendAdvertisedRefs(advertiser);
    }

    @Override
    public void receive(InputStream input, OutputStream output, OutputStream messages) throws IOException {
        receive(input, output, messages, false);
    }

    @Override
    public void receiveWithExceptionPropagation(InputStream input, OutputStream output, OutputStream messages) throws IOException {
        receive(input, output, messages, true);
    }

    private void receive(InputStream input, OutputStream output, OutputStream messages, boolean propagate) throws IOException {
        try {
            byte[] prefix = readCommand(input, output);
            if (prefix.length == 0) {
                return;
            }
            try (var exclusive = LocalVCRepositoryStorageService.transition(live)) {
                RepositoryArchive.prepareReceive(live, getRepository());
                var exclusiveReleased = new AtomicBoolean();
                try (var writable = new FileRepository(live.toFile())) {
                    var receiving = factory.create(writable);
                    if (!(receiving instanceof StorageReceivePack durable)) {
                        throw new IOException("Cold receive requires durable ref publication");
                    }
                    durable.finishRestoredPushAt(live);
                    // Auto-GC could schedule background changes beyond the lifetime of this exclusive storage generation.
                    receiving.getRepository().getConfig().setBoolean("receive", null, "autogc", false);
                    var post = receiving.getPostReceiveHook();
                    receiving.setPostReceiveHook((pack, commands) -> {
                        if (commands.stream().anyMatch(command -> !command.getOldId().equals(command.getNewId()))) {
                            try {
                                if (RepositoryArchive.needsRecovery(live)) {
                                    // Cleanup of a committed receive is pending. A nested post-hook read must be able to acquire exclusive admission to retry it.
                                    exclusive.close();
                                }
                                else {
                                    exclusive.downgrade();
                                }
                            }
                            catch (IOException e) {
                                log.warn("Could not maintain a shared pin on the accepted receive at {}", live, e);
                                exclusive.close();
                            }
                            finally {
                                // JGit has already reported success. Dispatch the submission even if the filesystem could not retain the shared pin.
                                exclusiveReleased.set(true);
                                post.onPostReceive(pack, commands);
                            }
                        }
                        else {
                            post.onPostReceive(pack, List.of());
                        }
                    });
                    receiving.setBiDirectionalPipe(false);
                    receiving.setExpectDataAfterPackFooter(isBiDirectionalPipe() || isExpectDataAfterPackFooter());
                    var replay = new BufferedInputStream(new SequenceInputStream(new ByteArrayInputStream(prefix), input));
                    if (propagate) {
                        receiving.receiveWithExceptionPropagation(replay, output, messages);
                    }
                    else {
                        receiving.receive(replay, output, messages);
                    }
                    output.flush();
                }
                finally {
                    // Only the exclusive owner may recover a rejected or interrupted receive.
                    if (!exclusiveReleased.get() && RepositoryArchive.needsRecovery(live)) {
                        RepositoryArchive.recover(live);
                    }
                }
            }
        }
        catch (UncheckedIOException e) {
            throw e.getCause();
        }
        finally {
            getRevWalk().close();
        }
    }

    private byte[] readCommand(InputStream input, OutputStream output) throws IOException {
        var timer = new InterruptTimer("archived-receive-pack");
        try {
            var timedIn = new TimeoutInputStream(input, timer);
            var timedOut = new TimeoutOutputStream(output, timer);
            int timeout = LocalVCReceivePackLimits.TIMEOUT_SECONDS * 1000;
            timedIn.setTimeout(timeout);
            timedOut.setTimeout(timeout);
            if (isBiDirectionalPipe()) {
                var packets = new PacketLineOut(timedOut);
                sendAdvertisedRefs(new PacketLineOutRefAdvertiser(packets));
                packets.flush();
            }
            var prefix = new ByteArrayOutputStream();
            var packets = new PacketLineIn(new TeeInputStream(timedIn, prefix), LocalVCReceivePackLimits.MAX_COMMAND_BYTES);
            while (true) {
                String line;
                try {
                    line = packets.readString();
                }
                catch (EOFException e) {
                    if (prefix.size() == 0) {
                        return new byte[0];
                    }
                    throw e;
                }
                if (PacketLineIn.isEnd(line)) {
                    return new byte[0];
                }
                if (line.startsWith("shallow ") && ObjectId.isId(line.substring(8))) {
                    continue;
                }
                String command = FirstCommand.fromLine(line).getLine();
                if (!command.equals("push-cert") && (command.length() < 83 || command.charAt(40) != ' ' || command.charAt(81) != ' ' || !ObjectId.isId(command.substring(0, 40))
                        || !ObjectId.isId(command.substring(41, 81)) || !Repository.isValidRefName(command.substring(82)))) {
                    throw new IOException("Invalid receive-pack ref command");
                }
                return prefix.toByteArray();
            }
        }
        finally {
            timer.terminate();
        }
    }
}

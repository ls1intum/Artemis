package de.tum.cit.aet.artemis.localvc.service;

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

import org.apache.commons.io.input.TeeInputStream;
import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.internal.transport.parser.FirstCommand;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.PacketLineIn;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.RefAdvertiser.PacketLineOutRefAdvertiser;
import org.eclipse.jgit.util.io.InterruptTimer;
import org.eclipse.jgit.util.io.TimeoutInputStream;
import org.eclipse.jgit.util.io.TimeoutOutputStream;

/** Advertises from the pinned ZIP and keeps that ZIP authoritative until an accepted push changes a ref. */
final class ArchivedReceivePack extends ReceivePack {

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
                                exclusive.downgrade();
                            }
                            catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                            post.onPostReceive(pack, commands);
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
                    // If the receive failed before the post hook, its ref state decides whether the archive remains authoritative.
                    // A successful post hook already removed the journal and downgraded the admission lease.
                    if (RepositoryArchive.needsRecovery(live)) {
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

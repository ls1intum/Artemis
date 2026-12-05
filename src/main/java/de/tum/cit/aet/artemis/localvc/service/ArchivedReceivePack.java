package de.tum.cit.aet.artemis.localvc.service;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.nio.file.Path;

import org.apache.commons.io.input.TeeInputStream;
import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.internal.transport.parser.FirstCommand;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.PacketLineIn;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.PushCertificateParser;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.RefAdvertiser.PacketLineOutRefAdvertiser;
import org.eclipse.jgit.transport.SignedPushConfig;
import org.eclipse.jgit.util.io.InterruptTimer;
import org.eclipse.jgit.util.io.TimeoutInputStream;
import org.eclipse.jgit.util.io.TimeoutOutputStream;
import org.jspecify.annotations.Nullable;

/** Advertises from the ZIP and opens the writable repository only when an authorized client sends a ref update. */
final class ArchivedReceivePack extends LocalVCReceivePackAdvertisement {

    @FunctionalInterface
    interface Factory {

        ReceivePack create(Repository live) throws IOException;
    }

    private final Path live;

    private final Factory factory;

    private final @Nullable Runnable authorizeRestore;

    ArchivedReceivePack(Repository archive, Path live, Factory factory, @Nullable Runnable authorizeRestore) {
        super(archive);
        this.live = live;
        this.factory = factory;
        this.authorizeRestore = authorizeRestore;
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
            try (var lease = LocalVCRepositoryStorageService.transition(live)) {
                if (!(getRepository() instanceof ArchivedGitRepository archive) || !archive.isGenerationAt(RepositoryArchive.zipPath(live))) {
                    throw new IOException("Repository changed since advertisement. Retry the push.");
                }
                if (authorizeRestore != null) {
                    authorizeRestore.run();
                }
                RepositoryArchive.restore(live);
                lease.downgrade();
                try (var writable = new FileRepository(live.toFile())) {
                    var receiving = factory.create(writable);
                    // Negotiation has already advertised the archived refs. Replay the commands to JGit on the restored directory.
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
            }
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
            boolean first = true;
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
                String command = first ? FirstCommand.fromLine(line).getLine() : line;
                if (first && command.equals("push-cert")) {
                    first = false;
                    new PushCertificateParser(getRepository(), getRepository().getConfig().get(SignedPushConfig.KEY)).receiveHeader(packets, !isBiDirectionalPipe());
                    continue;
                }
                first = false;
                if (command.length() < 83 || command.charAt(40) != ' ' || command.charAt(81) != ' ' || !ObjectId.isId(command.substring(0, 40))
                        || !ObjectId.isId(command.substring(41, 81)) || !Repository.isValidRefName(command.substring(82))) {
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

package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.ReceivePack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Makes the first changed push durable after publication locks are released and before JGit sends its status report. */
class StorageReceivePack extends ReceivePack {

    private static final Logger log = LoggerFactory.getLogger(StorageReceivePack.class);

    private @Nullable Path restored;

    StorageReceivePack(Repository repository) {
        super(repository);
    }

    void finishRestoredPushAt(Path live) throws IOException {
        RepositoryArchive.beginRefPublication(live);
        restored = live;
    }

    @Override
    protected final void executeCommands() {
        publishCommands();
        if (restored != null && getAllCommands().stream().anyMatch(cmd -> cmd.getResult() == ReceiveCommand.Result.OK && !cmd.getOldId().equals(cmd.getNewId()))) {
            try {
                RepositoryArchive.finishAcceptedReceive(restored);
            }
            catch (IOException | UncheckedIOException ex) {
                getAllCommands().stream().filter(cmd -> cmd.getResult() == ReceiveCommand.Result.OK)
                        .forEach(cmd -> cmd.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, "Could not verify durable repository publication."));
                if (ex instanceof UncheckedIOException uncertain) {
                    // Abort before JGit sends ref status. Its finally block must not dispatch a successful command either.
                    throw uncertain;
                }
                log.error("Could not make the received refs durable at {}", restored, ex);
            }
        }
    }

    protected void publishCommands() {
        super.executeCommands();
    }
}

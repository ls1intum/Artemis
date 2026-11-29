package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.ReceivePack;
import org.jspecify.annotations.Nullable;

/** Makes the first changed push durable after publication locks are released and before JGit sends its status report. */
class StorageReceivePack extends ReceivePack {

    private @Nullable Path restored;

    StorageReceivePack(Repository repository) {
        super(repository);
    }

    void finishRestoredPushAt(Path live) {
        restored = live;
    }

    @Override
    protected final void executeCommands() {
        publishCommands();
        if (restored != null && getAllCommands().stream().anyMatch(cmd -> cmd.getResult() == ReceiveCommand.Result.OK && !cmd.getOldId().equals(cmd.getNewId()))) {
            try {
                RepositoryArchive.finishAcceptedReceive(restored);
            }
            catch (IOException ex) {
                // JGit invokes the post hook even when executeCommands fails. A failed publication must not trigger a submission.
                getAllCommands().stream().filter(cmd -> cmd.getResult() == ReceiveCommand.Result.OK)
                        .forEach(cmd -> cmd.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, "Could not verify durable repository publication."));
                throw new UncheckedIOException(ex);
            }
        }
    }

    protected void publishCommands() {
        super.executeCommands();
    }
}

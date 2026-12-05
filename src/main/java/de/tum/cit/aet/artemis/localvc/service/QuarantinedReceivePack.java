package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.eclipse.jgit.errors.LargeObjectException;
import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.internal.submodule.SubmoduleValidator.SubmoduleValidationException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.ReceivePack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A receive pack that stores the objects of a push in a {@link PushQuarantine} and not in the repository. It checks the commands of the push before it reads the objects,
 * and it removes the objects of a push that was rejected or that broke off.
 */
public final class QuarantinedReceivePack extends ReceivePack {

    private static final Logger log = LoggerFactory.getLogger(QuarantinedReceivePack.class);

    private final PushQuarantine quarantine;

    private Consumer<Runnable> publicationGuard;

    private final BiConsumer<ReceivePack, Collection<ReceiveCommand>> checkBeforeObjects;

    private QuarantinedReceivePack(PushQuarantine quarantine, BiConsumer<ReceivePack, Collection<ReceiveCommand>> checkBeforeObjects) {
        super(quarantine.repository());
        this.quarantine = quarantine;
        this.checkBeforeObjects = checkBeforeObjects;
    }

    /**
     * Creates a receive pack for a push to the repository.
     *
     * @param repository         the repository that receives the push
     * @param checkBeforeObjects the checks that need only the commands of the push, which run before the objects are read. A command that they reject is not applied, and
     *                               when no command is left, the objects are not read at all.
     * @return the receive pack, or a plain receive pack if the repository does not store its objects in a directory
     * @throws IOException if the place for the objects cannot be created
     */
    public static ReceivePack create(Repository repository, BiConsumer<ReceivePack, Collection<ReceiveCommand>> checkBeforeObjects) throws IOException {
        if (!(repository instanceof FileRepository)) {
            return new ReceivePack(repository);
        }
        return new QuarantinedReceivePack(PushQuarantine.open(repository), checkBeforeObjects);
    }

    /**
     * Prepare an authorized HTTP or SSH push. An archived repository serves the advertisement from its ZIP.
     *
     * @param initial  repository opened for negotiation
     * @param live     canonical path for the writable bare repository
     * @param preHook  command, content and publication checks
     * @param postHook submission processing after accepted updates
     * @return receive-pack configured for the selected repository
     */
    public static ReceivePack forPush(Repository initial, Path live, LocalVCPrePushHook preHook, LocalVCPostPushHook postHook) throws IOException {
        if (RepositoryArchive.isArchived(initial)) {
            return new ArchivedReceivePack(initial, live, repo -> forPush(repo, live, preHook, postHook), () -> {
                preHook.audit().onPushReceived(LocalVCFetchPreUploadHook.headCommitOf(initial));
                preHook.localVCServletService().publishRefsAt(preHook.user(), live, () -> {
                });
            });
        }
        ReceivePack pack = LocalVCReceivePackLimits.apply(QuarantinedReceivePack.create(initial, preHook::examineBeforeObjects));
        pack.setPreReceiveHook(preHook);
        pack.setPostReceiveHook(postHook);
        return pack;
    }

    @Override
    protected void receivePackAndCheckConnectivity() throws IOException, LargeObjectException, SubmoduleValidationException {
        checkBeforeObjects.accept(this, getAllCommands());
        boolean objectsNeeded = getAllCommands().stream()
                .anyMatch(command -> command.getType() != ReceiveCommand.Type.DELETE && command.getResult() == ReceiveCommand.Result.NOT_ATTEMPTED);
        if (objectsNeeded) {
            super.receivePackAndCheckConnectivity();
        }
    }

    /** Installed by the pre-receive hook only after examining every proposed change. */
    void guardPublication(Consumer<Runnable> guard) {
        this.publicationGuard = guard;
    }

    @Override
    protected void executeCommands() {
        var commands = getAllCommands();
        if (commands.isEmpty() || commands.stream().anyMatch(command -> command.getResult() != ReceiveCommand.Result.NOT_ATTEMPTED)) {
            return;
        }
        try {
            if (publicationGuard == null) {
                throw new IllegalStateException("No authorization for publishing this push.");
            }
            publicationGuard.accept(() -> {
                try {
                    quarantine.migrate();
                }
                catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                super.executeCommands();
            });
        }
        catch (RuntimeException e) {
            log.warn("Could not publish refs in {}", getRepository().getDirectory(), e);
            String message = e instanceof UncheckedIOException ? "An error occurred while storing the push." : "Could not publish the push. Check write access to the repository.";
            commands.stream().filter(command -> command.getResult() == ReceiveCommand.Result.NOT_ATTEMPTED)
                    .forEach(command -> command.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, message));
        }
    }

    @Override
    public void receive(InputStream input, OutputStream messages, OutputStream errors) throws IOException {
        try {
            quarantine.prepare();
            super.receive(input, messages, errors);
        }
        finally {
            quarantine.close();
        }
    }

    @Override
    public void receiveWithExceptionPropagation(InputStream input, OutputStream messages, OutputStream errors) throws IOException {
        try {
            quarantine.prepare();
            super.receiveWithExceptionPropagation(input, messages, errors);
        }
        finally {
            quarantine.close();
        }
    }
}

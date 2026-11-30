package de.tum.cit.aet.artemis.localvc.service;

import java.io.Closeable;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.apache.commons.io.IOUtils;
import org.apache.commons.io.function.IORunnable;
import org.eclipse.jgit.api.CloneCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.PushCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.TransportException;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.BasePackFetchConnection;
import org.eclipse.jgit.transport.BasePackPushConnection;
import org.eclipse.jgit.transport.FetchConnection;
import org.eclipse.jgit.transport.PackTransport;
import org.eclipse.jgit.transport.PushConnection;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.transport.TransportProtocol;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.UploadPack;
import org.jspecify.annotations.Nullable;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;
import org.springframework.security.core.context.SecurityContextHolder;

/** JGit transport used only by trusted server-side working copies, including copies created before archival was enabled. */
final class LocalVCStorageTransport extends Transport implements PackTransport {

    private static final String SCHEME = "artemis-localvc";

    static final TransportProtocol PROTOCOL = new TransportProtocol() {

        @Override
        public String getName() {
            return "Artemis repository storage";
        }

        @Override
        public Set<String> getSchemes() {
            return java.util.Collections.singleton(SCHEME);
        }

        @Override
        public Set<URIishField> getRequiredFields() {
            return EnumSet.of(URIishField.PATH);
        }

        @Override
        public Transport open(URIish uri, Repository local, String remoteName) throws TransportException {
            final Path path;
            try {
                path = filePath(uri);
            }
            catch (IllegalArgumentException e) {
                throw new TransportException(uri, "Invalid LocalVC repository path", e);
            }
            if (path.getFileName() == null || !path.isAbsolute() || !path.normalize().equals(path) || !LocalVCRepositoryStorageService.managed(path)
                    || !path.getFileName().toString().endsWith(".git") || Files.isSymbolicLink(path.getParent()) || Files.isSymbolicLink(path)) {
                throw new TransportException(uri, "Invalid LocalVC repository path");
            }
            return local == null ? new LocalVCStorageTransport(uri, path) : new LocalVCStorageTransport(local, uri, path);
        }

        @Override
        public Transport open(URIish uri) throws TransportException {
            return open(uri, null, null);
        }
    };

    private static final ScopedValue<Publication> PUBLICATION = ScopedValue.newInstance();

    // Existing checkouts can still use file:// URLs. Intercept only the exact
    // trusted checkout and destination of the synchronous push; ordinary JGit file transports remain untouched.
    private static final TransportProtocol GUARDED_FILE = new TransportProtocol() {

        @Override
        public String getName() {
            return "Artemis authorized working-copy push";
        }

        @Override
        public boolean canHandle(URIish uri, Repository local, String remoteName) {
            return PUBLICATION.isBound() && "file".equals(uri.getScheme()) && PUBLICATION.get().matches(local, uri);
        }

        @Override
        public Transport open(URIish uri, Repository local, String remoteName) throws TransportException {
            if (!canHandle(uri, local, remoteName)) {
                throw new TransportException(uri, "Unrecognized local publication destination");
            }
            return new LocalVCStorageTransport(local, uri, PUBLICATION.get().path());
        }
    };

    static {
        Transport.register(GUARDED_FILE);
    }

    private record Publication(Repository checkout, Path path, Consumer<Runnable> guard) {

        boolean matches(Repository local, URIish target) {
            try {
                return local == checkout && path != null && target.getPath() != null && path.equals(filePath(target).normalize());
            }
            catch (IllegalArgumentException e) {
                return false;
            }
        }
    }

    static String scopedPush(Repository checkout, URI destination, Consumer<Runnable> guard, WorkingCopyCommit.Commit push) throws GitAPIException {
        var failure = new AtomicReference<RuntimeException>();
        var context = SecurityContextHolder.getContext();
        Consumer<Runnable> reauthorize = refs -> new DelegatingSecurityContextRunnable(() -> {
            try {
                guard.accept(refs);
            }
            catch (RuntimeException e) {
                failure.set(e);
                throw e;
            }
        }, context).run();
        var path = destination == null ? null : Path.of(URI.create("file:" + destination.getRawSchemeSpecificPart())).normalize();
        String result;
        try {
            result = ScopedValue.where(PUBLICATION, new Publication(checkout, path, reauthorize)).call(push::run);
        }
        catch (GitAPIException | RuntimeException e) {
            if (failure.get() == null) {
                throw e;
            }
            throw failure.get();
        }
        // Git can return normally with the denial encoded as a rejected ref status.
        if (failure.get() != null) {
            throw failure.get();
        }
        return result;
    }

    static void cloneCheckout(CloneCommand clone, String uri, Path directory, String branch, boolean selectBranch) throws GitAPIException, IOException {
        clone.setURI(uri).setDirectory(directory.toFile()).setTransportConfigCallback(_ -> {
            // The first fetch must finish GC before callers can copy or delete this checkout.
            try (var checkout = Git.open(directory.toFile())) {
                var config = checkout.getRepository().getConfig();
                config.setBoolean(ConfigConstants.CONFIG_GC_SECTION, null, ConfigConstants.CONFIG_KEY_AUTODETACH, false);
                config.save();
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        if (selectBranch) {
            clone.setBranch(branch);
        }
        AbstractGitService.cloneWithoutSymbolicLinks(clone);
    }

    static PushCommand pushCommand(Git git) {
        var command = git.push();
        if (PUBLICATION.isBound()) {
            command.setTransportConfigCallback(LocalVCStorageTransport::verifyGuardedTransport);
        }
        return command;
    }

    static void verifyGuardedTransport(Transport transport) {
        if (!(transport instanceof LocalVCStorageTransport local) || !PUBLICATION.get().matches(local.local, local.getURI())) {
            throw new IllegalStateException("Cannot apply repository publication authorization to this destination");
        }
    }

    private final Path live;

    private Transport delegate;

    private RepositoryStorageLocks.Lease lease;

    private LocalVCStorageTransport(Repository local, URIish uri, Path live) {
        super(local, uri);
        this.live = live;
    }

    private LocalVCStorageTransport(URIish uri, Path live) {
        super(uri);
        this.live = live;
    }

    static URI uri(Path path) {
        URI file = path.toAbsolutePath().normalize().toUri();
        return LocalVCRepositoryStorageService.managed(path) ? URI.create(SCHEME + ":" + file.getRawSchemeSpecificPart()) : file;
    }

    private static Path filePath(URIish uri) {
        String path = uri.getPath();
        if (path == null || path.isEmpty()) {
            throw new IllegalArgumentException("Missing LocalVC repository path");
        }
        // A provider may represent names that cannot be decoded as a Java string. Keep the original escapes of generated file URIs.
        if (!path.equals(uri.getRawPath())) {
            try {
                URI file = new URI(uri.setScheme("file").toString());
                if (file.getRawQuery() == null && file.getRawFragment() == null) {
                    return Path.of(file);
                }
            }
            catch (URISyntaxException ignored) {
                // URIish also accepts names with literal spaces. Construct a file URI from their path components below.
            }
        }
        // URIish removes the leading slash of a drive-letter or tilde path when parsing an absolute URI.
        if (!path.startsWith("/") && (path.startsWith("~") || path.length() >= 3 && path.charAt(1) == ':' && path.charAt(2) == '/')) {
            path = "/" + path;
        }
        try {
            return Path.of(new URI("file", uri.getHost(), path, null));
        }
        catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid LocalVC file URI", e);
        }
    }

    private Transport fileTransport() throws Exception {
        if (delegate == null) {
            URIish file = new URIish(live.toUri().toString());
            delegate = local == null ? Transport.open(file) : Transport.open(local, file);
        }
        return delegate;
    }

    @Override
    public FetchConnection openFetch() throws TransportException {
        try {
            if (lease == null) {
                lease = LocalVCRepositoryStorageService.admit(live);
            }
            boolean archived = LocalVCRepositoryStorageService.archived(live, lease);
            if (!archived && !(PUBLICATION.isBound() && PUBLICATION.get().matches(local, uri))) {
                return fileTransport().openFetch();
            }
            // A failed force-with-lease can fetch the origin to reset its checkout before leaving the scope.
            try (var repository = openProtocolRepository(archived)) {
                return new VirtualFetch(this, repository);
            }
        }
        catch (Exception e) {
            close();
            throw new TransportException(uri, "Could not fetch the LocalVC repository", e);
        }
    }

    @Override
    public PushConnection openPush() throws TransportException {
        try {
            if (lease == null) {
                lease = LocalVCRepositoryStorageService.admit(live);
            }
            boolean archived = LocalVCRepositoryStorageService.archived(live, lease);
            if (!archived && !PUBLICATION.isBound()) {
                return fileTransport().openPush();
            }
            if (PUBLICATION.isBound()) {
                verifyGuardedTransport(this);
            }
            try (var repository = openProtocolRepository(archived)) {
                return new VirtualPush(this, repository, PUBLICATION.isBound() ? PUBLICATION.get().guard() : null, archived);
            }
        }
        catch (Exception e) {
            close();
            throw new TransportException(uri, "Could not push to the LocalVC repository", e);
        }
    }

    private Repository openProtocolRepository(boolean archived) throws IOException {
        if (!archived) {
            return LocalVCRepositoryStorageService.openRead(live);
        }
        var snapshot = LocalVCRepositoryStorageService.openDetachedArchive(live, lease);
        lease = null;
        return snapshot;
    }

    @Override
    public void close() {
        try {
            if (delegate != null) {
                delegate.close();
                delegate = null;
            }
        }
        finally {
            if (lease != null) {
                lease.close();
                lease = null;
            }
        }
    }

    /** Bounded pipes connect JGit’s ordinary negotiation to the read-only repository on a virtual thread. */
    private record ProtocolStreams(PipedInputStream input, PipedOutputStream output) implements Closeable {

        ProtocolStreams() {
            this(new PipedInputStream(65536), new PipedOutputStream());
        }

        @Override
        public void close() throws IOException {
            IOUtils.close(output, input);
        }

        private void serve(Repository repository, Path live, boolean push, Consumer<Runnable> guard, boolean archived) throws IOException {
            if (push) {
                ArchivedReceivePack.Factory factory = destination -> {
                    if (guard == null) {
                        return new ReceivePack(destination);
                    }
                    ReceivePack receive = QuarantinedReceivePack.create(destination, (pack, commands) -> {
                    });
                    if (!(receive instanceof QuarantinedReceivePack quarantined)) {
                        throw new IOException("Guarded local publication requires a file repository");
                    }
                    quarantined.guardPublication(guard);
                    return quarantined;
                };
                var receiver = archived ? new ArchivedReceivePack(repository, live, factory, guard == null ? null : () -> guard.accept(() -> {
                })) : factory.create(repository);
                try {
                    receiver.receive(input, output, null);
                }
                finally {
                    receiver.getRevWalk().close();
                }
            }
            else {
                try (var upload = new UploadPack(repository)) {
                    upload.upload(input, output, null);
                }
            }
        }
    }

    /** The connection owns both ends until the worker starts, then owns only its client end. */
    private static final class ProtocolPipe implements Closeable {

        private final ProtocolStreams client = new ProtocolStreams();

        private @Nullable ProtocolStreams server = new ProtocolStreams();

        void startServer(Repository repository, Path live, boolean push, Consumer<Runnable> guard, boolean archived) throws IOException {
            var worker = server;
            if (worker == null) {
                throw new IllegalStateException("The Git protocol worker has already started");
            }
            client.output().connect(worker.input());
            worker.output().connect(client.input());
            repository.incrementOpen();
            try {
                Thread.startVirtualThread(() -> {
                    try (repository; worker) {
                        worker.serve(repository, live, push, guard, archived);
                    }
                    catch (IOException ignored) {
                        // Closing the pipes propagates a failed transfer or cancelled client to the other end.
                    }
                });
            }
            catch (RuntimeException | Error failure) {
                repository.close();
                throw failure;
            }
            server = null;
        }

        @Override
        public void close() throws IOException {
            // Initialization failure also closes the endpoints that never reached a worker.
            IOUtils.close(client, server);
        }
    }

    private static void initializeConnection(IORunnable initialize, Runnable close) throws IOException {
        boolean connected = false;
        try {
            initialize.run();
            connected = true;
        }
        finally {
            if (!connected) {
                close.run();
            }
        }
    }

    private static final class VirtualFetch extends BasePackFetchConnection {

        private final ProtocolPipe pipe = new ProtocolPipe();

        VirtualFetch(LocalVCStorageTransport transport, Repository repository) throws IOException {
            super(transport);
            initializeConnection(() -> {
                pipe.startServer(repository, transport.live, false, null, true);
                init(pipe.client.input(), pipe.client.output());
                readAdvertisedRefs();
            }, this::close);
        }

        @Override
        public void close() {
            try {
                super.close();
            }
            finally {
                IOUtils.closeQuietly(pipe);
            }
        }
    }

    private static final class VirtualPush extends BasePackPushConnection {

        private final ProtocolPipe pipe = new ProtocolPipe();

        VirtualPush(LocalVCStorageTransport transport, Repository repository, Consumer<Runnable> guard, boolean archived) throws IOException {
            super(transport);
            initializeConnection(() -> {
                pipe.startServer(repository, transport.live, true, guard, archived);
                init(pipe.client.input(), pipe.client.output());
                readAdvertisedRefs();
            }, this::close);
        }

        @Override
        public void close() {
            try {
                super.close();
            }
            finally {
                IOUtils.closeQuietly(pipe);
            }
        }
    }
}

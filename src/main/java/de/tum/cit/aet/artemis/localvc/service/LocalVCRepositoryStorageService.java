package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.Transport;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Opens authoritative LocalVC repositories, and serializes changes of their on-disk representation. */
@Lazy(false)
@Service
@Profile("localvc | core")
public class LocalVCRepositoryStorageService {

    // Internal file transports and JGit handles can outlive the Spring method that opened them.
    private static final ConcurrentHashMap<Path, RegisteredVolume> VOLUMES = new ConcurrentHashMap<>();

    private final Path root;

    private record RegisteredVolume(Path physicalRoot, RepositoryStorageLocks locks, Map<Path, Integer> registrations) {
    }

    public LocalVCRepositoryStorageService(@Value("${artemis.version-control.local-vcs-repo-path:./local-vcs-repos}") Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @PostConstruct
    void start() {
        Path physical;
        try {
            physical = physicalRoot(root);
        }
        catch (IOException e) {
            throw new UncheckedIOException("Cannot identify the LocalVC repository volume at " + root, e);
        }
        synchronized (VOLUMES) {
            var existing = VOLUMES.get(root);
            if (existing != null && !existing.physicalRoot().equals(physical)) {
                throw new IllegalStateException("LocalVC volume changed while still serving " + root);
            }
            if (VOLUMES.isEmpty()) {
                Transport.register(LocalVCStorageTransport.PROTOCOL);
            }
            var volume = VOLUMES.computeIfAbsent(physical, path -> new RegisteredVolume(path, new RepositoryStorageLocks(path), new HashMap<>()));
            VOLUMES.put(root, volume);
            volume.registrations().merge(root, 1, Integer::sum);
        }
    }

    // Resolve configured mount aliases once, including aliases in the parent of a volume that has not been created yet.
    private static Path physicalRoot(Path path) throws IOException {
        try {
            return path.toRealPath();
        }
        catch (NoSuchFileException e) {
            if (Files.isSymbolicLink(path)) {
                return physicalRoot(path.resolveSibling(Files.readSymbolicLink(path)).normalize());
            }
            if (path.getParent() == null) {
                throw e;
            }
            return physicalRoot(path.getParent()).resolve(path.getFileName());
        }
    }

    @PreDestroy
    void stop() throws IOException {
        synchronized (VOLUMES) {
            var volume = VOLUMES.get(root);
            int count = volume.registrations().get(root);
            if (count > 1) {
                volume.registrations().put(root, count - 1);
                return;
            }
            if (volume.registrations().size() == 1) {
                volume.locks().close();
                VOLUMES.remove(volume.physicalRoot());
            }
            volume.registrations().remove(root);
            if (!root.equals(volume.physicalRoot())) {
                VOLUMES.remove(root);
            }
            if (VOLUMES.isEmpty()) {
                Transport.unregister(LocalVCStorageTransport.PROTOCOL);
            }
        }
    }

    static RepositoryStorageLocks.Lease admit(Path live) throws IOException {
        var locks = locks(live);
        if (locks == null) {
            return RepositoryStorageLocks.UNGUARDED;
        }
        while (true) {
            var pin = locks.admit(live);
            try {
                if (!pin.needsRecovery(live)) {
                    return pin;
                }
            }
            catch (IOException | RuntimeException e) {
                pin.close();
                throw e;
            }
            pin.close();
            try (var ignored = locks.transition(live)) {
                RepositoryArchive.recover(live);
            }
        }
    }

    /** A refusal audit may read an idle, stable live HEAD without waiting for foreground work or driving journal recovery. */
    static RepositoryStorageLocks.@Nullable Lease tryAdmitForAudit(Path live) throws IOException {
        var locks = locks(live);
        return locks == null ? RepositoryStorageLocks.UNGUARDED : locks.tryAdmit(live);
    }

    static RepositoryStorageLocks.Lease transition(Path live) throws IOException {
        var locks = locks(live);
        return locks == null ? RepositoryStorageLocks.UNGUARDED : locks.transition(live);
    }

    static RepositoryStorageLocks.Lease admitCreation(Path live) throws IOException {
        // The first repository on a fresh installation also provisions the volume that holds the lock file.
        Files.createDirectories(live.toAbsolutePath().normalize().getParent().getParent());
        return transition(live);
    }

    static RepositoryStorageLocks.Lease deleteProject(Path project) throws IOException {
        var volume = VOLUMES.get(project.toAbsolutePath().normalize().getParent());
        return volume == null ? RepositoryStorageLocks.UNGUARDED : volume.locks().deleteProject(project);
    }

    static boolean managed(Path live) {
        Path parent = live.toAbsolutePath().normalize().getParent();
        return parent != null && parent.getParent() != null && VOLUMES.containsKey(parent.getParent());
    }

    private static RepositoryStorageLocks locks(Path live) {
        var volume = VOLUMES.get(live.toAbsolutePath().normalize().getParent().getParent());
        return volume == null ? null : volume.locks();
    }

    /**
     * Archives an eligible repository while holding its exclusive storage lease. Foreground access can cancel staging.
     *
     * @param uri           the candidate repository on this volume
     * @param stillEligible checks current eligibility and the maintenance window before publication
     * @return whether the live repository was converted to an archive
     * @throws IOException if storage cannot be accessed or verified
     */
    public boolean archiveIfIdle(LocalVCRepositoryUri uri, BooleanSupplier stillEligible) throws IOException {
        Path live = uri.getLocalRepositoryPath(root).normalize();
        if (!live.startsWith(root) || live.getNameCount() != root.getNameCount() + 2) {
            return false;
        }
        // The historical scan revisits old IDs. A stable cold repository requires neither a volume lock, a ZIP probe nor an eligibility callback.
        if (!directoryPresent(live) && !RepositoryArchive.needsRecovery(live)) {
            return false;
        }
        if (!directoryPresent(live.getParent())) {
            return false;
        }
        var volume = locks(live);
        try (var lease = volume.tryTransition(live)) {
            if (lease == null) {
                return false;
            }
            RepositoryArchive.recover(live);
            return directoryPresent(live) && RepositoryArchive.archive(live, stillEligible, () -> volume.hasWaitingAccess(live));
        }
    }

    private static boolean directoryPresent(Path path) throws IOException {
        try {
            if (!Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory()) {
                throw new IOException("Expected a repository directory at " + path);
            }
            return true;
        }
        catch (NoSuchFileException ignored) {
            return false;
        }
    }

    static boolean archived(Path live) {
        return Files.notExists(live, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(RepositoryArchive.zipPath(live), LinkOption.NOFOLLOW_LINKS);
    }

    static boolean archived(Path live, RepositoryStorageLocks.Lease pin) {
        return !pin.isLiveDirectory(live) && archived(live);
    }

    static RepositoryStorageLocks.Lease admitWrite(Path live) throws IOException {
        while (true) {
            var pin = admit(live);
            try {
                if (!archived(live, pin)) {
                    return pin;
                }
            }
            catch (RuntimeException e) {
                pin.close();
                throw e;
            }
            pin.close();
            try (var ignored = transition(live)) {
                RepositoryArchive.recover(live);
                if (archived(live)) {
                    RepositoryArchive.restore(live);
                }
            }
        }
    }

    /**
     * Open a live or archived repository for historical reads.
     *
     * @param live canonical path of the bare repository
     * @return repository handle whose caller must close it
     */
    public static Repository openRead(Path live) throws IOException {
        var lease = admit(live);
        try {
            if (lease.isLiveDirectory(live)) {
                return openLive(live, lease);
            }
            if (!archived(live) || !Files.isDirectory(live.getParent(), LinkOption.NOFOLLOW_LINKS)) {
                throw new NoSuchFileException(live.toString());
            }
            return openDetachedArchive(live, lease);
        }
        catch (IOException | RuntimeException e) {
            lease.close();
            throw e;
        }
    }

    static Repository openDetachedArchive(Path live, RepositoryStorageLocks.Lease lease) throws IOException {
        try (var archive = RepositoryArchive.open(live)) {
            lease.close();
            // The caller owns one reference after the archive has detached from storage admission.
            archive.incrementOpen();
            return archive;
        }
    }

    private static Repository openLive(Path live, RepositoryStorageLocks.Lease lease) throws IOException {
        return new FileRepository(live.toFile()) {

            @Override
            protected void doClose() {
                try {
                    super.doClose();
                }
                finally {
                    lease.close();
                }
            }
        };
    }
}

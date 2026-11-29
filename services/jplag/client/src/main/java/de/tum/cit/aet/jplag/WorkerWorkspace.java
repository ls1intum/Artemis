package de.tum.cit.aet.jplag;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.regex.Pattern;

/** A worker keeps exclusive ownership of its scratch directory across broker reconnects. */
public final class WorkerWorkspace implements AutoCloseable {

    private static final Pattern JOB_DIRECTORY = Pattern.compile("jplag-worker-[0-9]+");
    private final Path directory;
    private final FileLock lock;

    private WorkerWorkspace(Path directory, FileLock lock) {
        this.directory = directory;
        this.lock = lock;
    }

    /** With a configured volume, reclaim job directories left by a terminated worker before accepting work. */
    public static WorkerWorkspace open(Path root) throws IOException {
        if (root == null) {
            return new WorkerWorkspace(Files.createTempDirectory("jplag-workspace-"), null);
        }
        Path directory = Files.createDirectories(root.resolve("jplag-jobs"));
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("JPlag scratch must be a local directory");
        }
        var channel = FileChannel.open(directory.resolve(".worker.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        try {
            var lock = channel.tryLock();
            if (lock == null) {
                throw new IOException("Another JPlag worker owns this scratch directory");
            }
            try (var entries = Files.newDirectoryStream(directory)) {
                for (var entry : entries) {
                    if (JOB_DIRECTORY.matcher(entry.getFileName().toString()).matches() && Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                        SourceArchive.deleteTree(entry);
                    }
                }
            }
            return new WorkerWorkspace(directory, lock);
        }
        catch (OverlappingFileLockException e) {
            channel.close();
            throw new IOException("Another JPlag worker owns this scratch directory", e);
        }
        catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    public Path directory() {
        return directory;
    }

    @Override
    public void close() throws IOException {
        if (lock == null) {
            SourceArchive.deleteTree(directory);
        }
        else {
            lock.channel().close();
        }
    }
}

package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.READ;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.eclipse.jgit.errors.ConfigInvalidException;
import org.eclipse.jgit.internal.storage.dfs.DfsObjDatabase;
import org.eclipse.jgit.internal.storage.dfs.DfsOutputStream;
import org.eclipse.jgit.internal.storage.dfs.DfsPackDescription;
import org.eclipse.jgit.internal.storage.dfs.DfsReaderOptions;
import org.eclipse.jgit.internal.storage.dfs.DfsRefDatabase;
import org.eclipse.jgit.internal.storage.dfs.DfsRepository;
import org.eclipse.jgit.internal.storage.dfs.DfsRepositoryBuilder;
import org.eclipse.jgit.internal.storage.dfs.DfsRepositoryDescription;
import org.eclipse.jgit.internal.storage.dfs.ReadableChannel;
import org.eclipse.jgit.internal.storage.pack.PackExt;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectIdRef;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefDatabase;
import org.eclipse.jgit.lib.ReflogReader;
import org.eclipse.jgit.lib.SymbolicRef;
import org.eclipse.jgit.util.RefList;

/**
 * A read-only JGit repository that serves a bare repository directly from its archive, see {@link RepositoryArchive}.
 * The pack files are stored uncompressed in the ZIP, so each pack is read as a slice of the ZIP file without extracting anything.
 */
final class ArchivedGitRepository extends DfsRepository {

    private static final String READ_ONLY = "An archived repository is read-only";

    private final FileChannel channel;

    private final Objects objects;

    private final References references;

    private static final class Builder extends DfsRepositoryBuilder<Builder, ArchivedGitRepository> {

        @Override
        public ArchivedGitRepository build() {
            throw new UnsupportedOperationException("Use ArchivedGitRepository.open");
        }
    }

    static ArchivedGitRepository open(Path zipPath) throws IOException {
        return new ArchivedGitRepository(zipPath);
    }

    private ArchivedGitRepository(Path zipPath) throws IOException {
        // An anonymous description keeps the JGit block cache of one archive separate from every other archive and from a later archive of the same name.
        super(new Builder().setBare().setRepositoryDescription(new DfsRepositoryDescription()));
        Map<String, ZipArchiveEntry> entries = RepositoryArchive.readEntries(zipPath);
        try (var zip = ZipFile.builder().setPath(zipPath).get()) {
            getConfig().fromText(new String(zip.getInputStream(entries.get(RepositoryArchive.CONFIG)).readAllBytes(), UTF_8));
            this.references = new References(new String(zip.getInputStream(entries.get(RepositoryArchive.HEAD)).readAllBytes(), UTF_8),
                    entries.containsKey(RepositoryArchive.PACKED_REFS) ? new String(zip.getInputStream(entries.get(RepositoryArchive.PACKED_REFS)).readAllBytes(), UTF_8) : "");
        }
        catch (ConfigInvalidException e) {
            throw new IOException("Invalid git config in the archive " + zipPath, e);
        }
        this.objects = new Objects(entries);
        this.channel = FileChannel.open(zipPath, READ);
    }

    @Override
    public DfsObjDatabase getObjectDatabase() {
        return objects;
    }

    @Override
    public RefDatabase getRefDatabase() {
        return references;
    }

    @Override
    protected void doClose() {
        super.doClose();
        try {
            channel.close();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The refs of the archive: the symbolic HEAD from the HEAD file and all other refs from packed-refs. */
    private final class References extends DfsRefDatabase {

        private final RefCache refs;

        References(String head, String packedRefs) throws IOException {
            super(ArchivedGitRepository.this);
            var all = new RefList.Builder<Ref>();
            for (String line : packedRefs.split("\n")) {
                // Lines starting with # are the header, lines starting with ^ the peeled value of the previous tag
                if (line.isBlank() || line.startsWith("#") || line.startsWith("^")) {
                    continue;
                }
                int space = line.indexOf(' ');
                if (space != Constants.OBJECT_ID_STRING_LENGTH || !ObjectId.isId(line.substring(0, space))) {
                    throw new IOException("Invalid line in packed-refs: " + line);
                }
                all.add(new ObjectIdRef.Unpeeled(Ref.Storage.PACKED, line.substring(space + 1).trim(), ObjectId.fromString(line.substring(0, space))));
            }
            var symbolic = new RefList.Builder<Ref>();
            var headText = head.trim();
            if (headText.startsWith("ref: ")) {
                var target = headText.substring("ref: ".length()).trim();
                all.sort();
                Ref targetRef = all.toRefList().get(target);
                var resolved = new SymbolicRef(Constants.HEAD, targetRef != null ? targetRef : new ObjectIdRef.Unpeeled(Ref.Storage.NEW, target, null));
                all.add(resolved);
                symbolic.add(resolved);
            }
            else if (ObjectId.isId(headText)) {
                all.add(new ObjectIdRef.Unpeeled(Ref.Storage.PACKED, Constants.HEAD, ObjectId.fromString(headText)));
            }
            else {
                throw new IOException("Invalid HEAD in the archive");
            }
            all.sort();
            symbolic.sort();
            this.refs = new RefCache(all.toRefList(), symbolic.toRefList());
        }

        @Override
        protected RefCache scanAllRefs() {
            return refs;
        }

        @Override
        public ReflogReader getReflogReader(Ref ref) {
            throw new UnsupportedOperationException(READ_ONLY);
        }

        @Override
        protected boolean compareAndPut(Ref oldRef, Ref newRef) throws IOException {
            throw new IOException(READ_ONLY);
        }

        @Override
        protected boolean compareAndRemove(Ref oldRef) throws IOException {
            throw new IOException(READ_ONLY);
        }
    }

    private final class Objects extends DfsObjDatabase {

        private final Map<String, ZipArchiveEntry> entries;

        private final List<DfsPackDescription> packs = new ArrayList<>();

        Objects(Map<String, ZipArchiveEntry> entries) throws IOException {
            super(ArchivedGitRepository.this, new DfsReaderOptions());
            this.entries = entries;
            for (var name : entries.keySet()) {
                if (name.endsWith(".pack")) {
                    var pack = new DfsPackDescription(getDescription(), name.substring(RepositoryArchive.PACK_DIRECTORY.length(), name.length() - ".pack".length()),
                            PackSource.INSERT);
                    for (var ext : List.of(PackExt.PACK, PackExt.INDEX)) {
                        var entry = entries.get(RepositoryArchive.PACK_DIRECTORY + pack.getFileName(ext));
                        if (entry == null) {
                            throw new IOException("The archive misses " + pack.getFileName(ext));
                        }
                        pack.addFileExt(ext);
                        pack.setFileSize(ext, entry.getSize());
                    }
                    packs.add(pack);
                }
            }
        }

        @Override
        public long getApproximateObjectCount() {
            return -1;
        }

        @Override
        protected List<DfsPackDescription> listPacks() {
            return packs;
        }

        @Override
        protected ReadableChannel openFile(DfsPackDescription pack, PackExt ext) throws IOException {
            var entry = entries.get(RepositoryArchive.PACK_DIRECTORY + pack.getFileName(ext));
            if (entry == null) {
                throw new FileNotFoundException(pack.getFileName(ext));
            }
            return new Slice(entry.getDataOffset(), entry.getSize());
        }

        @Override
        protected DfsPackDescription newPack(PackSource source) throws IOException {
            throw new IOException(READ_ONLY);
        }

        @Override
        protected DfsOutputStream writeFile(DfsPackDescription pack, PackExt ext) throws IOException {
            throw new IOException(READ_ONLY);
        }

        @Override
        protected void commitPackImpl(Collection<DfsPackDescription> add, Collection<DfsPackDescription> remove) throws IOException {
            throw new IOException(READ_ONLY);
        }

        @Override
        protected void rollbackPack(Collection<DfsPackDescription> pack) {
            // Nothing can be written, so there is nothing to roll back
        }
    }

    /** A pack file of the archive: the part of the ZIP file that holds the stored entry. */
    private final class Slice implements ReadableChannel {

        private final long start;

        private final long length;

        private long position;

        private boolean open = true;

        Slice(long start, long length) {
            this.start = start;
            this.length = length;
        }

        @Override
        public int read(ByteBuffer target) throws IOException {
            if (position >= length) {
                return -1;
            }
            int limit = target.limit();
            target.limit(target.position() + (int) Math.min(target.remaining(), length - position));
            try {
                int read = channel.read(target, start + position);
                if (read < 0) {
                    throw new IOException("The archive is truncated");
                }
                position += read;
                return read;
            }
            finally {
                target.limit(limit);
            }
        }

        @Override
        public int blockSize() {
            return 0;
        }

        @Override
        public void setReadAheadBytes(int bytes) {
            // The operating system reads ahead on the shared file channel
        }

        @Override
        public long position() {
            return position;
        }

        @Override
        public void position(long newPosition) {
            position = newPosition;
        }

        @Override
        public long size() {
            return length;
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            open = false;
        }
    }
}

package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.READ;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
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
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectIdRef;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefDatabase;
import org.eclipse.jgit.lib.ReflogReader;
import org.eclipse.jgit.lib.SymbolicRef;
import org.eclipse.jgit.util.RawParseUtils;
import org.eclipse.jgit.util.RefList;

/** An immutable JGit DFS repository. Each pack channel is a slice of a pinned ZIP file descriptor. */
final class ArchivedGitRepository extends DfsRepository {

    private final FileChannel channel;

    private final Object fileKey;

    private final Objects objects;

    private final Map<String, byte[]> reflogDigests;

    private final References references;

    private final Runnable onClose;

    private final AtomicBoolean closed = new AtomicBoolean();

    private static final class Builder extends DfsRepositoryBuilder<Builder, ArchivedGitRepository> {

        @Override
        public ArchivedGitRepository build() {
            throw new UnsupportedOperationException("Use open(Path, Runnable)");
        }
    }

    static ArchivedGitRepository open(Path path, Runnable onClose) throws IOException {
        return new ArchivedGitRepository(path, onClose);
    }

    private ArchivedGitRepository(Path path, Runnable onClose) throws IOException {
        // An anonymous description keeps the JGit block cache isolated even across deletion and reuse of a repository name.
        super(new Builder().setBare().setRepositoryDescription(new DfsRepositoryDescription()));
        this.onClose = onClose;
        try (var contents = ArchiveContents.open(path)) {
            byte[] config = contents.metadata(ArchiveContents.TREE + "config");
            boolean utf8Bom = config.length >= 3 && config[0] == (byte) 0xef && config[1] == (byte) 0xbb && config[2] == (byte) 0xbf;
            getConfig().fromText(utf8Bom ? RawParseUtils.decode(UTF_8, config, 3, config.length) : RawParseUtils.decode(config));
            this.reflogDigests = contents.reflogDigests();
            this.objects = new Objects(contents.entries());
            this.references = new References(contents.metadata(ArchiveContents.REFS));
        }
        catch (ConfigInvalidException e) {
            throw new IOException("Invalid archived Git config", e);
        }
        this.fileKey = java.nio.file.Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class, java.nio.file.LinkOption.NOFOLLOW_LINKS).fileKey();
        // The caller pins this generation throughout construction. Transfer the pack descriptor only after metadata has closed successfully.
        this.channel = FileChannel.open(path, READ);
    }

    boolean isGenerationAt(Path currentZip) throws IOException {
        var current = java.nio.file.Files.readAttributes(currentZip, java.nio.file.attribute.BasicFileAttributes.class, java.nio.file.LinkOption.NOFOLLOW_LINKS);
        return fileKey != null && fileKey.equals(current.fileKey());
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
    public ReflogReader getReflogReader(String name) throws IOException {
        var log = objects.entries.get(ArchiveContents.TREE + "logs/" + name);
        if (log == null) {
            return exactRef(name) == null ? null : ArchivedReflog.EMPTY;
        }
        if (log.getSize() > ArchiveContents.MAX_METADATA) {
            throw new IOException("Archived reflog exceeds metadata limit");
        }
        var buffer = ByteBuffer.allocate(Math.toIntExact(log.getSize()));
        try (var slice = openEntry(log)) {
            while (buffer.hasRemaining()) {
                slice.read(buffer);
            }
        }
        if (!Arrays.equals(reflogDigests.get(log.getName()), DigestUtils.sha256(buffer.array()))) {
            throw new IOException("Archive checksum mismatch at " + log.getName());
        }
        return new ArchivedReflog(buffer.array());
    }

    @Override
    protected void doClose() {
        if (closed.compareAndSet(false, true)) {
            try {
                super.doClose();
                channel.close();
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            finally {
                onClose.run();
            }
        }
    }

    private final class References extends DfsRefDatabase {

        private final RefCache refs;

        private final Map<String, Ref> additional = new HashMap<>();

        References(byte[] bytes) throws IOException {
            super(ArchivedGitRepository.this);
            var all = new RefList.Builder<Ref>();
            var symbolic = new RefList.Builder<Ref>();
            var extraRefs = new HashMap<String, Ref>();
            try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                int count = in.readInt();
                if (count <= 0 || count > bytes.length / 5) {
                    throw new IOException("Invalid archived ref count");
                }
                for (int i = 0; i < count; i++) {
                    var name = in.readUTF();
                    boolean isSymbolic = in.readBoolean();
                    var target = in.readUTF();
                    Ref ref;
                    if (isSymbolic) {
                        ref = new SymbolicRef(name, new ObjectIdRef.Unpeeled(Ref.Storage.NEW, target, null));
                    }
                    else if (ObjectId.isId(target)) {
                        ref = new ObjectIdRef.Unpeeled(Ref.Storage.PACKED, name, ObjectId.fromString(target));
                    }
                    else {
                        throw new IOException("Invalid archived ref " + name);
                    }
                    if (name.equals(org.eclipse.jgit.lib.Constants.HEAD) || name.startsWith(org.eclipse.jgit.lib.Constants.R_REFS)) {
                        all.add(ref);
                        if (ref.isSymbolic()) {
                            symbolic.add(ref);
                        }
                    }
                    else {
                        extraRefs.put(name, ref);
                    }
                }
                if (in.read() != -1) {
                    throw new IOException("Trailing archived refs");
                }
            }
            all.sort();
            symbolic.sort();
            this.refs = new RefCache(all.toRefList(), symbolic.toRefList());
            for (var ref : extraRefs.values()) {
                var resolved = resolveAdditional(ref, extraRefs, 0);
                if (resolved != null) {
                    additional.put(ref.getName(), resolved);
                }
            }
        }

        private Ref resolveAdditional(Ref ref, Map<String, Ref> extraRefs, int depth) {
            if (!ref.isSymbolic()) {
                return ref;
            }
            if (depth >= MAX_SYMBOLIC_REF_DEPTH) {
                return null;
            }
            var name = ref.getTarget().getName();
            var target = extraRefs.getOrDefault(name, refs.get(name));
            if (target == null) {
                return ref; // Retain the name of an unborn target, as the file ref database does.
            }
            var resolved = resolveAdditional(target, extraRefs, depth + 1);
            return resolved == null ? null : new SymbolicRef(ref.getName(), resolved);
        }

        @Override
        public List<Ref> getAdditionalRefs() {
            return List.copyOf(additional.values());
        }

        @Override
        public Ref exactRef(String name) throws IOException {
            var extra = additional.get(name);
            return extra != null ? extra : super.exactRef(name);
        }

        @Override
        public ReflogReader getReflogReader(Ref ref) throws IOException {
            var reader = ArchivedGitRepository.this.getReflogReader(ref.getName());
            return reader == null ? ArchivedReflog.EMPTY : reader;
        }

        @Override
        protected RefCache scanAllRefs() {
            return refs;
        }

        @Override
        protected boolean compareAndPut(Ref oldRef, Ref newRef) throws IOException {
            throw new IOException("Archived Git refs are read-only");
        }

        @Override
        protected boolean compareAndRemove(Ref oldRef) throws IOException {
            throw new IOException("Archived Git refs are read-only");
        }
    }

    private final class Objects extends DfsObjDatabase {

        private final Map<String, ZipArchiveEntry> entries;

        private final List<DfsPackDescription> packs = new ArrayList<>();

        Objects(Map<String, ZipArchiveEntry> entries) throws IOException {
            super(ArchivedGitRepository.this, new DfsReaderOptions().setStreamFileThreshold(1 << 20));
            this.entries = entries;
            for (var name : entries.keySet()) {
                if (name.endsWith(".pack") && (name.startsWith(ArchiveContents.TREE + "objects/pack/") || name.equals(ArchiveContents.LOOSE + ".pack"))) {
                    var pack = new DfsPackDescription(getDescription(), name, PackSource.INSERT);
                    for (var ext : List.of(PackExt.PACK, PackExt.INDEX)) {
                        var entry = entries.get(pack.getFileName(ext));
                        if (entry == null) {
                            throw new IOException("Missing archive pack index for " + name);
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
            var entry = entries.get(pack.getFileName(ext));
            if (entry == null) {
                throw new java.io.FileNotFoundException(pack.getFileName(ext));
            }
            return openEntry(entry);
        }

        @Override
        protected DfsPackDescription newPack(PackSource source) throws IOException {
            throw new IOException("Archived Git objects are read-only");
        }

        @Override
        protected DfsOutputStream writeFile(DfsPackDescription pack, PackExt ext) throws IOException {
            throw new IOException("Archived Git objects are read-only");
        }

        @Override
        protected void commitPackImpl(Collection<DfsPackDescription> add, Collection<DfsPackDescription> remove) throws IOException {
            throw new IOException("Archived Git objects are read-only");
        }

        @Override
        protected void rollbackPack(Collection<DfsPackDescription> pack) {
            // No writable packs exist.
        }
    }

    ReadableChannel openEntry(ZipArchiveEntry entry) {
        return new Slice(entry.getDataOffset(), entry.getSize());
    }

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
            if (!open) {
                throw new ClosedChannelException();
            }
            if (!target.hasRemaining()) {
                return 0;
            }
            if (position >= length) {
                return -1;
            }
            int limit = target.limit();
            target.limit(target.position() + (int) Math.min(target.remaining(), length - position));
            try {
                int n = channel.read(target, start + position);
                if (n < 0) {
                    throw new IOException("Truncated archived Git pack");
                }
                position += n;
                return n;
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
            // OS read-ahead applies to the shared file descriptor.
        }

        @Override
        public long position() {
            return position;
        }

        @Override
        public void position(long newPosition) throws IOException {
            if (newPosition < 0) {
                throw new IOException("Negative archive offset");
            }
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

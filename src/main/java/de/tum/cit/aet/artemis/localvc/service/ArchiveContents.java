package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipEntry;

import org.apache.commons.compress.archivers.zip.Zip64Mode;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.io.output.ProxyOutputStream;
import org.eclipse.jgit.internal.storage.pack.PackWriter;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.pack.PackConfig;

/** Version 1 stores exact bare files under tree/. The view/ index adds a seekable pack for objects stored loose in the original. */
final class ArchiveContents implements AutoCloseable {

    static final String TREE = "tree/";

    static final String LOOSE = "view/loose";

    static final String REFS = "view/refs";

    private static final String MANIFEST = "META-INF/artemis-localvc-v1";

    private static final int MAX_ENTRIES = 100_000;

    private static final long MAX_BYTES = 8L << 30;

    static final int MAX_METADATA = 16 << 20;

    private static final Pattern LOOSE_NAME = Pattern.compile("objects/[0-9a-f]{2}/[0-9a-f]{38}");

    static final class UnsupportedRepositoryException extends IOException {

        UnsupportedRepositoryException(String message) {
            super(message);
        }
    }

    private static final class Item {

        private final String name;

        private final long length;

        private final byte[] digest;

        private final String mode;

        private final String owner;

        private final String group;

        private final Instant modified;

        private Item(String name, long length, byte[] digest, String mode, String owner, String group, Instant modified) {
            this.name = name;
            this.length = length;
            this.digest = digest;
            this.mode = mode;
            this.owner = owner;
            this.group = group;
            this.modified = modified;
        }

        void write(DataOutputStream out) throws IOException {
            out.writeUTF(name);
            out.writeLong(length);
            out.write(digest);
            out.writeUTF(mode);
            out.writeUTF(owner);
            out.writeUTF(group);
            out.writeLong(modified.getEpochSecond());
            out.writeInt(modified.getNano());
        }

        static Item read(DataInputStream input) throws IOException {
            return new Item(input.readUTF(), input.readLong(), input.readNBytes(32), input.readUTF(), input.readUTF(), input.readUTF(),
                    Instant.ofEpochSecond(input.readLong(), input.readInt()));
        }
    }

    private final ZipFile zip;

    private final Map<String, ZipArchiveEntry> entries;

    private final List<Item> items;

    private ArchiveContents(ZipFile zip, Map<String, ZipArchiveEntry> entries, List<Item> items) {
        this.zip = zip;
        this.entries = entries;
        this.items = items;
    }

    static ArchiveContents open(Path path) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > MAX_BYTES + MAX_METADATA * 4L) {
            throw new IOException("Invalid archive file " + path);
        }
        ArchiveZipLimits.checkCentralDirectory(path, MAX_ENTRIES, MAX_METADATA * 2L);
        // Commons Compress takes responsibility for closing a supplied channel even if the ZIP constructor fails.
        var zip = ZipFile.builder().setSeekableByteChannel(Files.newByteChannel(path, java.nio.file.StandardOpenOption.READ, NOFOLLOW_LINKS)).get();
        try {
            var entries = new LinkedHashMap<String, ZipArchiveEntry>();
            long total = 0;
            for (var iterator = zip.getEntries().asIterator(); iterator.hasNext();) {
                var entry = iterator.next();
                var name = entry.getName();
                if (!safeName(name) || entry.isUnixSymlink() || entry.getMethod() != ZipEntry.STORED || entry.getSize() < 0 || entry.getSize() != entry.getCompressedSize()
                        || entry.getGeneralPurposeBit().usesEncryption() || entries.putIfAbsent(name, entry) != null || entries.size() > MAX_ENTRIES
                        || entry.getSize() > MAX_BYTES - total) {
                    throw new IOException("Invalid archive entry " + name);
                }
                total += entry.getSize();
            }
            var manifest = entries.get(MANIFEST);
            if (manifest == null || manifest.getSize() > MAX_METADATA) {
                throw new IOException("Missing or oversized LocalVC manifest");
            }
            var items = new ArrayList<Item>();
            var names = new HashSet<String>();
            var crc = new CRC32();
            try (var input = new DataInputStream(new BufferedInputStream(new CheckedInputStream(zip.getInputStream(manifest), crc)))) {
                int count = input.readInt();
                if (count != entries.size() - 1) {
                    throw new IOException("Incomplete archive manifest");
                }
                for (int i = 0; i < count; i++) {
                    var item = Item.read(input);
                    var entry = entries.get(item.name);
                    if (entry == null || item.length != entry.getSize() || !names.add(item.name)
                            || !(item.name.startsWith(TREE) || item.name.equals(REFS) || item.name.equals(LOOSE + ".pack") || item.name.equals(LOOSE + ".idx"))
                            || (entry.isDirectory() && item.length != 0)) {
                        throw new IOException("Invalid manifest entry " + item.name);
                    }
                    if (item.name.startsWith(TREE)) {
                        PosixFilePermissions.fromString(item.mode);
                    }
                    items.add(item);
                }
                if (input.read() != -1 || crc.getValue() != manifest.getCrc() || !names.containsAll(Set.of(TREE, TREE + "HEAD", TREE + "config", REFS))) {
                    throw new IOException("Incomplete bare repository manifest");
                }
            }
            return new ArchiveContents(zip, entries, items);
        }
        catch (IOException | RuntimeException e) {
            zip.close();
            if (e instanceof IOException io) {
                throw io;
            }
            throw new IOException("Invalid LocalVC archive metadata", e);
        }
    }

    private static boolean safeName(String name) {
        if (name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":") || name.contains("\0") || name.contains("//") || name.length() > 4096) {
            return false;
        }
        for (var component : name.split("/")) {
            if (component.equals(".") || component.equals("..")) {
                return false;
            }
        }
        return true;
    }

    static void write(Repository repo, Path live, Path stage, RepositoryArchive.StagingGuard guard) throws IOException {
        write(repo, live, stage, guard, MAX_BYTES);
    }

    static void write(Repository repo, Path live, Path stage, RepositoryArchive.StagingGuard guard, long maxBytes) throws IOException {
        if (!repo.getConfig().getBoolean("core", "bare", false) || !repo.getConfig().getSubsections("includeIf").isEmpty()
                || repo.getConfig().getString("include", null, "path") != null || !repo.getConfig().getNames("extensions").isEmpty()) {
            throw new UnsupportedRepositoryException("Unsupported bare repository configuration");
        }
        var items = new ArrayList<Item>();
        var loose = new ArrayList<ObjectId>();
        Files.createFile(stage, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try (var archive = new ZipArchiveOutputStream(stage, WRITE); var files = Files.walk(live)) {
            archive.setUseZip64(Zip64Mode.AsNeeded);
            archive.setMethod(ZipEntry.STORED);
            var payload = new EntryOutput(archive, maxBytes);
            for (var iterator = files.iterator(); iterator.hasNext();) {
                guard.checkpoint();
                var path = iterator.next();
                var relative = live.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
                var attrs = Files.readAttributes(path, PosixFileAttributes.class, NOFOLLOW_LINKS);
                var name = TREE + relative + (attrs.isDirectory() && !relative.isEmpty() ? "/" : "");
                validateSource(path, relative, name, attrs);
                var digest = sha256();
                archive.putArchiveEntry(new ZipArchiveEntry(name));
                long length = 0;
                if (attrs.isRegularFile()) {
                    payload.checkRemaining(attrs.size());
                    try (var input = new DigestInputStream(Files.newInputStream(path, NOFOLLOW_LINKS), digest)) {
                        length = input.transferTo(guarded(payload, guard));
                    }
                    if (length != attrs.size()) {
                        throw new IOException("Source changed while archiving " + path);
                    }
                }
                archive.closeArchiveEntry();
                items.add(treeItem(name, length, digest, attrs));
                if (items.size() + 4 > MAX_ENTRIES) {
                    throw new UnsupportedRepositoryException("Archive entry limit exceeded");
                }
                if (LOOSE_NAME.matcher(relative).matches()) {
                    loose.add(ObjectId.fromString(relative.substring(8, 10) + relative.substring(11)));
                }
            }
            if (!loose.isEmpty()) {
                var config = new PackConfig(repo);
                config.setDeltaCompress(false);
                config.setThreads(1);
                config.setBigFileThreshold(1 << 20);
                config.setIndexVersion(2);
                try (var writer = new PackWriter(config, repo.newObjectReader()); var walk = new RevWalk(repo)) {
                    for (var id : loose) {
                        guard.checkpoint();
                        writer.addObject(walk.lookupAny(id, repo.open(id).getType()));
                    }
                    items.add(
                            writeView(archive, payload, LOOSE + ".pack", out -> writer.writePack(NullProgressMonitor.INSTANCE, NullProgressMonitor.INSTANCE, guarded(out, guard))));
                    items.add(writeView(archive, payload, LOOSE + ".idx", writer::writeIndex));
                }
            }
            items.add(writeView(archive, payload, REFS, out -> {
                var data = new DataOutputStream(out);
                var refs = refs(repo);
                for (var ref : repo.getRefDatabase().getAdditionalRefs()) {
                    refs.put(ref.getName(), ref);
                }
                // A loose symbolic ref may point at an unborn branch. Ref listings omit unresolved symbols, exactRef preserves them.
                for (var item : items) {
                    if (item.name.startsWith(TREE + "refs/") && !item.name.endsWith("/")) {
                        var name = item.name.substring(TREE.length());
                        if (!refs.containsKey(name)) {
                            var ref = repo.exactRef(name);
                            if (ref != null) {
                                refs.put(name, ref);
                            }
                        }
                    }
                }
                data.writeInt(refs.size());
                for (var ref : refs.values()) {
                    data.writeUTF(ref.getName());
                    data.writeBoolean(ref.isSymbolic());
                    data.writeUTF(ref.isSymbolic() ? ref.getTarget().getName() : ref.getObjectId().name());
                }
            }));
            archive.putArchiveEntry(new ZipArchiveEntry(MANIFEST));
            var manifest = new DataOutputStream(new BufferedOutputStream(payload));
            manifest.writeInt(items.size());
            for (var item : items) {
                item.write(manifest);
            }
            manifest.flush();
            archive.closeArchiveEntry();
        }
    }

    private static Item treeItem(String name, long length, MessageDigest digest, PosixFileAttributes attrs) {
        return new Item(name, length, digest.digest(), PosixFilePermissions.toString(attrs.permissions()), attrs.owner().getName(), attrs.group().getName(),
                attrs.lastModifiedTime().toInstant());
    }

    byte[] treeFingerprint() throws IOException {
        return treeFingerprint(items);
    }

    private static byte[] treeFingerprint(List<Item> entries) throws IOException {
        var digest = sha256();
        try (var out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
            for (var item : entries.stream().filter(entry -> entry.name.startsWith(TREE)).sorted(Comparator.comparing(entry -> entry.name)).toList()) {
                item.write(out);
            }
        }
        return digest.digest();
    }

    /** Verify the retired tree against the independently journalled fingerprint, including unreachable objects, reflogs and permissions. */
    static void verifyRetired(Path dir, Path fingerprint, RepositoryArchive.StagingGuard guard) throws IOException {
        if (!Files.isRegularFile(fingerprint, NOFOLLOW_LINKS) || Files.size(fingerprint) != 32) {
            throw new IOException("Missing or invalid retired repository fingerprint at " + fingerprint);
        }
        ArchiveFilePermissions.verify(dir, guard);
        var tree = new ArrayList<Item>();
        long bytes = 0;
        try (var paths = Files.walk(dir)) {
            for (var iterator = paths.iterator(); iterator.hasNext();) {
                guard.checkpoint();
                var path = iterator.next();
                var attrs = Files.readAttributes(path, PosixFileAttributes.class, NOFOLLOW_LINKS);
                var relative = dir.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
                var name = TREE + relative + (attrs.isDirectory() && !relative.isEmpty() ? "/" : "");
                validateSource(path, relative, name, attrs);
                var digest = sha256();
                long length = 0;
                if (attrs.isRegularFile()) {
                    if (attrs.size() > MAX_BYTES - bytes) {
                        throw new IOException("Retired repository exceeds the archive size limit");
                    }
                    try (var input = new DigestInputStream(Files.newInputStream(path, NOFOLLOW_LINKS), digest)) {
                        length = input.transferTo(guarded(OutputStream.nullOutputStream(), guard));
                    }
                    bytes += length;
                }
                tree.add(treeItem(name, length, digest, attrs));
                if (tree.size() > MAX_ENTRIES) {
                    throw new IOException("Retired repository exceeds the archive entry limit");
                }
            }
        }
        if (!MessageDigest.isEqual(treeFingerprint(tree), Files.readAllBytes(fingerprint))) {
            throw new IOException("Retired repository differs from the verified generation at " + dir);
        }
    }

    private static void validateSource(Path path, String relative, String name, PosixFileAttributes attrs) throws IOException {
        if (!safeName(name) || !(attrs.isRegularFile() || attrs.isDirectory()) || relative.endsWith(".lock") || relative.equals("objects/info/alternates")
                || relative.equals("objects/info/http-alternates") || relative.equals("commondir") || relative.equals("worktrees") || relative.equals("shallow")
                || relative.startsWith("incoming-") || relative.startsWith("objects/incoming-") || relative.startsWith("objects/tmp_") || relative.endsWith(".promisor")) {
            throw new UnsupportedRepositoryException("Unsupported repository entry " + path);
        }
        if (attrs.isRegularFile() && (relative.startsWith("logs/") || relative.endsWith(".idx") || relative.equals("config")) && attrs.size() > MAX_METADATA) {
            throw new UnsupportedRepositoryException("Git metadata exceeds the virtual reader limit at " + path);
        }
        var unix = Files.readAttributes(path, "unix:mode,nlink", NOFOLLOW_LINKS);
        if (((Integer) unix.get("mode") & 07000) != 0 || (attrs.isRegularFile() && ((Number) unix.get("nlink")).intValue() != 1)) {
            throw new UnsupportedRepositoryException("Unsupported repository file mode or hard link at " + path);
        }
        var xattrs = Files.getFileAttributeView(path, UserDefinedFileAttributeView.class, NOFOLLOW_LINKS);
        if (xattrs != null && !xattrs.list().isEmpty()) {
            throw new UnsupportedRepositoryException("Unsupported extended attributes at " + path);
        }
    }

    private static OutputStream guarded(OutputStream target, RepositoryArchive.StagingGuard guard) {
        return new FilterOutputStream(target) {

            @Override
            public void write(byte[] bytes, int offset, int length) throws IOException {
                guard.checkpoint();
                target.write(bytes, offset, length);
            }
        };
    }

    /** Counts entry payload bytes across the entire ZIP, the same limit enforced when opening it. */
    private static final class EntryOutput extends ProxyOutputStream {

        private long remaining;

        private EntryOutput(OutputStream target, long limit) {
            super(target);
            remaining = limit;
        }

        private void checkRemaining(long length) throws UnsupportedRepositoryException {
            if (length > remaining) {
                throw new UnsupportedRepositoryException("Archive size limit exceeded");
            }
        }

        @Override
        protected void beforeWrite(int length) throws IOException {
            checkRemaining(length);
            remaining -= length;
        }
    }

    private interface Writer {

        void write(OutputStream out) throws IOException;
    }

    private static Item writeView(ZipArchiveOutputStream zip, OutputStream payload, String name, Writer writer) throws IOException {
        var entry = new ZipArchiveEntry(name);
        zip.putArchiveEntry(entry);
        var digest = sha256();
        var counted = new org.apache.commons.io.output.CountingOutputStream(new DigestOutputStream(payload, digest));
        writer.write(counted);
        counted.flush();
        zip.closeArchiveEntry();
        return new Item(name, counted.getByteCount(), digest.digest(), "", "", "", Instant.EPOCH);
    }

    private static Map<String, Ref> refs(Repository repo) throws IOException {
        var refs = new HashMap<String, Ref>();
        for (var ref : repo.getRefDatabase().getRefsByPrefix("refs/")) {
            refs.put(ref.getName(), ref);
        }
        var head = repo.exactRef(Constants.HEAD);
        if (head == null) {
            throw new IOException("Missing repository HEAD");
        }
        refs.put(Constants.HEAD, head);
        return refs;
    }

    static void compareRefs(Repository expected, Repository actual, RepositoryArchive.StagingGuard guard) throws IOException {
        if (!sameRefs(expected, actual, guard)) {
            throw new IOException("Archive references differ from the bare repository");
        }
    }

    /** A changed ref makes the writable directory authoritative after a push, including recovery after a crash. */
    static boolean sameRefs(Repository expected, Repository actual) throws IOException {
        return sameRefs(expected, actual, null);
    }

    private static boolean sameRefs(Repository expected, Repository actual, RepositoryArchive.StagingGuard guard) throws IOException {
        var refs = refs(expected);
        var observed = refs(actual);
        boolean match = refs.keySet().equals(observed.keySet());
        for (var ref : observed.values()) {
            if (guard != null) {
                guard.checkpoint();
            }
            if (ref.getObjectId() != null) {
                actual.open(ref.getObjectId());
            }
            var prior = refs.get(ref.getName());
            match &= prior != null && ref.getTarget().getName().equals(prior.getTarget().getName()) && java.util.Objects.equals(ref.getObjectId(), prior.getObjectId());
        }
        return match;
    }

    byte[] metadata(String name) throws IOException {
        var entry = entries.get(name);
        if (entry == null || entry.getSize() > MAX_METADATA) {
            throw new IOException("Invalid archive metadata " + name);
        }
        for (var item : items) {
            if (item.name.equals(name)) {
                var data = new ByteArrayOutputStream(Math.toIntExact(entry.getSize()));
                copyVerified(item, data);
                return data.toByteArray();
            }
        }
        throw new IOException("Archive metadata missing from manifest: " + name);
    }

    Map<String, byte[]> reflogDigests() {
        var result = new HashMap<String, byte[]>();
        for (var item : items) {
            if (item.name.startsWith(TREE + "logs/") && !item.name.endsWith("/")) {
                result.put(item.name, item.digest);
            }
        }
        return result;
    }

    Map<String, ZipArchiveEntry> entries() {
        return Collections.unmodifiableMap(entries);
    }

    /** Only the original HEAD and config files and the derived ref listing belong to an empty JGit repository. */
    void verifyEmptyForRepair() throws IOException {
        for (var item : items) {
            if (!item.name.endsWith("/") && !item.name.equals(TREE + Constants.HEAD) && !item.name.equals(TREE + "config") && !item.name.equals(REFS)) {
                throw new IOException("Branchless archive contains repository data at " + item.name);
            }
        }
        var head = new String(metadata(TREE + Constants.HEAD), UTF_8).stripTrailing();
        if (!entries.containsKey(TREE + "objects/") || !entries.containsKey(TREE + "refs/") || !head.startsWith("ref: " + Constants.R_HEADS)
                || !Repository.isValidRefName(head.substring("ref: ".length()))) {
            throw new IOException("Invalid archived unborn repository");
        }
        verify();
    }

    void verify() throws IOException {
        for (var item : items) {
            copyVerified(item, OutputStream.nullOutputStream());
        }
    }

    private void copyVerified(Item item, OutputStream output) throws IOException {
        var digest = sha256();
        try (var stream = new DigestInputStream(zip.getInputStream(entries.get(item.name)), digest)) {
            if (stream.transferTo(output) != item.length || !Arrays.equals(item.digest, digest.digest())) {
                throw new IOException("Archive checksum mismatch at " + item.name);
            }
        }
    }

    void extract(Path target, RepositoryArchive.StagingGuard guard) throws IOException {
        long bytes = items.stream().filter(item -> item.name.startsWith(TREE)).mapToLong(item -> item.length).sum();
        if (Files.getFileStore(target.getParent()).getUsableSpace() < bytes) {
            throw new IOException("Insufficient storage to stage the full bare repository");
        }
        Files.createDirectory(target);
        var directories = new ArrayList<Item>();
        for (var item : items) {
            guard.checkpoint();
            if (!item.name.startsWith(TREE)) {
                copyVerified(item, guarded(OutputStream.nullOutputStream(), guard));
                continue;
            }
            var dest = target.resolve(item.name.substring(TREE.length()));
            if (item.name.endsWith("/")) {
                if (!item.name.equals(TREE)) {
                    Files.createDirectory(dest);
                }
                directories.add(item);
            }
            else {
                try (var out = new BufferedOutputStream(Files.newOutputStream(dest, CREATE_NEW, WRITE))) {
                    copyVerified(item, guarded(out, guard));
                }
                applyMetadata(dest, item);
                RepositoryArchive.force(dest);
            }
        }
        for (var dir : directories.reversed()) {
            var dest = target.resolve(dir.name.substring(TREE.length()));
            applyMetadata(dest, dir);
            RepositoryArchive.force(dest);
        }
    }

    private static void applyMetadata(Path dest, Item item) throws IOException {
        var view = Files.getFileAttributeView(dest, PosixFileAttributeView.class, NOFOLLOW_LINKS);
        var lookup = dest.getFileSystem().getUserPrincipalLookupService();
        var attrs = view.readAttributes();
        if (!attrs.owner().getName().equals(item.owner)) {
            view.setOwner(lookup.lookupPrincipalByName(item.owner));
        }
        if (!attrs.group().getName().equals(item.group)) {
            view.setGroup(lookup.lookupPrincipalByGroupName(item.group));
        }
        view.setPermissions(PosixFilePermissions.fromString(item.mode));
        view.setTimes(FileTime.from(item.modified), null, null);
    }

    void verifyTree(Path dir, RepositoryArchive.StagingGuard guard) throws IOException {
        ArchiveFilePermissions.verify(dir, guard);
        long count = items.stream().filter(item -> item.name.startsWith(TREE)).count();
        try (var paths = Files.walk(dir)) {
            if (paths.limit(count + 1).count() != count) {
                throw new IOException("Repository entry count differs from archived generation");
            }
        }
        for (var item : items) {
            if (!item.name.startsWith(TREE)) {
                continue;
            }
            guard.checkpoint();
            var path = dir.resolve(item.name.substring(TREE.length()));
            var attrs = Files.readAttributes(path, PosixFileAttributes.class, NOFOLLOW_LINKS);
            if (!(attrs.isRegularFile() || attrs.isDirectory()) || attrs.isDirectory() != item.name.endsWith("/") || !attrs.lastModifiedTime().toInstant().equals(item.modified)
                    || !PosixFilePermissions.toString(attrs.permissions()).equals(item.mode) || !attrs.owner().getName().equals(item.owner)
                    || !attrs.group().getName().equals(item.group)) {
                throw new IOException("Repository metadata differs at " + path);
            }
            if (attrs.isRegularFile()) {
                var digest = sha256();
                try (var input = new DigestInputStream(Files.newInputStream(path, NOFOLLOW_LINKS), digest)) {
                    if (input.transferTo(guarded(OutputStream.nullOutputStream(), guard)) != item.length || !Arrays.equals(digest.digest(), item.digest)) {
                        throw new IOException("Repository differs from archived generation at " + path);
                    }
                }
            }
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        }
        catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }
}

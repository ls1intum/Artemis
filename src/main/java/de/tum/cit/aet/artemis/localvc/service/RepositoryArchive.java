package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipEntry;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.internal.storage.file.GC;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.util.FileUtils;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;

/**
 * Turns a bare repository that nobody works on anymore into one ZIP file and back, without a database entry and without a lock.
 * The state of a repository follows from the file system alone:
 * <ul>
 * <li>only the directory {@code X.git} exists: the repository is live</li>
 * <li>only {@code X.git.zip} exists: the repository is archived and served from the ZIP, see {@link ArchivedGitRepository}</li>
 * <li>both exist: an archiving or a reopening was interrupted, the directory is used and {@link #repair(Path)} cleans up</li>
 * </ul>
 * The ZIP only contains what a clone needs: HEAD, config, packed-refs and the pack files, which are stored uncompressed so that they can be read in place.
 * A garbage collection before archiving puts all objects into packs. The ZIP becomes visible with one rename after it was read back and compared to the repository.
 * <p>
 * Because there is no lock, a push that was let in before the ZIP became visible can still be running. The directory is therefore compared to the ZIP once more after it
 * was renamed, when nothing can change it anymore, and the archiving is taken back if a ref moved, see {@link #removeArchivedDirectory}.
 */
public final class RepositoryArchive {

    static final String HEAD = "HEAD";

    static final String CONFIG = "config";

    static final String PACKED_REFS = "packed-refs";

    static final String PACK_DIRECTORY = "objects/pack/";

    private static final Pattern PACK_ENTRY = Pattern.compile("objects/pack/pack-[0-9a-f]{40,64}\\.(pack|idx)");

    private static final String ARCHIVE_SUFFIX = ".zip";

    private static final String STAGING_INFIX = ".staging-";

    private static final String REOPEN_INFIX = ".reopening-";

    /** Marks a repository directory that was moved away and is not compared to its ZIP yet. Unlike a staging directory it can hold the only copy of a push. */
    static final String UNVERIFIED_INFIX = ".unverified-";

    private static final Pattern UNVERIFIED_NAME = Pattern.compile("(.+\\.git)\\.unverified-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** The temporary files and directories of an archiving or a reading are named {@code <repository>.git.staging-<uuid>}, which no repository or archive name matches. */
    static final Pattern STAGING_NAME = Pattern.compile("(.+\\.git)\\.staging-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** Only a reopen can publish this directory. Temporary readers keep their separate staging names. */
    static final Pattern REOPEN_NAME = Pattern.compile("(.+\\.git)\\.reopening-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private RepositoryArchive() {
    }

    public static Path zipPath(Path live) {
        return live.resolveSibling(live.getFileName() + ARCHIVE_SUFFIX);
    }

    /**
     * Whether the repository is archived: the ZIP exists and there is no repository directory. A directory without a HEAD file next to the ZIP is not a repository but
     * what a failed push left behind, so the repository counts as archived then as well, and reopening it removes the leftover.
     *
     * @param live the path of the repository directory, which does not exist for an archived repository
     * @return true if the repository is archived
     */
    public static boolean isArchived(Path live) {
        return Files.isRegularFile(zipPath(live)) && !Files.isRegularFile(live.resolve(HEAD));
    }

    /**
     * Archives the bare repository.
     *
     * @param live the repository directory
     * @return false if the repository stays live because its content cannot be archived or the archive did not match the repository, true if it is archived now
     * @throws IOException if the file system fails, the repository is still complete in that case
     */
    public static boolean archive(Path live) throws IOException {
        var zip = zipPath(live);
        if (Files.exists(zip)) {
            throw new IOException("An archive already exists for " + live);
        }
        if (Files.exists(live.resolve("objects/info/alternates")) || Files.exists(live.resolve("shallow"))) {
            return false;
        }
        var staging = live.resolveSibling(live.getFileName() + STAGING_INFIX + UUID.randomUUID());
        try {
            try (var repository = new FileRepository(live.toFile())) {
                new GC(repository).gc();
            }
            catch (GitAPIException | ParseException e) {
                throw new IOException("Cannot pack " + live, e);
            }
            write(live, staging);
            if (!matchesRepository(live, staging)) {
                return false;
            }
            force(staging);
            if (!TempFileUtilService.publishIfAbsent(staging, zip)) {
                return false;
            }
            force(zip.getParent());
            return removeArchivedDirectory(live, zip);
        }
        finally {
            Files.deleteIfExists(staging);
        }
    }

    /**
     * Makes an archived repository a live repository again. Does nothing if the repository is live already, and keeps the directory if both exist.
     * <p>
     * An archiving that was interrupted after its directory was moved away is finished first, see {@link #recover(Path)}: that directory can hold a push the ZIP does not
     * have, which must not be left behind by restoring the older ZIP.
     *
     * @param live the repository directory
     * @throws IOException if the file system fails, the archive is damaged or an interrupted archiving cannot be finished, the archive is kept in all cases
     */
    public static void reopen(Path live) throws IOException {
        var zip = zipPath(live);
        discardIfNotARepository(live, zip);
        if (!Files.exists(live)) {
            if (!Files.exists(zip)) {
                return;
            }
            recoverInterruptedArchiving(live);
        }
        if (!Files.exists(live) && Files.exists(zip)) {
            var staging = live.resolveSibling(live.getFileName() + REOPEN_INFIX + UUID.randomUUID());
            try {
                extract(zip, staging);
                publishReopened(staging, live);
            }
            catch (NoSuchFileException e) {
                // A concurrent reopen can publish the repository and remove the archive between our existence check and opening it.
                if (!Files.isRegularFile(live.resolve(HEAD)) || !Files.notExists(zip)) {
                    throw e;
                }
            }
            finally {
                deleteDirectory(staging);
            }
        }
        retireArchive(live, zip);
    }

    /**
     * Move the redundant ZIP inside the live repository before deleting it. A private directory created before checking HEAD ties the move to that particular
     * repository, even if a failed push recreates the live path. If archiving renames the repository first, the destination disappears and the ZIP stays.
     * If this move wins, the mandatory comparison after the rename finds no ZIP and puts the repository back.
     */
    private static void retireArchive(Path live, Path zip) throws IOException {
        if (Files.notExists(zip)) {
            return;
        }
        var target = Files.createDirectory(live.resolve(".retiring-" + UUID.randomUUID()));
        var retired = target.resolve("archive.zip");
        try {
            if (!Files.isRegularFile(live.resolve(HEAD))) {
                throw new IOException("Cannot retire the archive without a live repository at " + live);
            }
            try {
                TempFileUtilService.publishAtomically(zip, retired);
            }
            catch (NoSuchFileException e) {
                if (!Files.notExists(zip) || !Files.isRegularFile(live.resolve(HEAD))) {
                    throw e;
                }
                // A concurrent reopen already retired the ZIP.
            }
        }
        finally {
            Files.deleteIfExists(retired);
            Files.deleteIfExists(target);
        }
    }

    /**
     * Publishes the extracted archive as the repository. If the path is taken already, a concurrent reopen published first, which is as good as having done it. That
     * only holds for a repository: what a push that was still running creates at the path is not one, and the archive must stay then.
     */
    static void publishReopened(Path staging, Path live) throws IOException {
        try {
            if (!TempFileUtilService.publishIfAbsent(staging, live) && !Files.isRegularFile(live.resolve(HEAD))) {
                throw new IOException("Cannot reopen " + live + ": a directory without a repository took its path");
            }
        }
        catch (FileSystemException e) {
            // A concurrent reopen published first (the rename onto a non-empty directory fails with a different exception than onto a file)
            if (!Files.isRegularFile(live.resolve(HEAD))) {
                throw e;
            }
        }
    }

    /** Finishes the archivings of this repository that were interrupted after their directory was moved away, so that a push in such a directory is not lost. */
    private static void recoverInterruptedArchiving(Path live) throws IOException {
        List<Path> unverified;
        try (var siblings = Files.list(live.toAbsolutePath().getParent())) {
            unverified = siblings.filter(sibling -> {
                var name = UNVERIFIED_NAME.matcher(sibling.getFileName().toString());
                return name.matches() && name.group(1).equals(live.getFileName().toString());
            }).toList();
        }
        for (Path directory : unverified) {
            if (Files.exists(live)) {
                return;
            }
            recover(directory);
        }
    }

    /**
     * Deletes a repository in whatever state it is: its directory, its ZIP and the directories of archivings that were interrupted. The latter would otherwise be put
     * back as the repository by {@link #recover(Path)}.
     *
     * @param live the repository directory
     * @throws IOException if something cannot be deleted
     */
    public static void delete(Path live) throws IOException {
        if (Files.exists(live, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(live, LinkOption.NOFOLLOW_LINKS)) {
            throw new NotDirectoryException(live.toString());
        }
        // Claim the live directory before listing. A competing rename either loses its source or leaves an unverified directory in the listing.
        discard(live, live);
        var parent = live.toAbsolutePath().getParent();
        if (Files.isDirectory(parent)) {
            try (var siblings = Files.list(parent)) {
                for (Path sibling : siblings.toList()) {
                    var name = sibling.getFileName().toString();
                    var unverified = UNVERIFIED_NAME.matcher(name);
                    var staged = STAGING_NAME.matcher(name);
                    // A staged file can still be published as a ZIP. Leave temporary reader directories alone.
                    boolean interrupted = unverified.matches() && unverified.group(1).equals(live.getFileName().toString());
                    boolean pendingZip = staged.matches() && staged.group(1).equals(live.getFileName().toString()) && Files.isRegularFile(sibling, LinkOption.NOFOLLOW_LINKS);
                    if (interrupted || pendingZip) {
                        discard(sibling, live);
                    }
                }
            }
        }
        Files.deleteIfExists(zipPath(live));
        // A reopen can start during the first listing. Remove its source ZIP before looking for pending publications.
        // extract creates the directory before opening the ZIP for copying, so a later extraction cannot finish.
        if (Files.isDirectory(parent)) {
            try (var siblings = Files.list(parent)) {
                for (Path sibling : siblings.toList()) {
                    var reopening = REOPEN_NAME.matcher(sibling.getFileName().toString());
                    if (reopening.matches() && reopening.group(1).equals(live.getFileName().toString())) {
                        discard(sibling, live);
                    }
                }
            }
        }
        // A recovery or reopen that won its rename before we claimed its source left a live directory.
        discard(live, live);
    }

    /**
     * Cleans up after an interrupted archiving or reopening: if the directory and the ZIP agree, the archiving is finished, otherwise the ZIP is dropped. A directory that
     * is not a repository is removed instead, and the ZIP stays.
     *
     * @param live the repository directory
     * @throws IOException if the file system fails
     */
    public static void repair(Path live) throws IOException {
        var zip = zipPath(live);
        if (!Files.exists(live) || !Files.exists(zip)) {
            return;
        }
        discardIfNotARepository(live, zip);
        if (!Files.exists(live)) {
            return;
        }
        if (matchesRepository(live, zip)) {
            removeArchivedDirectory(live, zip);
        }
        else {
            retireArchive(live, zip);
        }
    }

    /**
     * Opens the repository for reading, from the directory if it exists and otherwise from the ZIP. The caller closes it.
     *
     * @param live the path of the repository directory
     * @return the repository, read-only if it is archived
     * @throws IOException if neither the directory nor the ZIP can be read
     */
    public static Repository open(Path live) throws IOException {
        if (Files.exists(live) && !isArchived(live)) {
            return new FileRepository(live.toFile());
        }
        return ArchivedGitRepository.open(zipPath(live));
    }

    /**
     * Extracts an archived repository into a new directory next to it, for a reader that needs a directory. The caller deletes the directory.
     *
     * @param live the repository directory the repository has when it is live
     * @return the new directory, a bare repository
     * @throws IOException if the archive cannot be read or extracted
     */
    public static Path extractForReading(Path live) throws IOException {
        var directory = live.resolveSibling(live.getFileName() + STAGING_INFIX + UUID.randomUUID());
        try {
            extract(zipPath(live), directory);
        }
        catch (IOException | RuntimeException e) {
            deleteDirectory(directory);
            throw e;
        }
        return directory;
    }

    /** The entries of an archive, after checking that they are the files this class writes. */
    static Map<String, ZipArchiveEntry> readEntries(Path zip) throws IOException {
        var entries = new LinkedHashMap<String, ZipArchiveEntry>();
        try (var file = ZipFile.builder().setPath(zip).get()) {
            for (var iterator = file.getEntries().asIterator(); iterator.hasNext();) {
                var entry = iterator.next();
                var name = entry.getName();
                boolean known = name.equals(HEAD) || name.equals(CONFIG) || name.equals(PACKED_REFS) || PACK_ENTRY.matcher(name).matches();
                if (!known || entry.getMethod() != ZipEntry.STORED || entry.getGeneralPurposeBit().usesEncryption() || entries.putIfAbsent(name, entry) != null) {
                    throw new IOException("Unexpected entry " + name + " in the archive " + zip);
                }
            }
        }
        if (!entries.containsKey(HEAD) || !entries.containsKey(CONFIG)) {
            throw new IOException("The archive " + zip + " is incomplete");
        }
        return entries;
    }

    private static void write(Path live, Path zip) throws IOException {
        var names = new ArrayList<>(List.of(HEAD, CONFIG));
        if (Files.exists(live.resolve(PACKED_REFS))) {
            names.add(PACKED_REFS);
        }
        try (DirectoryStream<Path> packs = Files.newDirectoryStream(live.resolve(PACK_DIRECTORY))) {
            for (Path pack : packs) {
                if (PACK_ENTRY.matcher(PACK_DIRECTORY + pack.getFileName()).matches()) {
                    names.add(PACK_DIRECTORY + pack.getFileName());
                }
            }
        }
        Files.createFile(zip);
        try (var out = new ZipArchiveOutputStream(zip, WRITE)) {
            out.setMethod(ZipEntry.STORED);
            for (String name : names) {
                out.putArchiveEntry(new ZipArchiveEntry(name));
                try (var in = Files.newInputStream(live.resolve(name))) {
                    in.transferTo(out);
                }
                out.closeArchiveEntry();
            }
        }
    }

    private static void extract(Path zip, Path target) throws IOException {
        var entries = readEntries(zip);
        Files.createDirectories(target.resolve(PACK_DIRECTORY));
        Files.createDirectories(target.resolve("objects/info"));
        Files.createDirectories(target.resolve("refs/heads"));
        Files.createDirectories(target.resolve("refs/tags"));
        Path base = target.toAbsolutePath().normalize();
        try (var file = ZipFile.builder().setPath(zip).get()) {
            for (var entry : entries.values()) {
                // readEntries only lets known names through, this keeps an entry from ever leaving the target directory even if that changed
                Path destination = base.resolve(entry.getName()).normalize();
                if (!destination.startsWith(base)) {
                    throw new IOException("The entry " + entry.getName() + " of the archive " + zip + " is outside the target directory");
                }
                var crc = new CRC32();
                try (InputStream in = new CheckedInputStream(file.getInputStream(entry), crc); OutputStream out = Files.newOutputStream(destination, CREATE_NEW)) {
                    in.transferTo(out);
                }
                if (crc.getValue() != entry.getCrc()) {
                    throw new IOException("The entry " + entry.getName() + " of the archive " + zip + " is damaged");
                }
            }
        }
    }

    /** Whether the refs of the repository directory and of the ZIP are the same and the ZIP holds the objects they point to. */
    private static boolean matchesRepository(Path live, Path zip) throws IOException {
        try (var expected = new FileRepository(live.toFile()); var actual = ArchivedGitRepository.open(zip)) {
            Map<String, Ref> expectedRefs = refsWithHead(expected);
            Map<String, Ref> actualRefs = refsWithHead(actual);
            if (!expectedRefs.keySet().equals(actualRefs.keySet())) {
                return false;
            }
            for (var ref : expectedRefs.values()) {
                var other = actualRefs.get(ref.getName());
                if (!Objects.equals(ref.getObjectId(), other.getObjectId()) || !ref.getTarget().getName().equals(other.getTarget().getName())
                        || (ref.getObjectId() != null && !actual.getObjectDatabase().has(ref.getObjectId()))) {
                    return false;
                }
            }
            return true;
        }
    }

    private static Map<String, Ref> refsWithHead(Repository repository) throws IOException {
        var refs = new LinkedHashMap<String, Ref>();
        for (var ref : repository.getRefDatabase().getRefsByPrefix("refs/")) {
            refs.put(ref.getName(), ref);
        }
        refs.put(HEAD, repository.exactRef(HEAD));
        return refs;
    }

    private static void force(Path path) throws IOException {
        // Opening a directory for reading is allowed on the platforms that run the server, and flushes the rename
        try (var channel = FileChannel.open(path, Files.isDirectory(path) ? READ : WRITE)) {
            channel.force(true);
        }
    }

    /**
     * Removes the live directory of a repository whose ZIP is visible, and takes the archiving back if the directory changed after it was compared to the ZIP.
     * <p>
     * The directory is renamed first. Deleting it file by file can stop half way, and a partial directory next to the complete ZIP would be mistaken for the repository.
     * After the rename nothing can write to the directory anymore: a push that is still running fails, because its files are gone. A push that finished between the
     * comparison and the rename moved a ref, so the renamed directory is compared to the ZIP again. If they differ or cannot be compared, the directory is put back and
     * the ZIP is dropped, and the repository is archived with that push another night. Otherwise the repository is archived, and what the delete leaves behind is a
     * staging directory that the nightly job removes.
     * <p>
     * Until it is compared, the renamed directory can hold the only copy of a push. It therefore has a name of its own, and {@link #recover(Path)} finishes the comparison
     * if the server stops in between. Only a directory that was compared gets the name of a staging directory, which is deleted without a look at its content.
     *
     * @param live the repository directory
     * @param zip  the visible ZIP of the repository
     * @return true if the repository is archived now, false if it changed and stays live
     * @throws IOException if the file system fails
     */
    static boolean removeArchivedDirectory(Path live, Path zip) throws IOException {
        var unverified = live.resolveSibling(live.getFileName() + UNVERIFIED_INFIX + UUID.randomUUID());
        if (!TempFileUtilService.publishIfAbsent(live, unverified)) {
            throw new IOException("Cannot move " + live + " away");
        }
        return finishArchiving(unverified, live, zip);
    }

    /**
     * Whether the path is a repository directory that was moved away while its repository was archived and is not compared to the ZIP yet.
     *
     * @param path a path in the folder of a project
     * @return true if {@link #recover(Path)} has to look at it
     */
    public static boolean isUnverifiedDirectory(Path path) {
        return UNVERIFIED_NAME.matcher(path.getFileName().toString()).matches();
    }

    /**
     * Finishes the archiving of a repository that was interrupted after its directory was moved away: the directory is removed if the ZIP holds the same, and becomes the
     * repository again otherwise. If the repository was reopened from the ZIP in the meantime, the directory is kept, because it may hold a push that the repository
     * does not have.
     *
     * @param unverified the directory that was moved away, see {@link #isUnverifiedDirectory(Path)}
     * @throws IOException if the file system fails or the directory has to be looked at by an administrator, it is kept in both cases
     */
    public static void recover(Path unverified) throws IOException {
        var name = UNVERIFIED_NAME.matcher(unverified.getFileName().toString());
        if (!name.matches()) {
            throw new IllegalArgumentException(unverified + " is not the directory of an interrupted archiving");
        }
        var live = unverified.resolveSibling(name.group(1));
        var zip = zipPath(live);
        discardIfNotARepository(live, zip);
        if (Files.exists(live)) {
            throw new IOException("The repository " + live + " was reopened before its archiving was finished, its former directory " + unverified + " is kept");
        }
        finishArchiving(unverified, live, zip);
    }

    static boolean finishArchiving(Path unverified, Path live, Path zip) throws IOException {
        IOException failure = null;
        boolean matches = false;
        try {
            matches = Files.exists(zip) && matchesRepository(unverified, zip);
        }
        catch (IOException e) {
            // A directory that cannot be compared is put back like one that differs, it is the repository as it was before the archiving
            failure = e;
        }
        if (matches) {
            // Renamed once more before it is deleted: a directory that is deleted only in part must not be taken for one that still has to be compared. The new name is the
            // one of a staging directory of the repository, which the nightly job removes if the deletion stops. A failure here is no reason to put the directory back, the
            // ZIP holds the same.
            discard(unverified, live);
            return true;
        }
        if (Files.isRegularFile(live.resolve(HEAD))) {
            // The repository was reopened while this archiving was finishing, and may have accepted pushes since, so neither copy is replaced by the other
            throw new IOException("The repository " + live + " was reopened before its archiving was finished, its former directory " + unverified + " is kept");
        }
        // Another node may have restored the only copy since the HEAD check. Only publish into a vacant path.
        // Never move or delete the destination here, even if a concurrent writer has not created HEAD yet.
        if (!TempFileUtilService.publishIfAbsent(unverified, live)) {
            throw new IOException("Cannot put " + live + " back, the repository is in " + unverified);
        }
        retireArchive(live, zip);
        if (failure != null) {
            throw failure;
        }
        return false;
    }

    /**
     * A failed push can leave empty ref directories next to a ZIP. Remove only empty directories, never a file:
     * another node may have published a repository at this path since we checked HEAD.
     */
    private static void discardIfNotARepository(Path live, Path zip) throws IOException {
        if (!Files.isDirectory(live, LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(zip) || !Files.notExists(live.resolve(HEAD))) {
            return;
        }
        try (var paths = Files.walk(live)) {
            for (var path : paths.sorted(Comparator.reverseOrder()).toList()) {
                if (!Files.notExists(live.resolve(HEAD))) {
                    return;
                }
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    /** Renames a verified copy to a staging directory before deleting it so that the nightly job can finish an interrupted deletion. */
    private static void discard(Path directory, Path named) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        var trash = named.resolveSibling(named.getFileName() + STAGING_INFIX + UUID.randomUUID());
        if (TempFileUtilService.publishIfAbsent(directory, trash)) {
            deleteDirectory(trash);
        }
    }

    private static void deleteDirectory(Path directory) throws IOException {
        if (Files.exists(directory)) {
            FileUtils.delete(directory.toFile(), FileUtils.RECURSIVE);
        }
    }
}

package de.tum.cit.aet.jplag;

import java.io.EOFException;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** The v1 request body is a UTF-8 ZIP containing only ordinary files and directories. */
public final class SourceArchive {

    static final long MAX_BYTES = 512L * 1024 * 1024;

    private static final int MAX_ENTRIES = 50_000;

    private static final int MAX_DEPTH = 64;

    static final class DeadlineExceededException extends IOException {

        DeadlineExceededException(String message) {
            super(message);
        }
    }

    private SourceArchive() {
    }

    static void pack(Path sources, Path archive, long expiration, String language) throws IOException {
        if (!Files.isDirectory(sources, LinkOption.NOFOLLOW_LINKS)) {
            throw new AnalysisRejectedException("The submission root must be a directory");
        }
        byte[] buffer = new byte[64 * 1024];
        try (var zip = new ZipOutputStream(boundedFile(archive))) {
            Files.walkFileTree(sources, new SimpleFileVisitor<>() {

                private int entries;

                private long bytes;

                private void add(Path path, boolean directory) throws IOException {
                    var name = sources.relativize(path).toString().replace(File.separatorChar, '/');
                    checkDeadline(expiration);
                    validatePath(name);
                    if (++entries > MAX_ENTRIES) {
                        throw new AnalysisRejectedException("Too many entries in submission archive");
                    }
                    zip.putNextEntry(new ZipEntry(directory ? name + "/" : name));
                    if (!directory) {
                        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                            bytes += copy(input, zip, MAX_BYTES - bytes, expiration, buffer);
                        }
                    }
                    zip.closeEntry();
                }

                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) throws IOException {
                    checkDeadline(expiration);
                    if (!dir.equals(sources)) {
                        if (dir.getFileName().toString().equalsIgnoreCase(".git")) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        if (!sources.relativize(dir).toString().replace(File.separatorChar, '/').contains("\\")) {
                            add(dir, true);
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    // Checked for every file, so that a tree of files that are all left out cannot outlive the deadline either
                    checkDeadline(expiration);
                    // The parser only reads the files of its language. Everything else, such as the images of a project, is left out, so that it does not count
                    // towards the limits of the archive. This also leaves out a file whose path cannot be put into the archive, unless the parser would read it.
                    if (attributes.isRegularFile() && !file.getFileName().toString().equalsIgnoreCase(".git") && readsFile(language, file.getFileName().toString())) {
                        requireSize(attributes.size(), MAX_BYTES - bytes);
                        add(file, false);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
            checkDeadline(expiration);
        }
    }

    // Keep the suffixes in sync with the pinned worker languages, ArchiveLanguageTest of the worker compares them.
    // Unknown languages conservatively retain every file for validation.
    private static boolean readsFile(String language, String fileName) {
        var suffixes = fileExtensions(language);
        String normalized = fileName.toLowerCase(Locale.ROOT);
        return suffixes.isEmpty() || suffixes.stream().anyMatch(normalized::endsWith);
    }

    /** Source-file suffixes recognized by the archive for a worker language. An empty list means all files. */
    public static List<String> fileExtensions(String language) {
        return switch (language) {
            case "C", "C_PLUS_PLUS" -> List.of(".cpp", ".cxx", ".c++", ".c", ".cc", ".h", ".hpp", ".hh", ".hxx");
            case "C_SHARP" -> List.of(".cs");
            case "GO" -> List.of(".go");
            case "JAVA" -> List.of(".java");
            case "JAVASCRIPT" -> List.of(".js");
            case "KOTLIN" -> List.of(".kt");
            case "PYTHON" -> List.of(".py");
            case "R" -> List.of(".r");
            case "RUST" -> List.of(".rs");
            case "SWIFT" -> List.of(".swift");
            case "TYPESCRIPT" -> List.of(".ts", ".js");
            case "TEXT" -> List.of(".txt", ".asc", ".tex", ".md", ".rtf", ".csv", ".wiki", ".json", ".yaml", ".yml", ".xml");
            case null, default -> List.of();
        };
    }

    static void unpack(Path archive, Path sources, long expiration) throws IOException {
        Files.createDirectory(sources);
        byte[] buffer = new byte[64 * 1024];
        try (var zip = new ZipFile(archive.toFile())) {
            long bytes = 0;
            int entries = 0;
            for (var iterator = zip.entries(); iterator.hasMoreElements();) {
                ZipEntry entry = iterator.nextElement();
                if (++entries > MAX_ENTRIES) {
                    throw new AnalysisRejectedException("Too many entries in submission archive");
                }
                checkDeadline(expiration);
                String name = entry.getName();
                if (entry.isDirectory()) {
                    name = name.substring(0, name.length() - 1);
                }
                validatePath(name);
                Path output = sources.resolve(name);
                if (!Files.isDirectory(output.getParent(), LinkOption.NOFOLLOW_LINKS)) {
                    throw new AnalysisRejectedException("Invalid parent directory in submission archive");
                }
                try (var input = new CheckedInputStream(zip.getInputStream(entry), new CRC32())) {
                    long count;
                    if (entry.isDirectory()) {
                        Files.createDirectory(output);
                        count = copy(input, OutputStream.nullOutputStream(), 0, expiration, buffer);
                    }
                    else {
                        try (var file = Files.newOutputStream(output, StandardOpenOption.CREATE_NEW)) {
                            count = copy(input, file, MAX_BYTES - bytes, expiration, buffer);
                            bytes += count;
                        }
                    }
                    if (count != entry.getSize() || input.getChecksum().getValue() != entry.getCrc()) {
                        throw new AnalysisRejectedException("Incomplete submission archive entry");
                    }
                }
            }
            if (entries == 0) {
                throw new AnalysisRejectedException("The submission archive contains no entries");
            }
        }
        catch (ZipException | EOFException | FileAlreadyExistsException | NoSuchFileException | IllegalArgumentException e) {
            throw new AnalysisRejectedException("Invalid submission archive", e);
        }
    }

    private static void validatePath(String name) throws AnalysisRejectedException {
        if (name.length() > 4096 || name.contains("\\") || Path.of(name).getRoot() != null) {
            throw new AnalysisRejectedException("Invalid path in submission archive");
        }
        String[] parts = name.split("/", -1);
        if (parts.length > MAX_DEPTH) {
            throw new AnalysisRejectedException("Submission path is too deeply nested");
        }
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.equalsIgnoreCase(".git")) {
                throw new AnalysisRejectedException("Invalid path in submission archive");
            }
        }
    }

    private static void checkDeadline(long expiration) throws IOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Interrupted preparing JPlag sources");
        }
        if (System.currentTimeMillis() >= expiration) {
            throw new DeadlineExceededException("Timed out preparing JPlag sources");
        }
    }

    private static long copy(InputStream input, OutputStream output, long limit, long expiration, byte[] buffer) throws IOException {
        long total = 0;
        for (int count; (count = input.read(buffer)) != -1;) {
            checkDeadline(expiration);
            total += count;
            requireSize(total, limit);
            output.write(buffer, 0, count);
        }
        return total;
    }

    static void requireSize(long bytes, long limit) throws AnalysisRejectedException {
        if (bytes > limit) {
            throw new AnalysisRejectedException("JPlag job exceeds the 512 MiB size limit");
        }
    }

    /** Opens a file with the shared request and result size limit enforced on every write. */
    public static OutputStream boundedFile(Path file) throws IOException {
        return new FilterOutputStream(Files.newOutputStream(file)) {

            private long bytes;

            @Override
            public void write(int value) throws IOException {
                requireSize(++bytes, MAX_BYTES);
                out.write(value);
            }

            @Override
            public void write(byte[] data, int offset, int length) throws IOException {
                bytes += length;
                requireSize(bytes, MAX_BYTES);
                out.write(data, offset, length);
            }
        };
    }

    /** Cleanup must neither discard a completed result nor mask the failure of an analysis. */
    static void deleteTemporaryDirectory(Path directory) {
        try {
            deleteTree(directory);
        }
        catch (IOException e) {
            System.getLogger(SourceArchive.class.getName()).log(System.Logger.Level.WARNING, "Could not delete JPlag temporary directory " + directory, e);
        }
    }

    static void deleteTree(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
                if (failure != null) {
                    throw failure;
                }
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}

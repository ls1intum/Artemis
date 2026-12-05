package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.commons.codec.DecoderException;
import org.apache.commons.codec.net.PercentCodec;
import org.apache.commons.lang3.SystemUtils;

/** Inspects native access control metadata that Java's user-defined attribute view cannot see. */
final class ArchiveFilePermissions {

    private ArchiveFilePermissions() {
    }

    // The final newline frames one path, including paths containing newlines. Only shell builtins run before exec, so the scanner keeps the same PID.
    private static final String READ_PATH = """
            IFS= read -r root || exit 1
            while IFS= read -r line; do
                root="$root
            $line"
            done
            """;

    // On Linux POSIX access and default ACLs are in the system namespace. Some installations have Python but no getfattr.
    private static final String LIST_NATIVE_ATTRIBUTES = """
            import os, sys
            if sys.platform == 'darwin':
                import ctypes
                libc = ctypes.CDLL(None, use_errno=True)
                libc.listxattr.argtypes = [ctypes.c_char_p, ctypes.c_void_p, ctypes.c_size_t, ctypes.c_int]
                libc.listxattr.restype = ctypes.c_ssize_t
                names = ctypes.create_string_buffer(65536)
                def unsupported(path):
                    size = libc.listxattr(os.fsencode(path), names, len(names), 1)  # XATTR_NOFOLLOW
                    if size < 0:
                        raise OSError(ctypes.get_errno(), 'listxattr', path)
                    return bool(set(ctypes.string_at(names, size).split(b'\\0')) - {b'', b'com.apple.provenance'})
            else:
                def unsupported(path):
                    return bool(os.listxattr(path, follow_symlinks=False))
            def fail(error):
                raise error
            root = sys.stdin.buffer.read()[:-1]  # discard only the framing newline
            if unsupported(root):
                sys.exit(1)
            for directory, directories, files in os.walk(root, onerror=fail):
                for name in directories + files:
                    if unsupported(os.path.join(directory, name)):
                        sys.exit(1)
            """;

    static void verify(Path tree, RepositoryArchive.StagingGuard guard) throws IOException {
        if (SystemUtils.IS_OS_MAC) {
            check(List.of("/bin/sh", "-c", READ_PATH + "exec /usr/bin/find -P \"$root\" -acl -print -quit"), tree, guard);
        }
        else if (!SystemUtils.IS_OS_LINUX) {
            throw new ArchiveContents.UnsupportedRepositoryException("Cannot inspect repository access control lists on this platform");
        }
        var command = SystemUtils.IS_OS_LINUX && Files.isExecutable(Path.of("/usr/bin/getfattr"))
                ? List.of("/bin/sh", "-c", READ_PATH + "exec /usr/bin/getfattr -R -P -m - --absolute-names -- \"$root\"")
                : List.of("/usr/bin/python3", "-I", "-c", LIST_NATIVE_ATTRIBUTES);
        check(command, tree, guard);
    }

    private static void check(List<String> command, Path tree, RepositoryArchive.StagingGuard guard) throws IOException {
        // A clean tree produces no output. A traversal error on stderr must also defer conversion.
        var builder = new ProcessBuilder(command).directory(Path.of("/").toFile()).redirectErrorStream(true);
        builder.environment().put("LC_ALL", "C");
        var process = builder.start();
        try (var output = process.getInputStream()) {
            // A Unix file name can contain bytes that do not round-trip through a Java String. The URI preserves those bytes as percent escapes.
            try (var input = process.getOutputStream()) {
                var path = tree.toAbsolutePath().toUri().getRawPath();
                if (path.length() > 1 && path.endsWith("/")) {
                    path = path.substring(0, path.length() - 1); // toUri appends a slash to directory paths
                }
                input.write(new PercentCodec().decode(path.getBytes(US_ASCII)));
                input.write('\n');
            }
            catch (DecoderException invalidPath) {
                throw new IOException("Cannot encode repository path " + tree, invalidPath);
            }
            while (!process.waitFor(200, TimeUnit.MILLISECONDS)) {
                guard.checkpoint();
                if (output.available() > 0) {
                    throw new ArchiveContents.UnsupportedRepositoryException("Cannot preserve extended permissions or attributes at " + tree);
                }
            }
            if (process.exitValue() != 0 || output.read() != -1) {
                throw new ArchiveContents.UnsupportedRepositoryException("Cannot preserve extended permissions or attributes at " + tree);
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ArchiveContents.UnsupportedRepositoryException("Repository permission scan was interrupted");
        }
        finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}

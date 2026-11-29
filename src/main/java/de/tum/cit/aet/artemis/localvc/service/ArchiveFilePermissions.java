package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.SystemUtils;

/** Inspects native access control metadata that Java's user-defined attribute view cannot see. */
final class ArchiveFilePermissions {

    private ArchiveFilePermissions() {
    }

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
            root = sys.argv[1]
            if unsupported(root):
                sys.exit(1)
            for directory, directories, files in os.walk(root, onerror=fail):
                for name in directories + files:
                    if unsupported(os.path.join(directory, name)):
                        sys.exit(1)
            """;

    static void verify(Path tree, RepositoryArchive.StagingGuard guard) throws IOException {
        String path = tree.toAbsolutePath().toString();
        if (SystemUtils.IS_OS_MAC) {
            check(List.of("/usr/bin/find", "-P", path, "-acl", "-print", "-quit"), tree, guard);
        }
        else if (!SystemUtils.IS_OS_LINUX) {
            throw new ArchiveContents.UnsupportedRepositoryException("Cannot inspect repository access control lists on this platform");
        }
        var command = SystemUtils.IS_OS_LINUX && Files.isExecutable(Path.of("/usr/bin/getfattr"))
                ? List.of("/usr/bin/getfattr", "-R", "-P", "-m", "-", "--absolute-names", "--", path)
                : List.of("/usr/bin/python3", "-I", "-c", LIST_NATIVE_ATTRIBUTES, path);
        check(command, tree, guard);
    }

    private static void check(List<String> command, Path tree, RepositoryArchive.StagingGuard guard) throws IOException {
        // A clean tree produces no output. A traversal error on stderr must also defer conversion.
        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (var output = process.getInputStream()) {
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
            throw new IOException("Interrupted while inspecting repository permissions", e);
        }
        finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}

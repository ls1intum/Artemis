package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Bound the central directory before the ZIP library allocates its directory and entry index. Version 1 writes no ZIP comment. */
final class ArchiveZipLimits {

    private ArchiveZipLimits() {
    }

    static void checkCentralDirectory(Path archive, int maxEntries, long maxBytes) throws IOException {
        try (var file = FileChannel.open(archive, StandardOpenOption.READ)) {
            long end = file.size() - 22;
            var footer = read(file, end, 22);
            if (footer.getInt(0) != 0x06054b50 || footer.getInt(4) != 0 || footer.getShort(20) != 0) {
                throw new IOException("Invalid single-volume ZIP footer");
            }
            long count = Short.toUnsignedInt(footer.getShort(10));
            long length = Integer.toUnsignedLong(footer.getInt(12));
            long offset = Integer.toUnsignedLong(footer.getInt(16));
            if (end >= 20) {
                var locator = read(file, end - 20, 20);
                if (locator.getInt(0) == 0x07064b50) {
                    end = locator.getLong(8);
                    var zip64 = read(file, end, 56);
                    if (zip64.getInt(0) != 0x06064b50 || zip64.getLong(16) != 0) {
                        throw new IOException("Invalid ZIP64 footer");
                    }
                    count = zip64.getLong(32);
                    length = zip64.getLong(40);
                    offset = zip64.getLong(48);
                }
            }
            if (count < 1 || count > maxEntries || length < 46 || length > maxBytes || offset < 0 || offset != end - length) {
                throw new IOException("ZIP central directory exceeds archive limits");
            }
            // The declared count alone is insufficient: readers may scan to the next non-entry signature.
            var directory = read(file, offset, Math.toIntExact(length));
            for (int i = 0; i < count; i++) {
                int pos = directory.position();
                if (directory.remaining() < 46 || directory.getInt(pos) != 0x02014b50) {
                    throw new IOException("Truncated ZIP directory");
                }
                int size = 46 + Short.toUnsignedInt(directory.getShort(pos + 28)) + Short.toUnsignedInt(directory.getShort(pos + 30))
                        + Short.toUnsignedInt(directory.getShort(pos + 32));
                if (size > directory.remaining()) {
                    throw new IOException("Invalid ZIP entry length");
                }
                directory.position(pos + size);
            }
            if (directory.hasRemaining()) {
                throw new IOException("Unexpected ZIP directory entries");
            }
        }
    }

    private static ByteBuffer read(FileChannel file, long offset, int length) throws IOException {
        if (offset < 0 || offset > file.size() - length) {
            throw new IOException("ZIP record outside file bounds");
        }
        var buffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        while (buffer.hasRemaining()) {
            if (file.read(buffer, offset + buffer.position()) < 0) {
                throw new IOException("Truncated ZIP record");
            }
        }
        return buffer.flip();
    }
}

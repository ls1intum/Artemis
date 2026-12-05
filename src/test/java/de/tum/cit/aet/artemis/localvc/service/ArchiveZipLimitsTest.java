package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.commons.compress.archivers.zip.Zip64Mode;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ArchiveZipLimitsTest {

    @TempDir
    Path temp;

    @ParameterizedTest
    @EnumSource(value = Zip64Mode.class, names = { "Never", "Always" })
    void acceptsExactCountAndByteLimitsForBothDirectoryFormats(Zip64Mode mode) throws IOException {
        var path = writeTwoEntries(mode);
        var bytes = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN);
        int footer = bytes.capacity() - 22;
        long directorySize;
        if (mode == Zip64Mode.Always) {
            int zip64Footer = Math.toIntExact(bytes.getLong(footer - 12));
            directorySize = bytes.getLong(zip64Footer + 40);
        }
        else {
            directorySize = Integer.toUnsignedLong(bytes.getInt(footer + 12));
        }
        ArchiveZipLimits.checkCentralDirectory(path, 2, directorySize);
        assertThatThrownBy(() -> ArchiveZipLimits.checkCentralDirectory(path, 1, directorySize)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> ArchiveZipLimits.checkCentralDirectory(path, 2, directorySize - 1)).isInstanceOf(IOException.class);
    }

    @Test
    void rejectsTruncatedEntriesAndIncorrectDirectoryCounts() throws IOException {
        var path = writeTwoEntries(Zip64Mode.Never);
        byte[] original = Files.readAllBytes(path);
        int footer = original.length - 22;
        var bytes = ByteBuffer.wrap(original.clone()).order(ByteOrder.LITTLE_ENDIAN);
        // Each ordinary entry has a 46-byte header followed by the file name, extra data and comment.
        int firstEntry = bytes.getInt(footer + 16);
        bytes.putShort(firstEntry + 28, (short) (original.length + 1));
        FileUtils.writeByteArrayToFile(path.toFile(), bytes.array());
        assertThatThrownBy(() -> ArchiveZipLimits.checkCentralDirectory(path, 2, original.length)).isInstanceOf(IOException.class).hasMessageContaining("entry length");

        bytes = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putShort(footer + 8, (short) 1);
        bytes.putShort(footer + 10, (short) 1);
        FileUtils.writeByteArrayToFile(path.toFile(), original);
        assertThatThrownBy(() -> ArchiveZipLimits.checkCentralDirectory(path, 2, original.length)).isInstanceOf(IOException.class).hasMessageContaining("Unexpected ZIP directory");
    }

    @Test
    void rejectsIncompleteFilesAndDamagedZip64Footers() throws IOException {
        var path = writeTwoEntries(Zip64Mode.Always);
        var bytes = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN);
        int zip64Footer = Math.toIntExact(bytes.getLong(bytes.capacity() - 22 - 12));
        bytes.putInt(zip64Footer, 0);
        FileUtils.writeByteArrayToFile(path.toFile(), bytes.array());
        assertThatThrownBy(() -> ArchiveZipLimits.checkCentralDirectory(path, 2, bytes.capacity())).isInstanceOf(IOException.class).hasMessageContaining("ZIP64 footer");

        FileUtils.writeByteArrayToFile(path.toFile(), new byte[22]);
        assertThatThrownBy(() -> ArchiveZipLimits.checkCentralDirectory(path, 2, bytes.capacity())).isInstanceOf(IOException.class).hasMessageContaining("single-volume");
        FileUtils.writeByteArrayToFile(path.toFile(), new byte[21]);
        assertThatThrownBy(() -> ArchiveZipLimits.checkCentralDirectory(path, 2, bytes.capacity())).isInstanceOf(IOException.class).hasMessageContaining("outside file bounds");
    }

    private Path writeTwoEntries(Zip64Mode mode) throws IOException {
        var path = temp.resolve("two.zip");
        try (var out = new ZipArchiveOutputStream(path.toFile())) {
            out.setUseZip64(mode);
            for (var name : new String[] { "HEAD", "config" }) {
                out.putArchiveEntry(new ZipArchiveEntry(name));
                out.closeArchiveEntry();
            }
        }
        return path;
    }
}

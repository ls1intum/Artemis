package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceArchiveTest {

    @TempDir
    Path temp;

    @Test
    void rejectsInterruptedArchiveWrites() throws Exception {
        var sources = Files.createDirectory(temp.resolve("sources"));
        Files.writeString(sources.resolve("submission.txt"), "A student submission");
        var archive = temp.resolve("request.zip");
        SourceArchive.pack(sources, archive, Long.MAX_VALUE);
        try (var file = new RandomAccessFile(archive.toFile(), "rw")) {
            file.setLength(file.length() - 10);
        }
        assertThrows(AnalysisRejectedException.class, () -> SourceArchive.unpack(archive, temp.resolve("unpacked"), Long.MAX_VALUE));
    }

    @Test
    void rejectsOversizedSourcesBeforeReadingTheirContents() throws Exception {
        var sources = Files.createDirectory(temp.resolve("sources"));
        try (var sparse = new RandomAccessFile(sources.resolve("large.bin").toFile(), "rw")) {
            sparse.setLength(512L * 1024 * 1024 + 1);
        }
        var error = assertThrows(AnalysisRejectedException.class, () -> SourceArchive.pack(sources, temp.resolve("request.zip"), System.currentTimeMillis() + 1000));
        assertEquals("JPlag job exceeds the 512 MiB size limit", error.getMessage());
    }

    @Test
    void rejectsMalformedInputsWithoutSilentlyDroppingEntries() throws Exception {
        var archive = temp.resolve("request.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("student"));
            zip.write(1);
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("student/Main.java"));
            zip.write(2);
            zip.closeEntry();
        }
        assertThrows(AnalysisRejectedException.class, () -> SourceArchive.unpack(archive, temp.resolve("work"), Long.MAX_VALUE));
    }
}

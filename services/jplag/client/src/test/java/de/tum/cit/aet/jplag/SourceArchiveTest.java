package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.abort;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class SourceArchiveTest {

    @TempDir
    Path temp;

    @Test
    void excludesSymbolicLinksFromTheSourceArchive() throws Exception {
        var sources = Files.createDirectory(temp.resolve("sources"));
        try {
            Files.createSymbolicLink(sources.resolve("linked"), Files.writeString(temp.resolve("target"), "outside"));
        }
        catch (IOException | UnsupportedOperationException e) {
            abort("Symbolic links unavailable: " + e);
        }
        var archive = temp.resolve("request.zip");
        SourceArchive.pack(sources, archive, Long.MAX_VALUE, "JAVA");
        try (var zip = new ZipFile(archive.toFile())) {
            assertEquals(0, zip.size());
        }
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.MAC })
    void ignoresUnrepresentablePathsOnlyWhenTheLanguageIgnoresTheirFiles() throws Exception {
        var sources = Files.createDirectory(temp.resolve("sources"));
        Files.writeString(sources.resolve("Main.java"), "class Main {}");
        Files.writeString(sources.resolve("notes\\old.txt"), "notes");
        var nested = Files.createDirectory(sources.resolve("unused\\dir"));
        Files.writeString(nested.resolve("notes.txt"), "notes");
        var archive = temp.resolve("request.zip");
        SourceArchive.pack(sources, archive, Long.MAX_VALUE, "JAVA");
        try (var zip = new ZipFile(archive.toFile())) {
            assertEquals(List.of("Main.java"), zip.stream().map(ZipEntry::getName).toList());
        }
        Files.writeString(nested.resolve("Student.JAVA"), "class Student {}");
        assertThrows(AnalysisRejectedException.class, () -> SourceArchive.pack(sources, archive, Long.MAX_VALUE, "JAVA"));
    }

    @Test
    void distinguishesPreparationTimeoutFromOtherIoErrors() throws Exception {
        var sources = Files.createDirectory(temp.resolve("sources"));
        Files.writeString(sources.resolve("submission"), "input");
        var archive = temp.resolve("request.zip");
        SourceArchive.pack(sources, archive, Long.MAX_VALUE, "JAVA");
        assertThrows(SourceArchive.DeadlineExceededException.class, () -> SourceArchive.unpack(archive, temp.resolve("unpacked"), 0));
    }

    @Test
    void rejectsInterruptedArchiveWrites() throws Exception {
        var sources = Files.createDirectory(temp.resolve("sources"));
        Files.writeString(sources.resolve("submission.txt"), "A student submission");
        var archive = temp.resolve("request.zip");
        SourceArchive.pack(sources, archive, Long.MAX_VALUE, "JAVA");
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
        var archive = temp.resolve("request.zip");
        var error = assertThrows(AnalysisRejectedException.class, () -> SourceArchive.pack(sources, archive, Long.MAX_VALUE, "JAVA"));
        try (var zip = new ZipFile(archive.toFile())) {
            // The streaming fallback has already opened an entry by the time it discovers the size limit.
            assertEquals(0, zip.size());
        }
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

package de.tum.cit.aet.jplag.worker;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import de.jplag.reporting.FilePathUtil;
import de.jplag.reporting.reportobject.writer.JPlagResultWriter;

/** Writes the native JPlag entries into the worker's bounded result stream. */
final class NativeReportWriter implements JPlagResultWriter {
    private static final ObjectWriter JSON = new ObjectMapper().writer().without(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
    private final ZipOutputStream zip;

    NativeReportWriter(ZipOutputStream zip) {
        this.zip = zip;
    }

    @FunctionalInterface
    private interface EntryContent {
        void write() throws IOException;
    }

    private void entry(Path path, EntryContent content) {
        try {
            zip.putNextEntry(new ZipEntry(FilePathUtil.pathAsZipPath(path)));
            content.write();
            zip.closeEntry();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void addJsonEntry(Object json, Path path) {
        entry(path, () -> JSON.writeValue(zip, json));
    }

    @Override
    public void addFileContentEntry(Path path, File source) {
        entry(path, () -> Files.copy(source.toPath(), zip));
    }

    @Override
    public void writeStringEntry(String text, Path path) {
        entry(path, () -> zip.write(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    public void close() {
        // WorkerAnalysis owns the ZIP and closes it even when report generation fails.
    }
}

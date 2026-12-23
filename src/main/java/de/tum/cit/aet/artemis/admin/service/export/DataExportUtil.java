package de.tum.cit.aet.artemis.admin.service.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * A utility class for data export containing helper methods that are frequently used in the different services responsible for creating data exports.
 */
public final class DataExportUtil {

    private static final String COURSE_DIRECTORY_PREFIX = "course_";

    private DataExportUtil() {
        // Utility class
    }

    /**
     * Creates the given directory if it does not exist yet.
     *
     * @param directory the directory to create
     * @throws IOException if an error occurs while accessing the file system
     */
    public static void createDirectoryIfNotExistent(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            Files.createDirectories(directory);
        }
    }

    /**
     * Retrieves the path to the directory for the given course within the data export.
     *
     * @param workingDirectory the working directory where the data export is created
     * @param course           the course for which the directory should be retrieved
     * @return the path to the directory for the given course
     */
    static Path retrieveCourseDirPath(Path workingDirectory, Course course) {
        return retrieveCourseDirPath(workingDirectory, course.getShortName());
    }

    /** Resolves the same directory for exports that only read the course short name. */
    static Path retrieveCourseDirPath(Path workingDirectory, @Nullable String courseShortName) {
        return workingDirectory.resolve(COURSE_DIRECTORY_PREFIX + courseShortName);
    }
}

package de.tum.cit.aet.artemis.buildagent.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

import de.tum.cit.aet.artemis.localci.exception.LocalCIException;

/** The Gradle distribution and wrapper files shared by the grading template and the prepared container. */
final class GradleGradingWrapper {

    private static final Logger log = LoggerFactory.getLogger(GradleGradingWrapper.class);

    private static final String TEMPLATE_DIRECTORY = "templates/java/test/gradle/projectTemplate/";

    private static final String WRAPPER_PROPERTIES = "gradle/wrapper/gradle-wrapper.properties";

    private record Template(String distribution, Map<String, ObjectId> blobs) {
    }

    private static final @Nullable Template TEMPLATE = loadTemplate();

    private GradleGradingWrapper() {
    }

    private static @Nullable Template loadTemplate() {
        var blobs = new HashMap<String, ObjectId>();
        var properties = new Properties();
        try (var formatter = new ObjectInserter.Formatter()) {
            for (String path : List.of("gradlew", WRAPPER_PROPERTIES, "gradle/wrapper/gradle-wrapper.jar")) {
                byte[] content = new ClassPathResource(TEMPLATE_DIRECTORY + path).getContentAsByteArray();
                blobs.put(path, formatter.idFor(Constants.OBJ_BLOB, content));
                if (WRAPPER_PROPERTIES.equals(path)) {
                    properties.load(new ByteArrayInputStream(content));
                }
            }
            String name = StringUtils.substringAfterLast(properties.getProperty("distributionUrl"), "/");
            if (name == null || !name.endsWith(".zip")) {
                throw new IOException("Missing Gradle distribution ZIP in the grading template");
            }
            return new Template(Strings.CS.removeEnd(name, ".zip"), Map.copyOf(blobs));
        }
        catch (IOException e) {
            log.warn("Cannot prewarm Gradle containers because the bundled grading wrapper could not be read", e);
            return null;
        }
    }

    static String distribution() {
        if (TEMPLATE == null) {
            throw new LocalCIException("The wrapper of the Gradle grading template is unavailable");
        }
        return TEMPLATE.distribution();
    }

    static boolean matches(Path testRepository) {
        Path gitDirectory = testRepository.resolve(Constants.DOT_GIT);
        if (TEMPLATE == null || !Files.isDirectory(testRepository, LinkOption.NOFOLLOW_LINKS) || !Files.isDirectory(gitDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        // BuildJobExecutionService creates a fresh checkout for this job. Compare only tree entries, without opening any
        // checkout file or loading any exercise-controlled blob into memory.
        try (var repository = new FileRepositoryBuilder().setGitDir(gitDirectory.toFile()).setMustExist(true).build()) {
            ObjectId tree = repository.resolve("HEAD^{tree}");
            if (tree == null) {
                return false;
            }
            for (var entry : TEMPLATE.blobs().entrySet()) {
                try (var path = TreeWalk.forPath(repository, entry.getKey(), tree)) {
                    if (path == null || (path.getFileMode(0) != FileMode.REGULAR_FILE && path.getFileMode(0) != FileMode.EXECUTABLE_FILE)
                            || !path.getObjectId(0).equals(entry.getValue())) {
                        return false;
                    }
                }
            }
            return true;
        }
        catch (IOException | RuntimeException e) {
            log.debug("Could not check the Gradle wrapper of the build job", e);
            return false;
        }
    }
}

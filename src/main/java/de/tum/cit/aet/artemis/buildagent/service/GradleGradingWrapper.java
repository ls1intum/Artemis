package de.tum.cit.aet.artemis.buildagent.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Exact Git blobs of the Java grading wrappers shipped in a5bb83bf7a6, f2fb22608d7 and 18009fa3c44. */
enum GradleGradingWrapper {

    GRADLE_9_8_0("gradle-9.8.0-bin", "5097068a8d375f5bf0d15693fb5b3615c972a801", "9b7cb4af38a3bcfd7aea8919056099ac0d11eee9"),
    GRADLE_9_9_2("gradle-9.9.2-bin", "51cbd2a6f8121b2ce12daf979b128058fb9672ee", "d0d1a39c1f537238813e3f36df7524a05d7f6765"),
    GRADLE_9_9_4("gradle-9.9.4-bin", "51cbd2a6f8121b2ce12daf979b128058fb9672ee", "88babecb1b7e9598c5d26249a7dbbc5611a98039");

    private static final Logger log = LoggerFactory.getLogger(GradleGradingWrapper.class);

    private static final ObjectId LAUNCHER = ObjectId.fromString("249efbb032ce46a80c687c0723eb172e85f6a136");

    final String distribution;

    private final ObjectId jar;

    private final ObjectId properties;

    GradleGradingWrapper(String distribution, String jar, String properties) {
        this.distribution = distribution;
        this.jar = ObjectId.fromString(jar);
        this.properties = ObjectId.fromString(properties);
    }

    /** Check the fresh checkout's tree without reading or executing any exercise-controlled wrapper files. */
    static @Nullable GradleGradingWrapper detect(Path testRepository) {
        Path gitDirectory = testRepository.resolve(Constants.DOT_GIT);
        if (!Files.isDirectory(testRepository, LinkOption.NOFOLLOW_LINKS) || !Files.isDirectory(gitDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        try (var repository = new FileRepositoryBuilder().setGitDir(gitDirectory.toFile()).setMustExist(true).build()) {
            ObjectId tree = repository.resolve("HEAD^{tree}");
            if (tree == null || !LAUNCHER.equals(blob(repository, tree, "gradlew"))) {
                return null;
            }
            ObjectId jar = blob(repository, tree, "gradle/wrapper/gradle-wrapper.jar");
            ObjectId properties = blob(repository, tree, "gradle/wrapper/gradle-wrapper.properties");
            for (var wrapper : values()) {
                if (wrapper.jar.equals(jar) && wrapper.properties.equals(properties)) {
                    return wrapper;
                }
            }
        }
        catch (IOException e) {
            log.debug("Could not verify the Gradle wrapper in the test repository", e);
        }
        return null;
    }

    private static @Nullable ObjectId blob(Repository repository, ObjectId tree, String name) throws IOException {
        try (var path = TreeWalk.forPath(repository, name, tree)) {
            if (path == null || (path.getFileMode(0) != FileMode.REGULAR_FILE && path.getFileMode(0) != FileMode.EXECUTABLE_FILE)) {
                return null;
            }
            return path.getObjectId(0);
        }
    }
}

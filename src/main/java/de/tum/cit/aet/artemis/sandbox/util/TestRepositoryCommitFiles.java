package de.tum.cit.aet.artemis.sandbox.util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;

import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxState;

/**
 * Reads the files of a commit of an exercise-tests repository: the state of the sandbox, the pinned Ares version and the policy files, also from earlier
 * commits. Unlike a checkout, it never follows symbolic links.
 */
public final class TestRepositoryCommitFiles {

    private static final String GRADLE_BUILD_FILE = "build.gradle";

    private static final String MAVEN_BUILD_FILE = "pom.xml";

    private TestRepositoryCommitFiles() {
    }

    /**
     * Reads the Ares version that the build file of a commit pins.
     *
     * @param repository the exercise-tests repository
     * @param tree       the tree of the commit
     * @return the Ares version the build file of the commit pins; empty if it pins none
     * @throws IOException if the build file cannot be read
     */
    public static Optional<String> aresVersion(Repository repository, RevTree tree) throws IOException {
        BuildFiles buildFiles = buildFiles(repository, tree);
        return TestRepositoryFiles.parseAresVersion(buildFiles.gradleBuild(), buildFiles.mavenPom());
    }

    /**
     * Reads the build files at the root of a commit.
     *
     * @param repository the exercise-tests repository
     * @param tree       the tree of the commit
     * @return the build files of the commit
     * @throws IOException if a build file cannot be read
     */
    public static BuildFiles buildFiles(Repository repository, RevTree tree) throws IOException {
        return new BuildFiles(readFile(repository, tree, GRADLE_BUILD_FILE).orElse(null), readFile(repository, tree, MAVEN_BUILD_FILE).orElse(null));
    }

    /**
     * The places that pin the Ares version in a commit.
     *
     * @param buildFile the build file that pins the version, e.g. {@code build.gradle}
     * @param pins      the version of each pin, in the order of the file, e.g. {@code 2.2.1} for {@code aresVersion = '2.2.1'} or
     *                      {@code <ares.version>2.2.1</ares.version>}; the spacing and comments of a pin are left out, because they change no version
     */
    record AresPins(String buildFile, List<String> pins) {
    }

    /**
     * Like {@link TestRepositoryCheckout#detectBuildTool(java.nio.file.Path)}, for a commit.
     *
     * @param repository the exercise-tests repository
     * @param tree       the tree of the commit
     * @return the build tool of the commit, if it has a Gradle or Maven build file that pins an Ares version
     * @throws IOException if the build files cannot be read
     */
    public static Optional<BuildTool> detectBuildTool(Repository repository, RevTree tree) throws IOException {
        BuildFiles buildFiles = buildFiles(repository, tree);
        return TestRepositoryFiles.detectBuildTool(buildFiles.gradleBuild(), buildFiles.mavenPom());
    }

    /**
     * @return the places that pin the Ares version in the build file of the commit that pins it; empty if no build file pins one
     */
    static Optional<AresPins> aresPins(Repository repository, RevTree tree) throws IOException {
        BuildFiles buildFiles = buildFiles(repository, tree);
        return TestRepositoryFiles.detectBuildTool(buildFiles.gradleBuild(), buildFiles.mavenPom()).map(buildTool -> {
            boolean gradle = buildTool == BuildTool.GRADLE;
            List<String> pins = BuildFileSyntax.aresVersionPins(gradle ? buildFiles.gradleBuild() : buildFiles.mavenPom(), buildTool).stream().map(pin -> pin.group(2).trim())
                    .toList();
            return new AresPins(gradle ? GRADLE_BUILD_FILE : MAVEN_BUILD_FILE, pins);
        });
    }

    /**
     * Applies {@link TestRepositoryFiles#evaluate(Map, Function, BuildFiles)}
     * to a commit of the repository. Like the scan of a checkout, it only considers regular files, never symbolic links, and selects the Java sources with
     * {@link TestRepositoryFiles#isJavaSourcePath}, so build output is skipped in the same way.
     *
     * @param repository the exercise-tests repository
     * @param tree       the tree of the commit
     * @return the state of the sandbox in the commit
     * @throws IOException if a file of the commit cannot be read
     */
    public static SandboxState evaluate(Repository repository, RevTree tree) throws IOException {
        JavaSources sources = readJavaSources(repository, tree);
        return TestRepositoryFiles.evaluate(sources.read(), sources.oversized(), path -> readPolicyFile(repository, tree, path), buildFiles(repository, tree));
    }

    /**
     * The Java sources of a commit.
     *
     * @param read      the content of each source within {@link TestRepositoryFiles#MAX_SOURCE_SIZE}, by its path in the repository
     * @param oversized the paths of the sources above it, which were not loaded
     */
    private record JavaSources(Map<String, String> read, Set<String> oversized) {
    }

    /**
     * Reads the Java sources of a commit: only regular files, never symbolic links, selected with {@link TestRepositoryFiles#isJavaSourcePath}, and only if
     * they are not larger than {@link TestRepositoryFiles#MAX_SOURCE_SIZE}, which is checked before their content is loaded.
     *
     * @param repository the exercise-tests repository
     * @param tree       the tree of the commit
     * @return the content of each Java source, by its path in the repository
     * @throws IOException if a file of the commit cannot be read
     */
    public static Map<String, String> javaSources(Repository repository, RevTree tree) throws IOException {
        return readJavaSources(repository, tree).read();
    }

    private static JavaSources readJavaSources(Repository repository, RevTree tree) throws IOException {
        Map<String, ObjectId> files = new TreeMap<>();
        try (TreeWalk treeWalk = new TreeWalk(repository)) {
            treeWalk.addTree(tree);
            treeWalk.setRecursive(true);
            while (treeWalk.next()) {
                // TYPE_FILE covers regular and executable files, but not symbolic links, whose type is TYPE_SYMLINK.
                if ((treeWalk.getRawMode(0) & FileMode.TYPE_MASK) == FileMode.TYPE_FILE) {
                    files.put(treeWalk.getPathString(), treeWalk.getObjectId(0));
                }
            }
        }
        Map<String, String> javaSources = new TreeMap<>();
        Set<String> oversized = new TreeSet<>();
        for (Map.Entry<String, ObjectId> file : files.entrySet()) {
            if (TestRepositoryFiles.isJavaSourcePath(file.getKey(), files::containsKey)) {
                Optional<String> content = readWithinLimit(repository, file.getValue());
                if (content.isPresent()) {
                    javaSources.put(file.getKey(), content.get());
                }
                else {
                    oversized.add(file.getKey());
                }
            }
        }
        return new JavaSources(javaSources, oversized);
    }

    /**
     * Reads a policy file of a commit: only a regular file is read, and only if it is not larger than {@link SecurityPolicyYaml#MAX_POLICY_SIZE}, which is
     * checked before its content is loaded.
     *
     * @param repository the exercise-tests repository
     * @param tree       the tree of the commit
     * @param path       the path of the policy file in the repository
     * @return the content of the policy file, or the problem that prevents reading it
     */
    public static PolicyFileContent readPolicyFile(Repository repository, RevTree tree, String path) {
        try (TreeWalk treeWalk = TreeWalk.forPath(repository, path, tree)) {
            if (treeWalk == null) {
                return PolicyFileContent.failed(hasNonDirectoryParent(repository, tree, path) ? PolicyFileProblem.INVALID_PATH : PolicyFileProblem.MISSING);
            }
            if ((treeWalk.getRawMode(0) & FileMode.TYPE_MASK) != FileMode.TYPE_FILE) {
                return PolicyFileContent.failed(PolicyFileProblem.INVALID_PATH);
            }
            ObjectLoader loader = repository.open(treeWalk.getObjectId(0));
            if (loader.getSize() > SecurityPolicyYaml.MAX_POLICY_SIZE) {
                return PolicyFileContent.failed(PolicyFileProblem.TOO_LARGE);
            }
            // Like the reader of a checkout, a policy that is no valid UTF-8 cannot be read, instead of being read with replacement characters.
            return PolicyFileContent.of(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(loader.getBytes())).toString());
        }
        catch (IOException _) {
            return PolicyFileContent.failed(PolicyFileProblem.UNPARSEABLE);
        }
    }

    /**
     * @param repository the exercise-tests repository
     * @param tree       the tree of a commit
     * @param path       a path relative to the root of the repository
     * @return whether the commit has a file, a directory or a link at the path
     * @throws IOException if the tree cannot be read
     */
    public static boolean exists(Repository repository, RevTree tree, String path) throws IOException {
        try (TreeWalk entry = TreeWalk.forPath(repository, path, tree)) {
            return entry != null;
        }
    }

    /**
     * Like {@link PolicyChangeRules#liesBelowAFile(java.nio.file.Path, String, Set)} for a checkout: whether a directory above the path is a file or a link
     * of the commit, other than one of the given files, which the change deletes.
     *
     * @param repository the exercise-tests repository
     * @param tree       the tree of a commit
     * @param path       a path relative to the root of the repository
     * @param deleted    the files the change deletes, which no longer block a path below them
     * @return whether the path lies below a file of the commit
     * @throws IOException if the tree cannot be read
     */
    public static boolean liesBelowAFile(Repository repository, RevTree tree, String path, Set<String> deleted) throws IOException {
        for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
            String parentPath = path.substring(0, slash);
            try (TreeWalk parent = TreeWalk.forPath(repository, parentPath, tree)) {
                if (parent == null) {
                    return false;
                }
                if ((parent.getRawMode(0) & FileMode.TYPE_MASK) != FileMode.TYPE_TREE && !deleted.contains(parentPath)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A path whose parent is a symbolic link or a file is not found in a commit, but it is no missing file either: like in a checkout, it is an invalid
     * path that is never repaired.
     */
    private static boolean hasNonDirectoryParent(Repository repository, RevTree tree, String path) throws IOException {
        for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
            try (TreeWalk parent = TreeWalk.forPath(repository, path.substring(0, slash), tree)) {
                if (parent == null) {
                    return false;
                }
                if ((parent.getRawMode(0) & FileMode.TYPE_MASK) != FileMode.TYPE_TREE) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Reads a build file of a commit like {@link #javaSources}: a directory, a symbolic link or a submodule at its path, or a file larger than
     * {@link TestRepositoryFiles#MAX_SOURCE_SIZE}, counts as missing.
     */
    private static Optional<String> readFile(Repository repository, RevTree tree, String path) throws IOException {
        try (TreeWalk treeWalk = TreeWalk.forPath(repository, path, tree)) {
            if (treeWalk == null || (treeWalk.getRawMode(0) & FileMode.TYPE_MASK) != FileMode.TYPE_FILE) {
                return Optional.empty();
            }
            return readWithinLimit(repository, treeWalk.getObjectId(0));
        }
    }

    /** Loads the content of a file only if its size, which is known before loading, is within {@link TestRepositoryFiles#MAX_SOURCE_SIZE}. */
    private static Optional<String> readWithinLimit(Repository repository, ObjectId objectId) throws IOException {
        ObjectLoader loader = repository.open(objectId);
        if (loader.getSize() > TestRepositoryFiles.MAX_SOURCE_SIZE) {
            return Optional.empty();
        }
        return Optional.of(new String(loader.getBytes(), StandardCharsets.UTF_8));
    }

    /**
     * Finds the last version of a policy file in the history of the repository, so that activating the sandbox again restores it.
     *
     * @param repository the exercise-tests repository
     * @param path       a validated policy path
     * @return the policy file in the most recent commit of the branch that contained it, following first parents, or else of any merged branch, if the
     *         repository ever had one; its content is null if it exists but cannot be read, e.g. because it is too large or no valid UTF-8, in which case no
     *         older version is looked for
     * @throws IOException if the history cannot be read; then whether a version exists is unknown, so the caller must not generate one instead
     */
    public static Optional<PolicyFileContent> findPreviousPolicy(Repository repository, String path) throws IOException {
        try (RevWalk revWalk = new RevWalk(repository)) {
            ObjectId head = repository.resolve(Constants.HEAD);
            if (head == null) {
                return Optional.empty();
            }
            // The history of the exercise branch comes first: its first parents, newest first, so a later commit of a merged branch that still holds an older
            // version does not replace the version the branch had last.
            for (RevCommit commit = revWalk.parseCommit(head); commit != null; commit = commit.getParentCount() == 0 ? null : revWalk.parseCommit(commit.getParent(0))) {
                PolicyFileContent policy = readPolicyFile(repository, commit.getTree(), path);
                if (policy.problem() != PolicyFileProblem.MISSING) {
                    return Optional.of(policy);
                }
            }
            // Only if the branch never had the file, every commit is looked at, newest first, without simplifying the history by the path: a merge that deletes
            // the file is the same as the parent without it, so a walk filtered by the path would follow only that parent and miss the version on the other
            // side of the merge.
            revWalk.reset();
            revWalk.sort(RevSort.COMMIT_TIME_DESC);
            revWalk.markStart(revWalk.parseCommit(head));
            // next() reports a commit that cannot be read as an IOException, unlike the iterator, which wraps it in an unchecked exception.
            for (RevCommit commit = revWalk.next(); commit != null; commit = revWalk.next()) {
                PolicyFileContent policy = readPolicyFile(repository, commit.getTree(), path);
                // A commit without the file is skipped; any other version is the last one, also if it cannot be read.
                if (policy.problem() != PolicyFileProblem.MISSING) {
                    return Optional.of(policy);
                }
            }
            return Optional.empty();
        }
    }
}

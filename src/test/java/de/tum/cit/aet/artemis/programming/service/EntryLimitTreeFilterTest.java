package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.TreeFormatter;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.PathFilter;
import org.eclipse.jgit.treewalk.filter.TreeFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EntryLimitTreeFilterTest {

    @TempDir
    Path repositoryPath;

    private ObjectId treeWithFiles(Repository repository, int files) throws Exception {
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            ObjectId blob = inserter.insert(Constants.OBJ_BLOB, "x".getBytes(StandardCharsets.UTF_8));
            TreeFormatter formatter = new TreeFormatter();
            for (int index = 0; index < files; index++) {
                formatter.append("f%03d".formatted(index), FileMode.REGULAR_FILE, blob);
            }
            ObjectId tree = inserter.insert(formatter);
            inserter.flush();
            return tree;
        }
    }

    private int walk(Repository repository, ObjectId tree, TreeFilter filter) throws Exception {
        try (TreeWalk treeWalk = new TreeWalk(repository)) {
            treeWalk.addTree(tree);
            treeWalk.setRecursive(true);
            treeWalk.setFilter(filter);
            int returned = 0;
            while (treeWalk.next()) {
                returned++;
            }
            return returned;
        }
    }

    @Test
    void walkWithinTheLimitReturnsTheEntriesOfTheDelegate() throws Exception {
        try (Repository repository = Git.init().setDirectory(repositoryPath.toFile()).setBare(true).call().getRepository()) {
            ObjectId tree = treeWithFiles(repository, 5);

            assertThat(walk(repository, tree, new EntryLimitTreeFilter(TreeFilter.ALL, 5, Long.MAX_VALUE))).isEqualTo(5);
            assertThat(walk(repository, tree, new EntryLimitTreeFilter(PathFilter.create("f002"), 5, Long.MAX_VALUE))).isEqualTo(1);
        }
    }

    @Test
    void walkBeyondTheLimitFailsEvenWhenTheDelegateExcludesTheEntries() throws Exception {
        try (Repository repository = Git.init().setDirectory(repositoryPath.toFile()).setBare(true).call().getRepository()) {
            ObjectId tree = treeWithFiles(repository, 6);

            assertThatIOException().isThrownBy(() -> walk(repository, tree, new EntryLimitTreeFilter(TreeFilter.ALL, 5, Long.MAX_VALUE)))
                    .withMessageContaining("more than 5 entries");
            assertThatIOException().isThrownBy(() -> walk(repository, tree, new EntryLimitTreeFilter(PathFilter.create("f000"), 5, Long.MAX_VALUE)))
                    .withMessageContaining("more than 5 entries");
        }
    }

    @Test
    void blobIdsOfACommitAreListedWithinTheLimitAndRefusedBeyondIt() throws Exception {
        try (Repository repository = Git.init().setDirectory(repositoryPath.toFile()).setBare(true).call().getRepository()) {
            ObjectId folder = treeWithFiles(repository, 1000);
            ObjectId small;
            ObjectId large;
            try (ObjectInserter inserter = repository.newObjectInserter()) {
                small = commitOfFolders(inserter, folder, 2);
                // the same folder under many names: few objects, but more entries than the limit
                large = commitOfFolders(inserter, folder, RepositoryContentReader.MAX_TREE_ENTRIES / 1000);
                inserter.flush();
            }

            assertThat(RepositoryContentReader.readBlobIds(repository, small)).hasSize(2000).containsKey("d000/f999");
            assertThatIllegalArgumentException().isThrownBy(() -> RepositoryContentReader.readBlobIds(repository, large))
                    .withMessageContaining("more than " + RepositoryContentReader.MAX_TREE_ENTRIES + " entries");
        }
    }

    @Test
    void walkFailsWhenThePathsAddUpToMoreThanTheLimitWithFewEntries() throws Exception {
        try (Repository repository = Git.init().setDirectory(repositoryPath.toFile()).setBare(true).call().getRepository()) {
            ObjectId tree;
            try (ObjectInserter inserter = repository.newObjectInserter()) {
                // one file at the end of a chain of folders: few entries, but each path repeats all folders above it
                tree = treeWithFiles(repository, 1);
                for (int depth = 0; depth < 2000; depth++) {
                    TreeFormatter folder = new TreeFormatter();
                    folder.append("folder", FileMode.TREE, tree);
                    tree = inserter.insert(folder);
                }
                inserter.flush();
            }
            ObjectId chain = tree;

            assertThat(walk(repository, chain, new EntryLimitTreeFilter(TreeFilter.ALL, 5000, Long.MAX_VALUE))).isEqualTo(1);
            assertThatIOException().isThrownBy(() -> walk(repository, chain, new EntryLimitTreeFilter(TreeFilter.ALL, 5000, 1024 * 1024)))
                    .withMessageContaining("add up to more than 1048576 bytes");
        }
    }

    private static ObjectId commitOfFolders(ObjectInserter inserter, ObjectId folder, int folders) throws Exception {
        TreeFormatter root = new TreeFormatter();
        for (int index = 0; index < folders; index++) {
            root.append("d%03d".formatted(index), FileMode.TREE, folder);
        }
        CommitBuilder commit = new CommitBuilder();
        commit.setTreeId(inserter.insert(root));
        PersonIdent author = new PersonIdent("Test", "test@example.org");
        commit.setAuthor(author);
        commit.setCommitter(author);
        commit.setMessage("folders");
        return inserter.insert(commit);
    }
}

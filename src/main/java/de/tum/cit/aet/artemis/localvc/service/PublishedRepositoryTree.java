package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;

import org.eclipse.jgit.dircache.DirCacheCheckout;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.TreeFormatter;
import org.eclipse.jgit.revwalk.ObjectWalk;
import org.eclipse.jgit.revwalk.RevObject;

/** Transfers a published tree with its original names, blob IDs and file modes, independently of commit history and ignore rules. */
public final class PublishedRepositoryTree {

    private PublishedRepositoryTree() {
    }

    /**
     * Stage the source HEAD tree in a fresh target checkout, leaving its branch at the target's parent commit.
     *
     * @param source pinned source repository
     * @param target exclusively held working copy
     * @throws IOException if reading the source or checking out the tree fails
     */
    public static void stage(Repository source, Repository target) throws IOException {
        ObjectId tree;
        try (var inserter = target.newObjectInserter()) {
            var head = source.resolve(Constants.HEAD);
            tree = head == null ? inserter.insert(new TreeFormatter()) : copy(source, inserter, head);
            inserter.flush();
        }

        var index = target.lockDirCache();
        try {
            if (!new DirCacheCheckout(target, index, tree).checkout()) {
                throw new IOException("Could not check out all paths in the published repository tree");
            }
        }
        finally {
            index.unlock();
        }
    }

    static ObjectId copy(Repository source, ObjectInserter inserter, ObjectId treeish) throws IOException {
        try (var walk = new ObjectWalk(source); var existing = inserter.newReader()) {
            var tree = walk.parseTree(treeish);
            walk.markStart(tree);
            RevObject object;
            while ((object = walk.nextObject()) != null) {
                if (!existing.has(object)) {
                    var loader = walk.getObjectReader().open(object, object.getType());
                    try (var input = loader.openStream()) {
                        inserter.insert(object.getType(), loader.getSize(), input);
                    }
                }
            }
            return tree.copy();
        }
    }
}

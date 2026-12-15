package de.tum.cit.aet.artemis.programming.service;

import java.io.IOException;

import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

/**
 * Counts every entry that a tree walk looks at, including the ones that the wrapped filter excludes, and stops the walk when there are more than the limit or when their paths
 * add up to more than the limit for the paths. The second limit bounds the memory of a caller that keeps the paths: a tree within the first limit can still nest its folders so
 * deeply that the paths become very long.
 * <p>
 * A walk that only counts the entries it returns does not see the entries that a path filter rejects, or the subtrees that it enters on its own, so the work for a tree that
 * references the same subtrees many times would not be bounded.
 */
final class EntryLimitTreeFilter extends TreeFilter {

    private final TreeFilter delegate;

    private final int maxEntries;

    private final long maxPathBytes;

    private int visitedEntries;

    private long visitedPathBytes;

    EntryLimitTreeFilter(TreeFilter delegate, int maxEntries, long maxPathBytes) {
        this.delegate = delegate;
        this.maxEntries = maxEntries;
        this.maxPathBytes = maxPathBytes;
    }

    @Override
    public boolean include(TreeWalk walker) throws MissingObjectException, IncorrectObjectTypeException, IOException {
        if (++visitedEntries > maxEntries) {
            throw new LimitExceededException("The tree of the commit has more than " + maxEntries + " entries.");
        }
        visitedPathBytes += walker.getPathLength();
        if (visitedPathBytes > maxPathBytes) {
            throw new LimitExceededException("The paths in the tree of the commit add up to more than " + maxPathBytes + " bytes.");
        }
        return delegate.include(walker);
    }

    /** Signals that a tree has more entries or longer paths than the limits, so that a caller can tell it apart from a failure to read the repository. */
    static final class LimitExceededException extends IOException {

        LimitExceededException(String message) {
            super(message);
        }
    }

    @Override
    public boolean shouldBeRecursive() {
        return delegate.shouldBeRecursive();
    }

    @Override
    public TreeFilter clone() {
        return new EntryLimitTreeFilter(delegate.clone(), maxEntries, maxPathBytes);
    }
}

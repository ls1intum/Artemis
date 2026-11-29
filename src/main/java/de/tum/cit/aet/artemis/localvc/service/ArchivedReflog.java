package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jgit.lib.CheckoutEntry;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.ReflogEntry;
import org.eclipse.jgit.lib.ReflogReader;
import org.eclipse.jgit.util.RawParseUtils;

/** Parses the on-disk Git reflog backwards, parsing only as many entries as the historical query requests. */
final class ArchivedReflog implements ReflogReader {

    static final ArchivedReflog EMPTY = new ArchivedReflog(new byte[0]);

    private final byte[] bytes;

    ArchivedReflog(byte[] bytes) {
        this.bytes = bytes;
    }

    @Override
    public ReflogEntry getLastEntry() throws IOException {
        return getReverseEntry(0);
    }

    @Override
    public ReflogEntry getReverseEntry(int number) throws IOException {
        if (number < 0) {
            throw new IllegalArgumentException("Negative reflog offset");
        }
        var entries = getReverseEntries((int) Math.min((long) number + 1, bytes.length));
        return entries.size() > number ? entries.get(number) : null;
    }

    @Override
    public List<ReflogEntry> getReverseEntries() throws IOException {
        return getReverseEntries(Integer.MAX_VALUE);
    }

    @Override
    public List<ReflogEntry> getReverseEntries(int count) throws IOException {
        var result = new ArrayList<ReflogEntry>();
        int end = bytes.length;
        // A reflog append that was interrupted is invisible to the live JGit reader.
        while (end > 0 && bytes[end - 1] != '\n') {
            end--;
        }
        while (end > 0 && result.size() < count) {
            if (bytes[end - 1] == '\n') {
                end--;
            }
            int start = end;
            while (start > 0 && bytes[start - 1] != '\n') {
                start--;
            }
            if (end - start < 83 || bytes[start + 40] != ' ' || bytes[start + 81] != ' ') {
                throw new IOException("Malformed Git reflog entry");
            }
            int comment = start + 82;
            while (comment < end && bytes[comment] != '\t') {
                comment++;
            }
            try {
                result.add(new Entry(ObjectId.fromString(bytes, start), ObjectId.fromString(bytes, start + 41), RawParseUtils.parsePersonIdentOnly(bytes, start + 82),
                        comment < end ? RawParseUtils.decode(bytes, comment + 1, end) : ""));
            }
            catch (IllegalArgumentException e) {
                throw new IOException("Invalid Git reflog entry", e);
            }
            end = start;
        }
        return result;
    }

    private record Entry(ObjectId getOldId, ObjectId getNewId, PersonIdent getWho, String getComment) implements ReflogEntry {

        @Override
        public CheckoutEntry parseCheckout() {
            String prefix = "checkout: moving from ";
            if (!getComment.startsWith(prefix)) {
                return null;
            }
            int to = getComment.indexOf(" to ", prefix.length());
            return to == -1 ? null : new Checkout(getComment.substring(prefix.length(), to), getComment.substring(to + 4));
        }
    }

    private record Checkout(String getFromBranch, String getToBranch) implements CheckoutEntry {
    }
}

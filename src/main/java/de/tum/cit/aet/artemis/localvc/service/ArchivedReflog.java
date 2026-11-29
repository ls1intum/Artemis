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
        int end = lastCompleteEnd();
        for (int index = 0; end > 0; index++) {
            int start = entryStart(end);
            if (index == number) {
                return parse(start, end - 1);
            }
            end = start;
        }
        return null;
    }

    @Override
    public List<ReflogEntry> getReverseEntries() throws IOException {
        return getReverseEntries(Integer.MAX_VALUE);
    }

    @Override
    public List<ReflogEntry> getReverseEntries(int count) throws IOException {
        var result = new ArrayList<ReflogEntry>();
        int end = lastCompleteEnd();
        while (end > 0 && result.size() < count) {
            int start = entryStart(end);
            result.add(parse(start, end - 1));
            end = start;
        }
        return result;
    }

    private int lastCompleteEnd() {
        int end = bytes.length;
        while (end > 0 && bytes[end - 1] != '\n') {
            end--;
        }
        return end;
    }

    private int entryStart(int end) {
        int start = end - 1;
        while (start > 0 && bytes[start - 1] != '\n') {
            start--;
        }
        return start;
    }

    private ReflogEntry parse(int start, int end) throws IOException {
        if (end - start < 83 || bytes[start + 40] != ' ' || bytes[start + 81] != ' ') {
            throw new IOException("Malformed Git reflog entry");
        }
        int comment = start + 82;
        while (comment < end && bytes[comment] != '\t') {
            comment++;
        }
        try {
            return new Entry(ObjectId.fromString(bytes, start), ObjectId.fromString(bytes, start + 41), RawParseUtils.parsePersonIdentOnly(bytes, start + 82),
                    comment < end ? RawParseUtils.decode(bytes, comment + 1, end) : "");
        }
        catch (IllegalArgumentException e) {
            throw new IOException("Invalid Git reflog entry", e);
        }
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

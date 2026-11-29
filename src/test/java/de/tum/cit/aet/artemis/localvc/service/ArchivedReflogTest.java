package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ReflogEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchivedReflogTest {

    private static final String OLD = "1000000000000000000000000000000000000000";

    private static final String NEW = "2000000000000000000000000000000000000000";

    private static final String IDENT = "Ada <ada@example.org> 1710000000 +0100";

    @TempDir
    Path temp;

    @Test
    void preservesCheckoutHistoryIdentityAndBoundedReverseLookup() throws IOException {
        var first = OLD + " " + NEW + " " + IDENT + "\tcommit: Überarbeitung\n";
        var checkout = NEW + " " + OLD + " " + IDENT + "\tcheckout: moving from main to release/1\n";
        var logs = new ArchivedReflog((first + checkout).getBytes(UTF_8));

        assertThat(logs.getReverseEntries()).extracting(ReflogEntry::getComment).containsExactly("checkout: moving from main to release/1", "commit: Überarbeitung");
        var entry = logs.getLastEntry();
        assertThat(entry.getOldId()).isEqualTo(ObjectId.fromString(NEW));
        assertThat(entry.getNewId()).isEqualTo(ObjectId.fromString(OLD));
        assertThat(entry.getWho().getEmailAddress()).isEqualTo("ada@example.org");
        assertThat(entry.parseCheckout().getFromBranch()).isEqualTo("main");
        assertThat(entry.parseCheckout().getToBranch()).isEqualTo("release/1");
        assertThat(logs.getReverseEntry(1).parseCheckout()).isNull();
        assertThat(logs.getReverseEntry(2)).isNull();
        assertThat(logs.getReverseEntries(0)).isEmpty();
        assertThatThrownBy(() -> logs.getReverseEntry(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void missingReverseOffsetMatchesTheLiveReaderEvenAtTheLargestOffset() throws Exception {
        try (var git = Git.init().setBare(true).setDirectory(temp.toFile()).call()) {
            var path = temp.resolve("logs/HEAD");
            Files.createDirectories(path.getParent());
            FileUtils.writeStringToFile(path.toFile(), OLD + " " + NEW + " " + IDENT + "\tcommit: initial\npartial", StandardCharsets.UTF_8);
            var live = git.getRepository().getReflogReader(Constants.HEAD);
            var archived = new ArchivedReflog(Files.readAllBytes(path));
            assertThat(archived.getLastEntry().getComment()).isEqualTo(live.getLastEntry().getComment()).isEqualTo("commit: initial");
            assertThat(live.getReverseEntry(Integer.MAX_VALUE)).isNull();
            assertThat(new ArchivedReflog(Files.readAllBytes(path)).getReverseEntry(Integer.MAX_VALUE)).isNull();
        }
    }

    @Test
    void aMalformedNewerEntryDoesNotHideAnOlderEntryAtItsOffset() throws Exception {
        try (var git = Git.init().setBare(true).setDirectory(temp.toFile()).call()) {
            var path = Files.createDirectories(temp.resolve("logs")).resolve("HEAD");
            String suffix = " " + NEW + " " + IDENT + "\tvalid\n";
            FileUtils.writeStringToFile(path.toFile(), OLD + suffix + "z" + OLD.substring(1) + suffix, UTF_8);
            var live = git.getRepository().getReflogReader(Constants.HEAD);
            var archive = new ArchivedReflog(Files.readAllBytes(path));
            assertThat(archive.getReverseEntry(1).getOldId()).isEqualTo(live.getReverseEntry(1).getOldId()).isEqualTo(ObjectId.fromString(OLD));
            assertThat(archive.getReverseEntry(2)).isNull();
            assertThatThrownBy(() -> archive.getReverseEntries(2)).isInstanceOf(IOException.class);
        }
    }

    @Test
    void readsOnlyTheRequestedSuffixAndReportsCorruptionWhenReached() throws IOException {
        String valid = OLD + " " + NEW + " " + IDENT + "\tcheckout: moving from incomplete";
        var logs = new ArchivedReflog(("incomplete earlier record\n" + valid + "\n").getBytes(UTF_8));
        assertThat(logs.getReverseEntries(1)).extracting(ReflogEntry::getComment).containsExactly("checkout: moving from incomplete");
        assertThat(logs.getLastEntry().parseCheckout()).isNull();
        assertThatThrownBy(logs::getReverseEntries).isInstanceOf(IOException.class);

        var invalidId = new ArchivedReflog(("z" + OLD.substring(1) + " " + NEW + " " + IDENT + "\n").getBytes(UTF_8));
        assertThatThrownBy(invalidId::getLastEntry).isInstanceOf(IOException.class);
        var noComment = new ArchivedReflog((OLD + " " + NEW + " " + IDENT + "\n").getBytes(UTF_8));
        assertThat(noComment.getLastEntry().getComment()).isEmpty();
    }
}

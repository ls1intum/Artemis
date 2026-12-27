package de.tum.cit.aet.artemis.core.service.erroranalysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.aet.artemis.core.domain.ErrorLocation;
import de.tum.cit.aet.artemis.core.domain.ErrorSeverity;
import de.tum.cit.aet.artemis.core.service.erroranalysis.ErrorAnalysisBuffer.PendingGroup;
import de.tum.cit.aet.artemis.core.util.MutableClock;

class ErrorAnalysisBufferTest {

    private static final Instant START = Instant.parse("2026-11-01T12:00:00Z");

    private final MutableClock clock = new MutableClock(START);

    private ErrorAnalysisBuffer buffer;

    @BeforeEach
    void setUp() {
        buffer = new ErrorAnalysisBuffer(clock);
    }

    private static long hourOf(Instant instant) {
        return instant.toEpochMilli() / ErrorAnalysisBuffer.MILLIS_PER_HOUR;
    }

    /** Counts as many different errors of a location as it may keep groups, one per second. */
    private void fillWithGroups(ErrorLocation location, String message) {
        for (int i = 0; i < ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION; i++) {
            buffer.count(location, ErrorSeverity.ERROR, null, message + " " + (char) ('a' + i % 26) + (char) ('a' + i / 26 % 26) + (char) ('a' + i / 676));
            clock.advance(Duration.ofSeconds(1));
        }
    }

    @Test
    void groupsErrorsThatDifferOnlyInNumbersAndIdentifiers() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "ExerciseService: Could not find exercise 17");
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "ExerciseService: Could not find exercise 42");
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "ExerciseService: Could not find exercise   9");

        Map<String, PendingGroup> groups = buffer.snapshot();

        assertThat(groups).hasSize(1);
        PendingGroup group = groups.values().iterator().next();
        assertThat(group.pattern).isEqualTo("ExerciseService: Could not find exercise <n>");
        assertThat(group.perHour).containsExactly(Map.entry(hourOf(START), 3L));
    }

    @ParameterizedTest
    @CsvSource({ "Mail to barney.young@example.org failed, Mail to <email> failed", "Lost 6f1c1d9e-5a31-4c1b-9d2e-0a1b2c3d4e5f again, Lost <uuid> again",
            "Timeout after 30 seconds in 3 steps, Timeout after <n> seconds in <n> steps" })
    void replacesWhatTellsErrorsApartByPlaceholders(String message, String expectedPattern) {
        assertThat(ErrorAnalysisBuffer.toPattern(message)).isEqualTo(expectedPattern);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // a login, the key of a project, the name of a repository and the hash of a commit name one thing
            "User ab12cde was not found in the database | User <id> was not found in the database",
            "Fetch failed for /git/COURSE2627W08P03/course2627w08p03-ab12cde.git/info/refs | Fetch failed for /git/<id>/<id>-<id>.git/info/refs",
            "Could not read files at commit f993704245f0cd151ebe70bf0f4a5e16c013928a for exercise 21216 | Could not read files at commit <id> for exercise <n>",
            "Rejected the subscription of ab12cde to /topic/exercise/22076/newResults | Rejected the subscription of <id> to /topic/exercise/<n>/newResults",
            // a word that ends with its number, or that has one digit, keeps its letters
            "Could not find exercise17 | Could not find exercise<n>", "Base64 input of OAuth2User is invalid | Base<n> input of OAuth<n>User is invalid",
            // the code of an error names the kind of error
            "NG0750 | NG0750", "HHH000247: ErrorCode: 0, SQLState: 23505 | HHH000247: ErrorCode: <n>, SQLState: <n>" })
    void replacesAWordThatNamesOneThingAsAWhole(String message, String expectedPattern) {
        assertThat(ErrorAnalysisBuffer.toPattern(message)).isEqualTo(expectedPattern);
    }

    @Test
    void groupsErrorsThatDifferOnlyInTheLoginOfAUser() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.WARN, null, "AuthenticationProvider: User ab12cde was not found in the database");
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.WARN, null, "AuthenticationProvider: User xy34zab was not found in the database");

        assertThat(buffer.snapshot().values()).singleElement().satisfies(group -> assertThat(group.perHour).containsExactly(Map.entry(hourOf(START), 2L)));
    }

    @Test
    void doesNotKeepTheLoginOfAUserInThePattern() {
        String first = "Received ERROR {message=[There already is a subscription]} session=6f1c1d9e-5a31-4c1b-9d2e-0a1b2c3d4e5f, user=ge84won";
        String second = "Received ERROR {message=[There already is a subscription]} session=0a1b2c3d-5a31-4c1b-9d2e-6f1c1d9e4e5f, user=go57ref";

        assertThat(ErrorAnalysisBuffer.toPattern(first)).isEqualTo("Received ERROR {message=[There already is a subscription]} session=<uuid>, user=<user>")
                .isEqualTo(ErrorAnalysisBuffer.toPattern(second));
    }

    @Test
    void doesNotGroupErrorsOfDifferentLocationsOrSeverities() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "same message");
        buffer.count(ErrorLocation.CLIENT, ErrorSeverity.ERROR, null, "same message");
        buffer.count(ErrorLocation.CLIENT, ErrorSeverity.WARN, null, "same message");

        assertThat(buffer.snapshot()).hasSize(3);
    }

    @Test
    void doesNotCountAHint() {
        buffer.count(ErrorLocation.CLIENT, ErrorSeverity.INFO, null, "browser without passkeys");

        assertThat(buffer.snapshot()).isEmpty();
    }

    @Test
    void remembersWhenAnErrorHappenedFirstAndLastAndCountsPerHour() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");
        clock.advance(Duration.ofHours(5));
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");

        PendingGroup group = buffer.snapshot().values().iterator().next();

        assertThat(group.firstSeenMillis).isEqualTo(START.toEpochMilli());
        assertThat(group.lastSeenMillis).isEqualTo(START.plus(Duration.ofHours(5)).toEpochMilli());
        assertThat(group.perHour).containsExactly(Map.entry(hourOf(START), 1L), Map.entry(hourOf(START) + 5, 2L));
    }

    @Test
    void shortensALongMessage() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "word ".repeat(1_000));

        assertThat(buffer.snapshot().values().iterator().next().pattern).hasSize(ErrorAnalysisBuffer.MAX_MESSAGE_LENGTH);
    }

    @Test
    void forgetsWhatIsOlderThanTheLongestTimeSpan() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");
        clock.advance(Duration.ofDays(31));
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");

        assertThat(buffer.snapshot().values().iterator().next().perHour).containsOnlyKeys(hourOf(START) + 31 * 24);
    }

    @Test
    void keepsAtMostTheAllowedNumberOfGroupsAndForgetsTheOneSeenLongestAgo() {
        fillWithGroups(ErrorLocation.SERVER, "error kind");
        assertThat(buffer.snapshot()).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION);

        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "one more");

        Map<String, PendingGroup> groups = buffer.snapshot();
        assertThat(groups).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION);
        assertThat(groups.values()).extracting(group -> group.pattern).contains("one more");
        assertThat(groups.values()).extracting(group -> group.firstSeenMillis).doesNotContain(START.toEpochMilli());
    }

    @Test
    void theGroupsOfTheServerAndOfTheClientsHavePlacesOfTheirOwn() {
        fillWithGroups(ErrorLocation.SERVER, "error kind");
        fillWithGroups(ErrorLocation.CLIENT, "client error");

        Map<String, PendingGroup> groups = buffer.snapshot();
        assertThat(groups.values()).filteredOn(group -> group.location == ErrorLocation.SERVER).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION);
        assertThat(groups.values()).filteredOn(group -> group.location == ErrorLocation.CLIENT).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION);
    }

    @Test
    void aClientCannotPushTheGroupsOfTheServerOut() {
        fillWithGroups(ErrorLocation.SERVER, "error kind");
        Instant firstErrorOfAClient = clock.instant();

        fillWithGroups(ErrorLocation.CLIENT, "client error");
        buffer.count(ErrorLocation.CLIENT, ErrorSeverity.ERROR, null, "one more client error");

        Map<String, PendingGroup> groups = buffer.snapshot();
        assertThat(groups.values()).filteredOn(group -> group.location == ErrorLocation.SERVER).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION);
        // the place for the new group of a client was taken from the group of a client that was seen longest ago
        assertThat(groups.values()).filteredOn(group -> group.location == ErrorLocation.CLIENT).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION)
                .extracting(group -> group.firstSeenMillis).doesNotContain(firstErrorOfAClient.toEpochMilli());
    }

    @Test
    void theServerCannotPushTheGroupsOfTheClientsOut() {
        buffer.count(ErrorLocation.CLIENT, ErrorSeverity.ERROR, null, "the only client error");
        clock.advance(Duration.ofSeconds(1));

        fillWithGroups(ErrorLocation.SERVER, "error kind");
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "one more");

        Map<String, PendingGroup> groups = buffer.snapshot();
        assertThat(groups.values()).filteredOn(group -> group.location == ErrorLocation.SERVER).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION)
                .extracting(group -> group.pattern).contains("one more");
        assertThat(groups.values()).filteredOn(group -> group.location == ErrorLocation.CLIENT).extracting(group -> group.pattern).containsExactly("the only client error");
    }

    @Test
    void aVeryLongMessageIsShortenedToWhatGroupsAreComparedBy() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "word ".repeat(200_000));

        assertThat(buffer.snapshot().values()).singleElement().satisfies(group -> assertThat(group.pattern).hasSize(ErrorAnalysisBuffer.MAX_MESSAGE_LENGTH));
    }

    @Test
    void anEmailAddressThatTheCutOfALongMessageGoesThroughDoesNotLeaveItsStartInThePattern() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "1".repeat(1_190) + " Alice.Smith@example.org and more text");

        assertThat(buffer.snapshot().values()).singleElement().satisfies(group -> assertThat(group.pattern).doesNotContain("Alice").doesNotContain("Smith"));
    }

    @Test
    void aMessageWithoutAnySpaceThatIsTooLongIsNotKeptAsItIs() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "x".repeat(1_000_000));

        assertThat(buffer.snapshot().values()).singleElement().satisfies(group -> assertThat(group.pattern).isEqualTo("<too long>"));
    }

    @Test
    void restoringAFailedFlushKeepsTheLimitWhileNewGroupsArrive() {
        fillWithGroups(ErrorLocation.SERVER, "drained");
        Map<String, PendingGroup> failed = buffer.drain();
        fillWithGroups(ErrorLocation.SERVER, "arrived");

        buffer.restore(failed);

        assertThat(buffer.snapshot()).hasSize(ErrorAnalysisBuffer.MAX_GROUPS_PER_LOCATION);
    }

    @Test
    void drainTakesEverythingAndStartsAgain() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");

        Map<String, PendingGroup> drained = buffer.drain();

        assertThat(drained).hasSize(1);
        assertThat(buffer.snapshot()).isEmpty();
    }

    @Test
    void restoreAddsWhatWasNotWrittenToWhatWasCollectedMeanwhile() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");
        Map<String, PendingGroup> drained = buffer.drain();
        clock.advance(Duration.ofMinutes(1));
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");

        buffer.restore(drained);

        PendingGroup group = buffer.snapshot().values().iterator().next();
        assertThat(group.perHour).containsExactly(Map.entry(hourOf(START), 2L));
        assertThat(group.firstSeenMillis).isEqualTo(START.toEpochMilli());
        assertThat(group.lastSeenMillis).isEqualTo(START.plus(Duration.ofMinutes(1)).toEpochMilli());
    }

    @Test
    void aSnapshotIsACopy() {
        buffer.count(ErrorLocation.SERVER, ErrorSeverity.ERROR, null, "boom");

        buffer.snapshot().values().iterator().next().perHour.clear();

        assertThat(buffer.snapshot().values().iterator().next().perHour).hasSize(1);
    }
}

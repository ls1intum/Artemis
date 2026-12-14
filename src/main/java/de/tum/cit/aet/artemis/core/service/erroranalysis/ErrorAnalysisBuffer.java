package de.tum.cit.aet.artemis.core.service.erroranalysis;

import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.regex.Pattern;

import de.tum.cit.aet.artemis.core.domain.ErrorLocation;
import de.tum.cit.aet.artemis.core.domain.ErrorSeverity;

/**
 * Collects the errors that this node saw since it last handed them to the cluster, grouped by what they have in common.
 * <p>
 * The server logs through a Logback appender, which Logback creates outside of Spring, and a log call must never wait for the
 * cluster. The appender therefore only adds to this buffer, in memory, and {@link ErrorAnalysisService} writes what was
 * collected to the distributed data in batches. The buffer is bounded, so a node that nobody flushes, such as a build agent,
 * cannot grow it without limit. The appender and the Spring beans reach the one buffer through {@link #shared()}.
 * <p>
 * Only warnings and more serious errors are counted, a hint is not an error. Two errors are in one group if they have the same
 * location and severity and the same message once the numbers, identifiers and email addresses are replaced by placeholders,
 * so that {@code Could not find exercise 17} and {@code Could not find exercise 42} count together.
 * <p>
 * The errors of the server and the errors that clients report are bounded separately, see {@link #MAX_GROUPS_PER_LOCATION}, so
 * that neither can take the place of the other: a client reports without signing in and must not be able to push the errors of
 * the server out, and the server, which logs many different warnings, must not push the errors of the clients out either.
 */
public final class ErrorAnalysisBuffer {

    /** The most groups of one location that are kept, on this node and in the cluster. Every location has this many places of its own. */
    static final int MAX_GROUPS_PER_LOCATION = 1_000;

    /** How long an error is counted: the longest time span of the analysis. */
    static final Duration RETENTION = Duration.ofDays(30);

    /** The most characters of a message that are kept, which is also what the groups are compared by. */
    static final int MAX_MESSAGE_LENGTH = 300;

    static final long MILLIS_PER_HOUR = Duration.ofHours(1).toMillis();

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    /** The login of a user in {@code user=<login>}, as Spring logs it for a session. The login belongs to one person and splits a group into one group per person. */
    private static final Pattern USER = Pattern.compile("\\buser=[^\\s,\\]}]+");

    private static final Pattern UUID = Pattern.compile("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b");

    /** A run of letters and digits. A word is looked at as a whole, because only the whole word tells an identifier from a word with a number in it. */
    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9]+");

    /** The code of an error of Angular or Hibernate, such as {@code NG0750} or {@code HHH000247}. It names the kind of error, so it stays as it is. */
    private static final Pattern ERROR_CODE = Pattern.compile("(?:NG|HHH)\\d{3,}");

    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final ErrorAnalysisBuffer SHARED = new ErrorAnalysisBuffer(Clock.systemUTC());

    private final Clock clock;

    private Map<String, PendingGroup> pending = new HashMap<>();

    ErrorAnalysisBuffer(Clock clock) {
        this.clock = clock;
    }

    /**
     * The buffer of this node.
     *
     * @return the one buffer that the appender of the log and the Spring beans share
     */
    public static ErrorAnalysisBuffer shared() {
        return SHARED;
    }

    /**
     * Counts an error. An error that is less serious than a warning is ignored.
     *
     * @param location where the error happened
     * @param severity how serious the error is
     * @param version  the release that the error belongs to as the reporter states it, or {@code null} for the release of this node.
     *                     The service decides what it counts as, because only it knows the release that is running.
     * @param message  what went wrong, the numbers and identifiers in it do not tell groups apart
     */
    public void count(ErrorLocation location, ErrorSeverity severity, String version, String message) {
        if (!severity.isAtLeast(ErrorSeverity.WARN)) {
            return;
        }
        // the matching of the patterns can take a while for a long message, so it happens before the lock is taken: a log call must not wait for it
        String pattern = toPattern(message);
        add(location, severity, version, pattern);
    }

    private synchronized void add(ErrorLocation location, ErrorSeverity severity, String version, String pattern) {
        long now = clock.millis();
        pending.computeIfAbsent(keyOf(location, severity, version, pattern), key -> new PendingGroup(location, severity, version, pattern, now)).add(now);
        keepWithinLimit();
    }

    private void keepWithinLimit() {
        // no location can have more groups than it may keep while all groups together are not more than that
        while (pending.size() > MAX_GROUPS_PER_LOCATION) {
            boolean forgotten = false;
            for (ErrorLocation location : ErrorLocation.values()) {
                Optional<PendingGroup> oldest = chooseGroupToForget(pending.values(), location, group -> group.location, group -> group.lastSeenMillis);
                if (oldest.isPresent()) {
                    pending.values().remove(oldest.get());
                    forgotten = true;
                }
            }
            if (!forgotten) {
                return;
            }
        }
    }

    /**
     * Chooses the group to forget when a location has more groups than it may keep: the one of that location that was seen longest ago. The
     * groups of the other location are never chosen, so the errors of the server and the errors that clients report cannot take each other's
     * places.
     *
     * @param groups     the groups of all locations, including the one that was just added
     * @param location   the location whose groups are looked at
     * @param locationOf where the errors of a group happened
     * @param lastSeen   when the last error of a group happened
     * @param <G>        the kind of group
     * @return the group to forget, or nothing if the location has no more groups than it may keep
     */
    static <G> Optional<G> chooseGroupToForget(Collection<G> groups, ErrorLocation location, Function<G, ErrorLocation> locationOf, ToLongFunction<G> lastSeen) {
        List<G> groupsOfLocation = groups.stream().filter(group -> locationOf.apply(group) == location).toList();
        return groupsOfLocation.size() > MAX_GROUPS_PER_LOCATION ? groupsOfLocation.stream().min(Comparator.comparingLong(lastSeen)) : Optional.empty();
    }

    /**
     * Takes everything that was collected and starts again with an empty buffer.
     *
     * @return the groups that were collected, by their key
     */
    synchronized Map<String, PendingGroup> drain() {
        Map<String, PendingGroup> drained = pending;
        pending = new HashMap<>();
        return drained;
    }

    /**
     * Gives back what could not be handed to the cluster, so that the next flush tries again.
     *
     * @param notWritten the groups, with only the hours that were not written
     */
    synchronized void restore(Map<String, PendingGroup> notWritten) {
        notWritten.forEach((key, group) -> pending.merge(key, group, PendingGroup::mergedWith));
        // what was collected while the flush ran and what comes back together can be more than the buffer may hold
        keepWithinLimit();
    }

    /**
     * A copy of what was collected and not handed to the cluster yet, so that a query also sees the latest errors of this node.
     *
     * @return the groups that were collected, by their key
     */
    synchronized Map<String, PendingGroup> snapshot() {
        Map<String, PendingGroup> copy = new HashMap<>();
        pending.forEach((key, group) -> copy.put(key, group.copy()));
        return copy;
    }

    /**
     * Forgets everything that was collected.
     */
    synchronized void clear() {
        pending.clear();
    }

    static String keyOf(ErrorLocation location, ErrorSeverity severity, String version, String pattern) {
        return location + "|" + severity + "|" + (version == null ? "" : version) + "|" + pattern;
    }

    /**
     * Replaces what tells two otherwise identical errors apart by placeholders, and shortens the message.
     */
    static String toPattern(String message) {
        String bounded = bound(message);
        String pattern = EMAIL.matcher(bounded).replaceAll("<email>");
        pattern = USER.matcher(pattern).replaceAll("user=<user>");
        pattern = UUID.matcher(pattern).replaceAll("<uuid>");
        // the placeholders that are inserted consist of letters and of characters that are no part of a word, so they stay as they are
        pattern = WORD.matcher(pattern).replaceAll(word -> withoutWhatIdentifies(word.group()));
        pattern = WHITESPACE.matcher(pattern).replaceAll(" ").strip();
        return pattern.length() <= MAX_MESSAGE_LENGTH ? pattern : pattern.substring(0, MAX_MESSAGE_LENGTH);
    }

    /**
     * Replaces a word that names one thing, or the numbers in it.
     * <p>
     * A login such as {@code ab12cde}, the key of a project, the name of a repository and the hash of a commit mix letters and digits, and the
     * letters differ from one to the next, so replacing only the numbers would leave one group per user, exercise or commit. Such a word has at
     * least two digits and a letter behind its first digit, and it is replaced as a whole. A word that ends with its number, such as
     * {@code exercise17} or {@code Base64}, and a word with one digit, such as {@code OAuth2User}, keep their letters.
     */
    private static String withoutWhatIdentifies(String word) {
        if (ERROR_CODE.matcher(word).matches()) {
            return word;
        }
        int digits = 0;
        boolean letterBehindFirstDigit = false;
        for (int index = 0; index < word.length(); index++) {
            if (Character.isDigit(word.charAt(index))) {
                digits++;
            }
            else if (digits > 0) {
                letterBehindFirstDigit = true;
            }
        }
        if (digits == 0) {
            return word;
        }
        return digits >= 2 && letterBehindFirstDigit ? "<id>" : NUMBER.matcher(word).replaceAll("<n>");
    }

    /**
     * Cuts a long message to what is looked at, without the word that the cut goes through: the end of an email address that was cut off
     * would not be recognized, and the start of it would stay in the pattern.
     */
    private static String bound(String message) {
        if (message == null) {
            return "";
        }
        int limit = MAX_MESSAGE_LENGTH * 4;
        if (message.length() <= limit) {
            return message;
        }
        String cut = message.substring(0, limit);
        if (!Character.isWhitespace(message.charAt(limit))) {
            int lastSpace = lastWhitespace(cut);
            cut = lastSpace < 0 ? "<too long>" : cut.substring(0, lastSpace);
        }
        return cut;
    }

    private static int lastWhitespace(String text) {
        for (int index = text.length() - 1; index >= 0; index--) {
            if (Character.isWhitespace(text.charAt(index))) {
                return index;
            }
        }
        return -1;
    }

    /**
     * The errors of one group that were collected, counted per hour.
     */
    static final class PendingGroup {

        final ErrorLocation location;

        final ErrorSeverity severity;

        /** The release as the reporter states it, {@code null} for the release of this node. */
        final String version;

        final String pattern;

        long firstSeenMillis;

        long lastSeenMillis;

        /** The number of errors per hour, by the hours since the epoch. */
        final TreeMap<Long, Long> perHour = new TreeMap<>();

        PendingGroup(ErrorLocation location, ErrorSeverity severity, String version, String pattern, long now) {
            this.location = location;
            this.severity = severity;
            this.version = version;
            this.pattern = pattern;
            this.firstSeenMillis = now;
            this.lastSeenMillis = now;
        }

        void add(long now) {
            lastSeenMillis = now;
            perHour.merge(now / MILLIS_PER_HOUR, 1L, Long::sum);
            // forget what is older than anybody can ask for, which only matters on a node that nobody flushes
            perHour.headMap((now - RETENTION.toMillis()) / MILLIS_PER_HOUR).clear();
        }

        PendingGroup copy() {
            PendingGroup copy = new PendingGroup(location, severity, version, pattern, firstSeenMillis);
            copy.lastSeenMillis = lastSeenMillis;
            copy.perHour.putAll(perHour);
            return copy;
        }

        PendingGroup mergedWith(PendingGroup other) {
            firstSeenMillis = Math.min(firstSeenMillis, other.firstSeenMillis);
            lastSeenMillis = Math.max(lastSeenMillis, other.lastSeenMillis);
            other.perHour.forEach((hour, count) -> perHour.merge(hour, count, Long::sum));
            return this;
        }

        /**
         * What the cluster stores about this group.
         *
         * @param effectiveVersion the release that the group counts as, see {@link ErrorAnalysisService}
         * @return the state of the group
         */
        ErrorGroupState toState(String effectiveVersion) {
            return new ErrorGroupState(location, severity, effectiveVersion, pattern, firstSeenMillis, lastSeenMillis);
        }
    }
}

package de.tum.cit.aet.artemis.sandbox.util;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolation;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;

/**
 * Reads the accesses that Ares blocked from the message of a failed test case.
 * <p>
 * Ares reports what the supervised code must not do as a {@code SecurityException} and builds its message from its resource bundle
 * ({@code de/tum/cit/ase/ares/api/localization/messages.properties} of Ares 2.2.1) in the display language of the build, English or German. Every such message
 * starts with {@code Ares Security Error (Reason: Student-Code; Stage: Execution): } and continues with one of these texts:
 * <ul>
 * <li>an access Ares stopped while the test ran: {@code <caller> tried to illegally <action> <File|Network|Command|Thread> <resource> via <api> (called by
 * <method>) | <reason> but was blocked by Ares.}</li>
 * <li>an access Ares found in the compiled code before the test ran: {@code <caller> tried to illegally <action> via <api> (called by <type>) but was blocked by
 * Ares.}, where the action is a phrase like {@code access the file system} or {@code use reflection}; in a German build it is the German name of the rule
 * instead, like {@code Greift auf das Dateisystem zu}</li>
 * <li>a forbidden import: {@code The Supervised code tried to illegally import the forbidden package <package> but was blocked by Ares.}</li>
 * <li>any other text, e.g. about a class outside the supervised package, which is reported as it is</li>
 * </ul>
 * The German bundle is written with broken umlauts, in several ways, so an umlaut is matched in every form it arrives in. Messages of Ares about its own
 * failures ({@code Reason: Ares-Code}) are not accesses of the supervised code and are left out.
 */
public final class AresViolationMessages {

    /** Longer messages are cut: a message of Ares stands at the start of the failure of a test case. */
    private static final int MAX_MESSAGE_LENGTH = 20_000;

    /** A test case fails with one security error, and repeated lines add nothing. */
    private static final int MAX_VIOLATIONS = 20;

    /** The longest text kept for a part of a violation, so a huge path or command cannot fill the prompt and the result. */
    static final int MAX_TEXT_LENGTH = 500;

    /**
     * How an umlaut of a German message arrives: correctly, as the replacement character or the combining diaeresis without its vowel that the bundle of Ares
     * holds instead, as two letters, or as what a wrong encoding on the way makes of it. Plain words like "number" must not match, so no other ASCII does.
     */
    private static final String UMLAUT = "(?:[^\\x00-\\x7F]{1,2}|ue|\\?)";

    /**
     * The actions of the static analysis of Ares that a section of a security policy can permit; every other one needs a change of the code. Ares words the
     * English names of its rules as actions. It has no such wording for the German names, so a German message holds the name of the rule as it is.
     */
    private static final Map<Pattern, SecurityViolationCategory> STATIC_ACTIONS = Map.of(Pattern.compile("access the file system|Greift auf das Dateisystem zu"),
            SecurityViolationCategory.FILE, Pattern.compile("access the network|Greift auf das Netzwerk zu"), SecurityViolationCategory.NETWORK,
            Pattern.compile("execute a command|F" + UMLAUT + "hrt Befehle aus"), SecurityViolationCategory.COMMAND, Pattern.compile("manipulate threads|Manipuliert Threads"),
            SecurityViolationCategory.THREAD, Pattern.compile("import forbidden packages|Importiert verbotene Pakete"), SecurityViolationCategory.PACKAGE);

    /** Ares appends the method that made the call and why the access was denied to the method it names; the first one is not localized. */
    private static final List<String> API_SUFFIXES = List.of(" (called by ", " (aufgerufen von ", " | ");

    private static final List<Dialect> DIALECTS = List.of(
            new Dialect(Pattern.compile("Ares Security Error \\(Reason: Student-Code; Stage: Execution\\): "), " tried to illegally ", Pattern.compile(" via "),
                    Pattern.compile(" but was blocked by Ares\\."), Pattern.compile("The Supervised code tried to illegally import the forbidden package (\\S+)"),
                    Map.of("File", SecurityViolationCategory.FILE, "Network", SecurityViolationCategory.NETWORK, "Command", SecurityViolationCategory.COMMAND, "Thread",
                            SecurityViolationCategory.THREAD)),
            new Dialect(Pattern.compile("Ares Sicherheitsfehler \\(Grund: Student(?:en)?-Code; Phase: Ausf" + UMLAUT + "hrung\\): "), " hat versucht, illegal ",
                    Pattern.compile(" " + UMLAUT + "ber "), Pattern.compile("(?: auszuf" + UMLAUT + "hren)?, wurde jedoch von Ares blockiert\\."),
                    Pattern.compile("Der " + UMLAUT + "berwachte Code hat versucht, illegal die verbotenen Pakete (\\S+) zu importieren"),
                    Map.of("Datei", SecurityViolationCategory.FILE, "Netzwerk", SecurityViolationCategory.NETWORK, "Kommando", SecurityViolationCategory.COMMAND, "Thread",
                            SecurityViolationCategory.THREAD)));

    private AresViolationMessages() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * The texts of a language in which Ares reports a blocked access.
     *
     * @param header        starts every message about the supervised code
     * @param attempt       stands between the caller and what it tried to do
     * @param via           stands between what the caller tried to do and the method it used
     * @param blocked       ends the message of a blocked access
     * @param packageImport the message of a forbidden import without its end, with the package as its group
     * @param kinds         the words for the kinds of resources, which stand between the action and the resource
     */
    private record Dialect(Pattern header, String attempt, Pattern via, Pattern blocked, Pattern packageImport, Map<String, SecurityViolationCategory> kinds) {
    }

    /**
     * Reads the blocked accesses a message reports, in their order and without repetitions.
     *
     * @param message the message of a failed test case, e.g. with the exception class in front and a stack trace behind; null if the test case has none
     * @return the blocked accesses; empty if the message reports none
     */
    public static List<SecurityViolation> parse(@Nullable String message) {
        if (message == null) {
            return List.of();
        }
        String text = message.length() > MAX_MESSAGE_LENGTH ? message.substring(0, MAX_MESSAGE_LENGTH) : message;
        Set<SecurityViolation> violations = new LinkedHashSet<>();
        for (String line : text.split("\\R")) {
            parseLine(line).ifPresent(violations::add);
            if (violations.size() == MAX_VIOLATIONS) {
                break;
            }
        }
        return List.copyOf(violations);
    }

    private static Optional<SecurityViolation> parseLine(String line) {
        for (Dialect dialect : DIALECTS) {
            Matcher header = dialect.header().matcher(line);
            if (header.find()) {
                return Optional.of(parse(dialect, line.substring(header.end()).strip()));
            }
        }
        return Optional.empty();
    }

    /**
     * @param text the message behind its header
     */
    private static SecurityViolation parse(Dialect dialect, String text) {
        Matcher blocked = dialect.blocked().matcher(text);
        if (!blocked.find()) {
            return unread(text);
        }
        String body = text.substring(0, blocked.start());
        Matcher packageImport = dialect.packageImport().matcher(body);
        if (packageImport.matches()) {
            return new SecurityViolation(SecurityViolationCategory.PACKAGE, "import", shortened(packageImport.group(1)), null, null);
        }
        int attempt = body.indexOf(dialect.attempt());
        Matcher via = dialect.via().matcher(body);
        if (attempt < 0 || !via.find(attempt + dialect.attempt().length())) {
            return unread(text);
        }
        String caller = shortened(body.substring(0, attempt));
        String access = body.substring(attempt + dialect.attempt().length(), via.start());
        String api = shortened(withoutSuffixes(body.substring(via.end())));
        String[] words = access.split(" ", 3);
        SecurityViolationCategory kind = words.length == 3 ? dialect.kinds().get(words[1]) : null;
        if (kind != null) {
            return new SecurityViolation(kind, shortened(words[0]), shortened(words[2]), caller, api);
        }
        // The static analysis names no resource, only what the code does.
        SecurityViolationCategory category = STATIC_ACTIONS.entrySet().stream().filter(action -> action.getKey().matcher(access).matches()).map(Map.Entry::getValue).findFirst()
                .orElse(SecurityViolationCategory.OTHER);
        return new SecurityViolation(category, shortened(access), null, caller, api);
    }

    /**
     * A security error about the supervised code that names no blocked access in a known form, e.g. a class outside the supervised package: it is kept with
     * its text, so that it is never lost.
     */
    private static SecurityViolation unread(String text) {
        return new SecurityViolation(SecurityViolationCategory.OTHER, shortened(text), null, null, null);
    }

    private static String withoutSuffixes(String api) {
        int end = api.length();
        for (String suffix : API_SUFFIXES) {
            int index = api.indexOf(suffix);
            if (index >= 0 && index < end) {
                end = index;
            }
        }
        return api.substring(0, end);
    }

    private static String shortened(String text) {
        String stripped = text.strip();
        return stripped.length() > MAX_TEXT_LENGTH ? stripped.substring(0, MAX_TEXT_LENGTH) : stripped;
    }
}

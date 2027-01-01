package de.tum.cit.aet.artemis.sandbox.util;

import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationFeedbackLevel;
import de.tum.cit.aet.artemis.sandbox.domain.TestInputOutputManager;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.FeedbackDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.OutputDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.TimeoutDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.VisibilityDTO;

/**
 * Reads, renders and checks the section {@code theFollowingTestBehaviorIsConfigured} of a policy file for {@link PolicyDocuments}. Only policy format 2 has
 * the settings of the section, which no Ares release up to 2.2.2 reads, see {@code sandbox/ares-compatibility.yml}.
 */
final class PolicyTestBehavior {

    static final String BEHAVIOR_KEY = "theFollowingTestBehaviorIsConfigured";

    private static final String TIMEOUT_KEY = "regardingTheStrictTimeoutForTheTestCases";

    private static final String LIMIT_KEY = "theStrictTimeoutIs";

    private static final String GRACE_KEY = "theGracePeriodIs";

    private static final String OUTPUT_KEY = "regardingTheOutputOfTheTestCases";

    private static final String MIRRORED_KEY = "theOutputIsMirrored";

    private static final String CHARACTERS_KEY = "theMaximumNumberOfOutputCharactersIs";

    private static final String MANAGED_BY_KEY = "theInputAndOutputAreManagedBy";

    private static final String CUSTOM_MANAGER_KEY = "theCustomInputAndOutputManagerIs";

    private static final String FEEDBACK_KEY = "regardingTheFailureFeedbackForTheTestCases";

    private static final String PRIVILEGED_KEY = "onlyPrivilegedExceptionsAreReported";

    private static final String MESSAGE_KEY = "theFailureMessageForOtherExceptionsIs";

    private static final String LEVEL_KEY = "theSecurityViolationFeedbackLevelIs";

    private static final String VISIBILITY_KEY = "regardingTheVisibilityAndScheduleOfTheTestCases";

    private static final String DEADLINE_KEY = "theDeadlineIs";

    private static final String EXTENSION_KEY = "theDeadlineIsExtendedBy";

    private static final String RUN_BEFORE_KEY = "theHiddenTestsAreRunBefore";

    private static final String OTHERS_HIDDEN_KEY = "testsNotListedHereAreHidden";

    private static final String HIDDEN_KEY = "theFollowingTestsAreHidden";

    private static final String PUBLIC_KEY = "theFollowingTestsArePublic";

    /** The lists that Ares reads as empty if a policy omits them. */
    static final Set<String> OPTIONAL_LISTS = Set.of(HIDDEN_KEY, PUBLIC_KEY);

    /** The largest whole number that does not change on its way through the client. */
    private static final BigInteger MAX_CHARACTERS = BigInteger.valueOf((1L << 53) - 1);

    private static final Duration MAX_GRACE_PERIOD = Duration.ofDays(1);

    private static final Pattern DURATION = Pattern.compile("(\\d{1,19}) ([A-Z]+)");

    private static final Pattern DATE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})[ T](\\d{2}:\\d{2}(?::\\d{2})?) (\\S+)");

    private static final String IDENTIFIER = "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+";

    private static final Pattern CLASS_NAME = Pattern.compile(IDENTIFIER + "(?:\\." + IDENTIFIER + ")*+");

    /** A test class, or one of its test cases as {@code Class#method}. */
    private static final Pattern TEST = Pattern.compile(CLASS_NAME.pattern() + "(?:#" + IDENTIFIER + ")?");

    private static final String INDENT = "  ";

    private PolicyTestBehavior() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Reads the section.
     *
     * @param section the section as read from the YAML; null if the policy has none
     * @return the settings; null if the policy configures none
     * @throws PolicyDocuments.UnsupportedContentException if the section has a field or value the editor cannot represent
     */
    static @Nullable SandboxTestBehaviorDTO read(@Nullable Object section) {
        if (section == null) {
            return null;
        }
        Map<?, ?> behavior = PolicyDocuments.mapping(section, Set.of(TIMEOUT_KEY, OUTPUT_KEY, FEEDBACK_KEY, VISIBILITY_KEY));
        return behavior.isEmpty() ? null
                : new SandboxTestBehaviorDTO(readTimeout(behavior.get(TIMEOUT_KEY)), readOutput(behavior.get(OUTPUT_KEY)), readFeedback(behavior.get(FEEDBACK_KEY)),
                        readVisibility(behavior.get(VISIBILITY_KEY)));
    }

    private static @Nullable TimeoutDTO readTimeout(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        Map<?, ?> timeout = PolicyDocuments.mapping(value, Set.of(LIMIT_KEY, GRACE_KEY));
        return new TimeoutDTO(PolicyDocuments.text(timeout.get(LIMIT_KEY)), PolicyDocuments.optionalText(timeout.get(GRACE_KEY)));
    }

    private static @Nullable OutputDTO readOutput(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        Map<?, ?> output = PolicyDocuments.mapping(value, Set.of(MIRRORED_KEY, CHARACTERS_KEY, MANAGED_BY_KEY, CUSTOM_MANAGER_KEY));
        Object characters = output.get(CHARACTERS_KEY);
        return new OutputDTO(optionalFlag(output.get(MIRRORED_KEY)), characters == null ? null : PolicyDocuments.integer(characters, MAX_CHARACTERS).longValue(),
                constant(TestInputOutputManager.class, output.get(MANAGED_BY_KEY)), PolicyDocuments.optionalText(output.get(CUSTOM_MANAGER_KEY)));
    }

    private static @Nullable FeedbackDTO readFeedback(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        Map<?, ?> feedback = PolicyDocuments.mapping(value, Set.of(PRIVILEGED_KEY, MESSAGE_KEY, LEVEL_KEY));
        return new FeedbackDTO(optionalFlag(feedback.get(PRIVILEGED_KEY)), PolicyDocuments.optionalText(feedback.get(MESSAGE_KEY)),
                constant(SecurityViolationFeedbackLevel.class, feedback.get(LEVEL_KEY)));
    }

    private static @Nullable VisibilityDTO readVisibility(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        Map<?, ?> visibility = PolicyDocuments.mapping(value, Set.of(DEADLINE_KEY, EXTENSION_KEY, RUN_BEFORE_KEY, OTHERS_HIDDEN_KEY, HIDDEN_KEY, PUBLIC_KEY));
        return new VisibilityDTO(PolicyDocuments.text(visibility.get(DEADLINE_KEY)), PolicyDocuments.optionalText(visibility.get(EXTENSION_KEY)),
                PolicyDocuments.optionalText(visibility.get(RUN_BEFORE_KEY)), PolicyDocuments.flag(visibility.get(OTHERS_HIDDEN_KEY)), tests(visibility.get(HIDDEN_KEY)),
                tests(visibility.get(PUBLIC_KEY)));
    }

    private static List<String> tests(@Nullable Object value) {
        return value == null ? List.of() : PolicyDocuments.texts(value);
    }

    private static @Nullable Boolean optionalFlag(@Nullable Object value) {
        return value == null ? null : PolicyDocuments.flag(value);
    }

    private static <E extends Enum<E>> @Nullable E constant(Class<E> type, @Nullable Object value) {
        if (value == null) {
            return null;
        }
        String name = PolicyDocuments.text(value);
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equals(name)) {
                return constant;
            }
        }
        throw new PolicyDocuments.UnsupportedContentException();
    }

    /**
     * Renders the section with the settings that are present.
     *
     * @param behavior the settings; null if there are none
     * @param indent   the indentation of the section
     * @return the lines of the section; empty if nothing is configured
     */
    static String render(@Nullable SandboxTestBehaviorDTO behavior, String indent) {
        if (behavior == null) {
            return "";
        }
        String category = indent + INDENT;
        String field = category + INDENT;
        StringBuilder categories = new StringBuilder();
        if (behavior.timeout() != null) {
            appendCategory(categories, category, TIMEOUT_KEY, quoted(field, LIMIT_KEY, behavior.timeout().limit()) + quoted(field, GRACE_KEY, behavior.timeout().gracePeriod()));
        }
        if (behavior.output() != null) {
            OutputDTO output = behavior.output();
            appendCategory(categories, category, OUTPUT_KEY, plain(field, MIRRORED_KEY, output.mirrored()) + plain(field, CHARACTERS_KEY, output.maximumCharacters())
                    + plain(field, MANAGED_BY_KEY, output.managedBy()) + quoted(field, CUSTOM_MANAGER_KEY, output.customManager()));
        }
        if (behavior.feedback() != null) {
            FeedbackDTO feedback = behavior.feedback();
            appendCategory(categories, category, FEEDBACK_KEY,
                    plain(field, PRIVILEGED_KEY, feedback.privilegedOnly()) + quoted(field, MESSAGE_KEY, feedback.message()) + plain(field, LEVEL_KEY, feedback.violationLevel()));
        }
        if (behavior.visibility() != null) {
            VisibilityDTO visibility = behavior.visibility();
            appendCategory(categories, category, VISIBILITY_KEY,
                    quoted(field, DEADLINE_KEY, visibility.deadline()) + quoted(field, EXTENSION_KEY, visibility.extension())
                            + quoted(field, RUN_BEFORE_KEY, visibility.runBefore()) + plain(field, OTHERS_HIDDEN_KEY, visibility.hideOtherTests())
                            + list(field, HIDDEN_KEY, visibility.hiddenTests()) + list(field, PUBLIC_KEY, visibility.publicTests()));
        }
        return categories.isEmpty() ? "" : indent + BEHAVIOR_KEY + ":\n" + categories;
    }

    private static void appendCategory(StringBuilder yaml, String indent, String key, String fields) {
        if (!fields.isEmpty()) {
            yaml.append(indent).append(key).append(":\n").append(fields);
        }
    }

    private static String quoted(String indent, String key, @Nullable String value) {
        return value == null ? "" : plain(indent, key, PolicyDocuments.quote(value));
    }

    private static String plain(String indent, String key, @Nullable Object value) {
        return value == null ? "" : indent + key + ": " + value + "\n";
    }

    private static String list(String indent, String key, List<String> entries) {
        if (entries.isEmpty()) {
            return indent + key + ": [ ]\n";
        }
        StringBuilder yaml = new StringBuilder(indent + key + ":\n");
        entries.forEach(entry -> yaml.append(indent).append(INDENT).append("- ").append(PolicyDocuments.quote(entry)).append('\n'));
        return yaml.toString();
    }

    /**
     * Checks the values against the rules of Ares, so that a saved policy does not fail every test.
     *
     * @param behavior the settings
     * @param problems receives one message per problem
     */
    static void validate(SandboxTestBehaviorDTO behavior, List<String> problems) {
        if (behavior.timeout() != null) {
            validateTimeout(behavior.timeout(), problems);
        }
        if (behavior.output() != null) {
            validateOutput(behavior.output(), problems);
        }
        if (behavior.visibility() != null) {
            validateVisibility(behavior.visibility(), problems);
        }
    }

    private static void validateTimeout(TimeoutDTO timeout, List<String> problems) {
        if (duration(timeout.limit()).filter(Duration::isPositive).isEmpty()) {
            problems.add("The time limit of the test cases must be a positive duration, e.g. 2 SECONDS.");
        }
        if (timeout.gracePeriod() != null && duration(timeout.gracePeriod()).filter(grace -> grace.compareTo(MAX_GRACE_PERIOD) <= 0).isEmpty()) {
            problems.add("The grace period of the test cases must be a duration of at most one day, e.g. 500 MILLISECONDS.");
        }
    }

    private static void validateOutput(OutputDTO output, List<String> problems) {
        if (output.maximumCharacters() != null && (output.maximumCharacters() <= 0 || output.maximumCharacters() > MAX_CHARACTERS.longValue())) {
            problems.add("The maximum number of output characters must be between 1 and " + MAX_CHARACTERS + ".");
        }
        boolean custom = output.managedBy() == TestInputOutputManager.CUSTOM;
        if (custom != (output.customManager() != null) || (custom && !CLASS_NAME.matcher(output.customManager()).matches())) {
            problems.add("A custom input and output manager needs the name of its class, and only a custom one has it.");
        }
        if (output.managedBy() == TestInputOutputManager.NONE && (output.mirrored() != null || output.maximumCharacters() != null)) {
            problems.add("Without an input and output manager, the output can neither be mirrored nor limited.");
        }
    }

    private static void validateVisibility(VisibilityDTO visibility, List<String> problems) {
        Optional<ZonedDateTime> deadline = date(visibility.deadline());
        if (deadline.isEmpty()) {
            problems.add("The deadline of the hidden test cases must be a date with a time zone, e.g. 2026-12-24 23:59 Europe/Berlin.");
        }
        if (visibility.extension() != null && duration(visibility.extension()).filter(Duration::isPositive).isEmpty()) {
            problems.add("The extension of the deadline must be a positive duration, e.g. 36 HOURS.");
        }
        if (visibility.runBefore() != null) {
            Optional<ZonedDateTime> runBefore = date(visibility.runBefore());
            if (runBefore.isEmpty() || (deadline.isPresent() && !runBefore.get().isBefore(deadline.get()))) {
                problems.add("The date before which hidden test cases run must have a time zone and lie before the deadline.");
            }
        }
        if (!visibility.hiddenTests().stream().allMatch(PolicyTestBehavior::isTest) || !visibility.publicTests().stream().allMatch(PolicyTestBehavior::isTest)) {
            problems.add("A hidden or public test must be a test class or Class#method.");
        }
        visibility.hiddenTests().stream().filter(test -> test != null && visibility.publicTests().contains(test)).distinct()
                .forEach(test -> problems.add("The test " + test + " is both hidden and public."));
    }

    private static boolean isTest(@Nullable String entry) {
        return entry != null && TEST.matcher(entry).matches();
    }

    /**
     * @return the duration; empty if the text is none, or one too long to count in nanoseconds like Ares does
     */
    private static Optional<Duration> duration(@Nullable String text) {
        Matcher matcher = DURATION.matcher(text == null ? "" : text);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Duration.ofNanos(Math.multiplyExact(Long.parseLong(matcher.group(1)), TimeUnit.valueOf(matcher.group(2)).toNanos(1))));
        }
        catch (IllegalArgumentException | ArithmeticException _) {
            return Optional.empty();
        }
    }

    /**
     * @return the date; empty if the text is none, has no time zone, or names a time that the zone skips or repeats when the clocks change, which Ares refuses
     */
    private static Optional<ZonedDateTime> date(@Nullable String text) {
        Matcher matcher = DATE.matcher(text == null ? "" : text);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        try {
            LocalDateTime local = LocalDateTime.parse(matcher.group(1) + "T" + matcher.group(2));
            ZoneId zone = ZoneId.of(matcher.group(3));
            return zone.getRules().getValidOffsets(local).size() == 1 ? Optional.of(local.atZone(zone)) : Optional.empty();
        }
        catch (DateTimeException _) {
            return Optional.empty();
        }
    }
}

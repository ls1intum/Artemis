package de.tum.cit.aet.artemis.core.util;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.servlet.HandlerMapping;

/** Advisory per-request SELECT counts for the server test summary. A repeated statement alone does not prove an N+1. */
public final class RepeatedQueryReport {

    public static final RepeatedQueryReport RUN = new RepeatedQueryReport();

    private static final int MIN_EXECUTIONS = 5;

    private static final int MAX_ROWS = 10;

    private static final ScopedValue<Map<String, Repetitions>> REQUEST = ScopedValue.newInstance();

    private static final Pattern FROM = Pattern.compile("(?i)\\bfrom\\s+(\\w+)");

    private final Map<String, Peak> peaks = new ConcurrentHashMap<>();

    private record Peak(String label, int count, String example) {
    }

    private static final class Repetitions {

        private int count;

        private String example;
    }

    static void inspect(String sql) {
        if (REQUEST.isBound() && sql.regionMatches(true, 0, "select ", 0, 7)) {
            var repeats = REQUEST.get().computeIfAbsent(sql, _ -> new Repetitions());
            // Sample once when the statement becomes interesting. Most statements never need a stack walk.
            if (++repeats.count == MIN_EXECUTIONS) {
                repeats.example = example();
            }
        }
    }

    /** Keep full SQL only for this synchronous MockMvc call, independently of explicit query-count assertions. */
    ResultActions track(ThrowingProducer<ResultActions, Exception> perform) throws Exception {
        Map<String, Repetitions> counts = new HashMap<>();
        var actions = ScopedValue.where(REQUEST, counts).call(perform::call);
        var request = actions.andReturn().getRequest();
        var route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (route == null) {
            return actions;
        }
        counts.forEach((sql, repeats) -> {
            if (repeats.count >= MIN_EXECUTIONS) {
                var from = FROM.matcher(sql);
                var label = request.getMethod() + " " + route + " [" + (from.find() ? from.group(1) : "?") + "]";
                peaks.merge(label, new Peak(label, repeats.count, repeats.example), (a, b) -> a.count >= b.count ? a : b);
            }
        });
        return actions;
    }

    /** The first application frame and the outermost test frame, skipping helpers such as AbstractConversationTest.createChannel. */
    private static String example() {
        return StackWalker.getInstance().walk(frames -> {
            String location = "";
            String test = "";
            for (var frame : frames.filter(f -> f.getClassName().startsWith("de.tum.cit.aet.artemis.") && f.getFileName() != null).toList()) {
                String name = frame.getClassName();
                if (frame.getFileName().endsWith("Test.java")) {
                    test = name.substring(name.lastIndexOf('.') + 1) + "." + frame.getMethodName();
                }
                else if (location.isEmpty() && !name.startsWith(RepeatedQueryReport.class.getPackageName() + ".")) {
                    location = frame.getFileName() + ":" + frame.getLineNumber();
                }
            }
            return (location + "  " + test).strip();
        });
    }

    /** Return the highest count for a single statement per route and table, across all parallel tests in this plan. */
    public String finish() {
        if (peaks.isEmpty()) {
            return "";
        }
        var summary = new StringBuilder("\n=== Repeated SELECTs in one request (top %d, at least %d each) ===\n".formatted(MAX_ROWS, MIN_EXECUTIONS));
        peaks.values().stream().sorted(Comparator.comparingInt(Peak::count).reversed().thenComparing(Peak::label)).limit(MAX_ROWS)
                .forEach(peak -> summary.append("  %dx %s  %s%n".formatted(peak.count, peak.label, peak.example)));
        peaks.clear();
        return summary.toString();
    }
}

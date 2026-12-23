package de.tum.cit.aet.artemis.iris.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardAiSelection;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardBreakdownDimension;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardMetric;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardProperties;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardBreakdownEntryDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardConfigDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyCostDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyMessagesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyRatingsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyResponsesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailySessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDigestChatModeDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDigestCourseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDigestDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeResponsesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeSessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardOverviewDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardTimeSeriesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardTimeSeriesEntryDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisAdminDashboardRepository;

/**
 * Service for computing Iris admin dashboard metrics: overview KPIs, time-series, and breakdowns.
 */
@Service
@Lazy
@Profile(PROFILE_CORE)
@Conditional(IrisEnabled.class)
public class IrisAdminDashboardService {

    private static final String ENTITY_NAME = "irisDashboard";

    private final IrisAdminDashboardRepository dashboardRepository;

    private final IrisDashboardProperties properties;

    public IrisAdminDashboardService(IrisAdminDashboardRepository dashboardRepository, IrisDashboardProperties properties) {
        this.dashboardRepository = dashboardRepository;
        this.properties = properties;
    }

    // -- Overview ---------------------------------------------------------------

    /**
     * Computes all overview KPIs for the given time range.
     *
     * @param from        start of the range (inclusive)
     * @param to          end of the range (exclusive)
     * @param aiSelection restricts the KPIs to users with this AI selection
     * @return the overview DTO
     */
    public IrisDashboardOverviewDTO computeOverview(Instant from, Instant to, IrisDashboardAiSelection aiSelection) {
        return computeOverview(from, to, computeStaleBefore(to, TimeUtil.now().toInstant()), aiSelection.queryValue());
    }

    private IrisDashboardOverviewDTO computeOverview(Instant from, Instant to, Instant staleBefore, String aiSelection) {
        long totalSessions = dashboardRepository.countTotalSessions(from, to, aiSelection);
        var stats = dashboardRepository.findMessageStats(from, to, aiSelection);
        Instant cutoff = staleBefore.isBefore(to) ? staleBefore : to;
        var responses = dashboardRepository.findResponseCounts(from, cutoff, aiSelection);
        var times = responseTimes(from, to, aiSelection).stream().map(ResponseTime::latency).sorted().toList();

        double totalTokenCostUsd = 0.0;
        long unpricedTokenCostRequests = 0;
        List<Object[]> costRows = dashboardRepository.computeTokenCost(from, to, aiSelection);
        for (Object[] row : costRows) {
            totalTokenCostUsd += ((Number) row[1]).doubleValue();
            unpricedTokenCostRequests += ((Number) row[2]).longValue();
        }

        return new IrisDashboardOverviewDTO(totalSessions, stats.activeSessions(), percentage(stats.activeSessions(), totalSessions), stats.total(), stats.uniqueUsers(),
                responses.noResponseRate(), responses.unanswered().longValue(), responses.unansweredSessions(), percentage(stats.thumbsUp(), stats.llmMessages()),
                percentage(stats.thumbsDown(), stats.llmMessages()), percentage(stats.sessionsWithThumbsUp(), totalSessions),
                percentage(stats.sessionsWithThumbsDown(), totalSessions), stats.sessionsWithThumbsUp(), stats.sessionsWithThumbsDown(), stats.thumbsUp(), stats.thumbsDown(),
                averageSeconds(times), percentile(times, 0.5), percentile(times, 0.95), totalTokenCostUsd, unpricedTokenCostRequests);
    }

    private static double percentage(long count, long total) {
        return total == 0 ? 0.0 : (double) count / total * 100.0;
    }

    private static double averageSeconds(List<Duration> times) {
        return times.stream().mapToDouble(Duration::toMillis).average().orElse(0.0) / 1000.0;
    }

    // -- Digest -----------------------------------------------------------------

    /**
     * Computes the full digest data for the given time window.
     * <p>
     * Combines overview KPIs with a per-chat-mode breakdown and a top-5 course list.
     *
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param staleBefore cutoff for no-response computation (messages after this may still receive a response)
     * @return the digest DTO containing all overview fields, chat-mode breakdown, and top courses
     */
    public IrisDashboardDigestDTO computeDigestData(Instant from, Instant to, Instant staleBefore) {
        String allUsers = IrisDashboardAiSelection.ALL.queryValue();
        IrisDashboardOverviewDTO overview = computeOverview(from, to, staleBefore, allUsers);

        var chatModeBreakdown = sessionsByMode(from, to, allUsers, false).stream().map(mode -> new IrisDashboardDigestChatModeDTO(mode.mode(), mode.sessions(), 0L, 0.0, 0L, 0L))
                .toList();
        var topCourses = dashboardRepository.findTopCoursesBySessionCount(from, to, allUsers, 5).stream()
                .map(course -> new IrisDashboardDigestCourseDTO(course.title() != null ? course.title() : "Course #" + course.courseId(), course.sessions(), 0L, 0.0, 0.0))
                .toList();

        return new IrisDashboardDigestDTO(from, to, staleBefore, overview.totalSessions(), overview.activeSessions(), overview.engagementRate(), overview.totalMessages(),
                overview.uniqueUsers(), overview.noResponseRate(), overview.noResponseMessageCount(), overview.noResponseSessionCount(), overview.thumbsUpRatio(),
                overview.thumbsDownRatio(), overview.thumbsUpAbsoluteRate(), overview.thumbsDownAbsoluteRate(), overview.thumbsUpCount(), overview.thumbsDownCount(),
                overview.sessionsWithThumbsUp(), overview.sessionsWithThumbsDown(), overview.avgResponseTimeSeconds(), overview.p50ResponseTimeSeconds(),
                overview.p95ResponseTimeSeconds(), overview.totalTokenCostUsd(), overview.unpricedTokenCostRequests(), chatModeBreakdown, topCourses, "/admin/iris-dashboard");
    }

    // -- Config -----------------------------------------------------------------

    /**
     * Returns the current dashboard configuration as a DTO.
     *
     * @return the config DTO
     */
    public IrisDashboardConfigDTO getConfig() {
        var alert = properties.getAlert();
        var digest = properties.getDigest();
        return new IrisDashboardConfigDTO(properties.getMaxQueryWindowDays(), properties.getStaleThresholdMinutes(), digest.isEnabled(), digest.getCron(), alert.isEnabled(),
                alert.getNoResponseRateThreshold(), alert.getCheckIntervalMinutes(), alert.getCooldownMinutes(), alert.getLookbackMinutes(), alert.getMinimumEligibleSessions(),
                alert.getMinimumUserMessages());
    }

    // -- Stale-before computation -----------------------------------------------

    /**
     * Computes the stale-before cutoff: messages sent after this timestamp may still receive a response.
     *
     * @param to  the end of the query range
     * @param now the current instant
     * @return min(to, now - staleThreshold)
     */
    public Instant computeStaleBefore(Instant to, Instant now) {
        Instant staleLimit = now.minus(Duration.ofMinutes(properties.getStaleThresholdMinutes()));
        return to.isBefore(staleLimit) ? to : staleLimit;
    }

    // -- Percentile -------------------------------------------------------------

    /**
     * Computes the p-th percentile of a sorted list of durations using linear interpolation.
     *
     * @param sorted the sorted list of durations
     * @param p      the percentile (0.0 to 1.0)
     * @return the percentile value in seconds, or 0.0 for an empty list
     */
    public static double percentile(List<Duration> sorted, double p) {
        if (sorted.isEmpty()) {
            return 0.0;
        }
        if (sorted.size() == 1) {
            return sorted.getFirst().toMillis() / 1000.0;
        }
        double index = p * (sorted.size() - 1);
        int lower = (int) Math.floor(index);
        int upper = (int) Math.ceil(index);
        if (lower == upper) {
            return sorted.get(lower).toMillis() / 1000.0;
        }
        double fraction = index - lower;
        double lowerVal = sorted.get(lower).toMillis() / 1000.0;
        double upperVal = sorted.get(upper).toMillis() / 1000.0;
        return lowerVal + fraction * (upperVal - lowerVal);
    }

    private record ResponseTime(Instant sentAt, Duration latency) {
    }

    private List<ResponseTime> responseTimes(Instant from, Instant to, String selection) {
        List<ResponseTime> times = new ArrayList<>();
        for (Object[] row : dashboardRepository.findResponseTimes(from, to, selection)) {
            if (row[1] != null) {
                Instant sentAt = toInstant(row[0]);
                Duration latency = Duration.between(sentAt, toInstant(row[1]));
                if (!latency.isNegative()) {
                    times.add(new ResponseTime(sentAt, latency));
                }
            }
        }
        return times;
    }

    /**
     * Converts a temporal value returned by a native query to an {@link Instant}, normalizing to UTC.
     * <p>
     * Native queries bypass JPA type conversion and return raw JDBC types, which differ per DBMS: PostgreSQL maps a
     * {@code timestamp without time zone} column to {@link LocalDateTime} (and {@code timestamptz} to {@link OffsetDateTime}),
     * while MySQL returns {@link Timestamp}; some setups yield {@link Instant} directly. Artemis persists these columns in UTC,
     * so a {@link LocalDateTime} is interpreted as UTC. Handling all of these keeps the dashboard queries working on both
     * supported databases.
     *
     * @param value the temporal value from a native query row (must not be {@code null})
     * @return the corresponding instant
     */
    private static Instant toInstant(Object value) {
        return switch (value) {
            case Instant instant -> instant;
            case Timestamp timestamp -> timestamp.toInstant();
            case LocalDateTime localDateTime -> localDateTime.toInstant(ZoneOffset.UTC);
            case OffsetDateTime offsetDateTime -> offsetDateTime.toInstant();
            case null -> throw new IllegalArgumentException("Cannot convert null to Instant");
            default -> throw new IllegalArgumentException("Cannot convert to Instant: " + value.getClass().getName());
        };
    }

    // -- Time Series ------------------------------------------------------------

    /**
     * Computes a time-series for the given metric, bucketed by the specified span.
     *
     * @param from        start of the range (inclusive)
     * @param to          end of the range (exclusive)
     * @param span        one of DAY, WEEK, MONTH, QUARTER, YEAR
     * @param metric      the metric to compute
     * @param aiSelection restricts the series to users with this AI selection
     * @return the time-series DTO
     */
    public IrisDashboardTimeSeriesDTO computeTimeSeries(Instant from, Instant to, String span, IrisDashboardMetric metric, IrisDashboardAiSelection aiSelection) {
        List<Instant> buckets = generateBuckets(from, to, span);
        String selection = aiSelection.queryValue();
        List<IrisDashboardTimeSeriesEntryDTO> entries = switch (metric) {
            case SESSIONS, ENGAGEMENT ->
                bucket(buckets, to, dashboardRepository.findDailySessions(from, to, selection), IrisDashboardDailySessionsDTO::day, rows -> sessionSeries(rows, metric));
            case MESSAGES ->
                bucket(buckets, to, dashboardRepository.findDailyMessages(from, to, selection), IrisDashboardDailyMessagesDTO::day, IrisAdminDashboardService::messageSeries);
            case RATINGS ->
                bucket(buckets, to, dashboardRepository.findDailyRatings(from, to, selection), IrisDashboardDailyRatingsDTO::day, IrisAdminDashboardService::ratingSeries);
            case TOKEN_COST -> bucket(buckets, to, dashboardRepository.findDailyCost(from, to, selection), IrisDashboardDailyCostDTO::day, IrisAdminDashboardService::costSeries);
            case NO_RESPONSE_RATE -> bucket(buckets, to, dashboardRepository.findDailyResponses(from, computeStaleBefore(to, TimeUtil.now().toInstant()), selection),
                    IrisDashboardDailyResponsesDTO::day, IrisAdminDashboardService::noResponseSeries);
            case RESPONSE_TIME -> bucket(buckets, to, responseTimes(from, to, selection), response -> response.sentAt().atZone(ZoneOffset.UTC).toLocalDate(),
                    IrisAdminDashboardService::latencySeries);
        };
        return new IrisDashboardTimeSeriesDTO(metric, entries);
    }

    /**
     * Generates bucket start instants for the given range and span.
     *
     * @param from start of the range (inclusive)
     * @param to   end of the range (exclusive)
     * @param span one of DAY, WEEK, MONTH, QUARTER, YEAR
     * @return ordered list of bucket start instants
     */
    public List<Instant> generateBuckets(Instant from, Instant to, String span) {
        List<Instant> buckets = new ArrayList<>();
        LocalDate current = from.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate endDate = to.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate endExclusive = to.equals(endDate.atStartOfDay(ZoneOffset.UTC).toInstant()) ? endDate : endDate.plusDays(1);

        while (current.isBefore(endExclusive)) {
            buckets.add(current.atStartOfDay(ZoneOffset.UTC).toInstant());
            current = switch (span.toUpperCase(Locale.ROOT)) {
                case "DAY" -> current.plusDays(1);
                case "WEEK" -> current.plusWeeks(1);
                case "MONTH" -> current.plusMonths(1);
                case "QUARTER" -> current.plusMonths(3);
                case "YEAR" -> current.plusYears(1);
                default -> throw new BadRequestAlertException("Unknown time span: " + span, ENTITY_NAME, "unknownSpan");
            };
        }
        return buckets;
    }

    // SQL restricts the exact [from, to) window before grouping by UTC date. Keep the calendar boundaries
    // generated above, including a partial first or last day and spans starting partway through a month.
    private static <T> List<IrisDashboardTimeSeriesEntryDTO> bucket(List<Instant> buckets, Instant to, List<T> rows, Function<T, LocalDate> date,
            Function<List<T>, Map<String, Double>> aggregate) {
        List<List<T>> grouped = new ArrayList<>(buckets.size());
        for (int i = 0; i < buckets.size(); i++) {
            grouped.add(new ArrayList<>());
        }
        for (T row : rows) {
            Instant day = date.apply(row).atStartOfDay(ZoneOffset.UTC).toInstant();
            int index = Collections.binarySearch(buckets, day);
            if (index < 0) {
                index = -index - 2;
            }
            if (index >= 0 && day.isBefore(to)) {
                grouped.get(index).add(row);
            }
        }
        List<IrisDashboardTimeSeriesEntryDTO> entries = new ArrayList<>(buckets.size());
        for (int i = 0; i < buckets.size(); i++) {
            entries.add(new IrisDashboardTimeSeriesEntryDTO(buckets.get(i), aggregate.apply(grouped.get(i))));
        }
        return entries;
    }

    private static Map<String, Double> sessionSeries(List<IrisDashboardDailySessionsDTO> days, IrisDashboardMetric metric) {
        long total = days.stream().mapToLong(IrisDashboardDailySessionsDTO::sessions).sum();
        long active = days.stream().mapToLong(IrisDashboardDailySessionsDTO::active).sum();
        Map<String, Double> series = new LinkedHashMap<>();
        if (metric == IrisDashboardMetric.ENGAGEMENT) {
            series.put("rate", percentage(active, total));
            series.put("activeSessions", (double) active);
            series.put("totalSessions", (double) total);
        }
        else {
            series.put("total", (double) total);
            series.put("active", (double) active);
        }
        return series;
    }

    private static Map<String, Double> messageSeries(List<IrisDashboardDailyMessagesDTO> days) {
        long user = days.stream().mapToLong(IrisDashboardDailyMessagesDTO::userMessages).sum();
        long llm = days.stream().mapToLong(IrisDashboardDailyMessagesDTO::llmMessages).sum();
        Map<String, Double> series = new LinkedHashMap<>();
        series.put("user", (double) user);
        series.put("llm", (double) llm);
        series.put("total", (double) (user + llm));
        return series;
    }

    private static Map<String, Double> noResponseSeries(List<IrisDashboardDailyResponsesDTO> days) {
        long eligible = days.stream().mapToLong(IrisDashboardDailyResponsesDTO::eligible).sum();
        long unanswered = days.stream().mapToLong(IrisDashboardDailyResponsesDTO::unanswered).sum();
        Map<String, Double> series = new LinkedHashMap<>();
        series.put("rate", percentage(unanswered, eligible));
        series.put("count", (double) unanswered);
        return series;
    }

    private static Map<String, Double> latencySeries(List<ResponseTime> responses) {
        var times = responses.stream().map(ResponseTime::latency).sorted().toList();
        Map<String, Double> series = new LinkedHashMap<>();
        series.put("avg", averageSeconds(times));
        series.put("p50", percentile(times, 0.5));
        series.put("p95", percentile(times, 0.95));
        return series;
    }

    private static Map<String, Double> ratingSeries(List<IrisDashboardDailyRatingsDTO> days) {
        Map<String, Double> series = new LinkedHashMap<>();
        series.put("thumbsUp", days.stream().mapToDouble(IrisDashboardDailyRatingsDTO::thumbsUp).sum());
        series.put("thumbsDown", days.stream().mapToDouble(IrisDashboardDailyRatingsDTO::thumbsDown).sum());
        series.put("total", days.stream().mapToDouble(IrisDashboardDailyRatingsDTO::total).sum());
        return series;
    }

    private static Map<String, Double> costSeries(List<IrisDashboardDailyCostDTO> days) {
        double chatCost = days.stream().mapToDouble(day -> day.chatCost().doubleValue()).sum();
        double otherCost = days.stream().mapToDouble(day -> day.otherCost().doubleValue()).sum();
        Map<String, Double> series = new LinkedHashMap<>();
        series.put("chat", chatCost);
        series.put("other", otherCost);
        series.put("total", chatCost + otherCost);
        series.put("unpricedRequests", days.stream().mapToDouble(IrisDashboardDailyCostDTO::unpricedRequests).sum());
        return series;
    }

    // -- Breakdowns -------------------------------------------------------------

    /**
     * Computes a breakdown by the given dimension.
     *
     * @param from        start of the range (inclusive)
     * @param to          end of the range (exclusive)
     * @param dimension   the breakdown dimension
     * @param aiSelection restricts the breakdown to users with this AI selection
     * @return the breakdown entries
     */
    public List<IrisDashboardBreakdownEntryDTO> computeBreakdown(Instant from, Instant to, IrisDashboardBreakdownDimension dimension, IrisDashboardAiSelection aiSelection) {
        String selection = aiSelection.queryValue();
        return switch (dimension) {
            case CHAT_MODE -> computeChatModeBreakdown(from, to, selection);
            case COURSE -> computeCourseBreakdown(from, to, selection);
            case MODEL -> computeModelBreakdown(from, to, selection);
        };
    }

    // Retain the dashboard and digest's existing map iteration order when the database groups the modes.
    private Collection<IrisDashboardModeSessionsDTO> sessionsByMode(Instant from, Instant to, String aiSelection, boolean includeActivity) {
        return dashboardRepository.findSessionsByMode(from, to, aiSelection, includeActivity).stream()
                .collect(Collectors.toMap(IrisDashboardModeSessionsDTO::mode, Function.identity())).values();
    }

    private List<IrisDashboardBreakdownEntryDTO> computeChatModeBreakdown(Instant from, Instant to, String aiSelection) {
        Instant staleBefore = computeStaleBefore(to, TimeUtil.now().toInstant());
        var sessions = sessionsByMode(from, to, aiSelection, true);
        var responses = dashboardRepository.findResponsesByMode(from, staleBefore, aiSelection).stream()
                .collect(Collectors.toMap(IrisDashboardModeResponsesDTO::mode, Function.identity()));
        List<IrisDashboardBreakdownEntryDTO> entries = new ArrayList<>();
        for (var session : sessions) {
            var response = responses.get(session.mode());
            Map<String, Double> values = new LinkedHashMap<>();
            values.put("sessions", (double) session.sessions());
            values.put("activeSessions", (double) session.active());
            values.put("messages", response == null ? 0.0 : (double) response.eligible());
            values.put("noResponseRate", response == null ? 0.0 : percentage(response.unanswered(), response.eligible()));
            entries.add(new IrisDashboardBreakdownEntryDTO(session.mode(), values));
        }
        return entries;
    }

    private List<IrisDashboardBreakdownEntryDTO> computeCourseBreakdown(Instant from, Instant to, String aiSelection) {
        return dashboardRepository.findTopCoursesBySessionCount(from, to, aiSelection, 10).stream()
                .map(course -> new IrisDashboardBreakdownEntryDTO(course.title() != null ? course.title() : "Unknown Course #" + course.courseId(),
                        Map.of("sessions", (double) course.sessions())))
                .toList();
    }

    private List<IrisDashboardBreakdownEntryDTO> computeModelBreakdown(Instant from, Instant to, String aiSelection) {
        List<Object[]> rows = dashboardRepository.computeTokenCostByModel(from, to, aiSelection);
        List<IrisDashboardBreakdownEntryDTO> entries = new ArrayList<>();

        for (Object[] row : rows) {
            String model = row[0] != null ? row[0].toString() : "unknown";
            long totalTokens = ((Number) row[1]).longValue();
            double costUsd = ((Number) row[2]).doubleValue();
            Map<String, Double> values = new LinkedHashMap<>();
            values.put("totalTokens", (double) totalTokens);
            values.put("costUsd", costUsd);
            values.put("unpricedRequests", ((Number) row[3]).doubleValue());
            entries.add(new IrisDashboardBreakdownEntryDTO(model, values));
        }
        return entries;
    }
}

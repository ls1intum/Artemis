package de.tum.cit.aet.artemis.iris;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardAiSelection;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardBreakdownDimension;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardMetric;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardProperties;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardCourseSessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyCostDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyMessagesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailySessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDigestChatModeDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDigestCourseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDigestDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardMessageStatsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeResponsesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeSessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardResponseCountsDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisAdminDashboardRepository;
import de.tum.cit.aet.artemis.iris.service.IrisAdminDashboardService;

class IrisAdminDashboardServiceTest {

    private IrisAdminDashboardRepository repository;

    private IrisDashboardProperties properties;

    private IrisAdminDashboardService service;

    @BeforeEach
    void setUp() {
        repository = mock(IrisAdminDashboardRepository.class);
        properties = new IrisDashboardProperties();
        service = new IrisAdminDashboardService(repository, properties);
        TimeUtil.setClock(Clock.fixed(ZonedDateTime.of(2026, 5, 27, 12, 0, 0, 0, ZoneOffset.UTC).toInstant(), ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() {
        TimeUtil.resetClock();
    }

    // -- Overview tests ---------------------------------------------------------

    @Test
    void computeNoResponseRate_emptyResults_returnsZero() {
        stubAllRepositoryMethods();
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.noResponseRate()).isEqualTo(0.0);
        assertThat(overview.noResponseMessageCount()).isEqualTo(0);
    }

    @Test
    void computeNoResponseRate_withResponses_computesCorrectly() {
        stubAllRepositoryMethods();
        // Two user messages: one with LLM response, one without (both within staleBefore)
        when(repository.findResponseCounts(any(), any(), any())).thenReturn(new IrisDashboardResponseCountsDTO(2L, 2L, 1L, 1L));
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.noResponseRate()).isEqualTo(50.0);
        assertThat(overview.noResponseMessageCount()).isEqualTo(1);
        assertThat(overview.noResponseSessionCount()).isEqualTo(1);
    }

    @Test
    void responseTimes_convertNativeTemporalTypesFromBothDatabases() {
        // Native queries bypass JPA conversion and return raw JDBC temporal types that differ per DBMS:
        // PostgreSQL yields LocalDateTime (timestamp) / OffsetDateTime (timestamptz), MySQL yields java.sql.Timestamp.
        // All represent the same UTC instant and must map identically (regression test for the dashboard 500 on real data).
        Instant expected = Instant.parse("2026-05-26T10:00:00Z");
        LocalDateTime asLocalDateTime = LocalDateTime.ofInstant(expected, ZoneOffset.UTC);
        Timestamp asTimestamp = Timestamp.from(expected);
        OffsetDateTime asOffsetDateTime = expected.atOffset(ZoneOffset.UTC);

        stubAllRepositoryMethods();
        when(repository.findResponseTimes(any(), any(), any()))
                .thenReturn(List.of(new Object[] { asLocalDateTime, expected.plusSeconds(1) }, new Object[] { asTimestamp, expected.plusSeconds(2) },
                        new Object[] { asOffsetDateTime, expected.plusSeconds(3) }, new Object[] { expected, expected.plusSeconds(4) }));
        var result = service.computeOverview(expected, expected.plusSeconds(10), IrisDashboardAiSelection.ALL);
        assertThat(result.avgResponseTimeSeconds()).isEqualTo(2.5);
        assertThat(result.p50ResponseTimeSeconds()).isEqualTo(2.5);
    }

    @Test
    void computeNoResponseRate_consecutiveUserMessagesWithoutAssistantReply_bothCountAsNoResponse() {
        stubAllRepositoryMethods();
        // Two consecutive USER messages with no assistant reply: the first message's immediate next is another USER message
        // (so the old nextSender==null check treated it as handled), but neither has a later assistant response, so both must
        // count as no-response. hasAssistantResponse is 0 for both.
        when(repository.findResponseCounts(any(), any(), any())).thenReturn(new IrisDashboardResponseCountsDTO(2L, 1L, 2L, 1L));
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.noResponseMessageCount()).isEqualTo(2);
        assertThat(overview.noResponseRate()).isEqualTo(100.0);
        assertThat(overview.noResponseSessionCount()).isEqualTo(1);
    }

    @Test
    void engagementRate_zeroTotalSessions_returnsZero() {
        stubAllRepositoryMethods();
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.engagementRate()).isEqualTo(0.0);
    }

    @Test
    void engagementRate_withSessions_computesCorrectly() {
        stubAllRepositoryMethods();
        when(repository.countTotalSessions(any(), any(), any())).thenReturn(10L);
        when(repository.findMessageStats(any(), any(), any())).thenReturn(new IrisDashboardMessageStatsDTO(0, 0, 7, 0, 0, 0, 0, 0));
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.engagementRate()).isEqualTo(70.0);
    }

    @Test
    void overview_thumbsRatios_computedCorrectly() {
        stubAllRepositoryMethods();
        when(repository.countTotalSessions(any(), any(), any())).thenReturn(100L);
        when(repository.findMessageStats(any(), any(), any())).thenReturn(new IrisDashboardMessageStatsDTO(200, 0, 0, 200, 20, 5, 15, 4));
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.thumbsUpRatio()).isEqualTo(10.0);
        assertThat(overview.thumbsDownRatio()).isEqualTo(2.5);
        assertThat(overview.thumbsUpAbsoluteRate()).isEqualTo(15.0);
        assertThat(overview.thumbsDownAbsoluteRate()).isEqualTo(4.0);
    }

    @Test
    void overview_responseTime_computedCorrectly() {
        stubAllRepositoryMethods();
        // Two messages with LLM responses: 5s and 10s response times
        when(repository.findResponseTimes(any(), any(), any())).thenReturn(List.of(new Object[] { Instant.parse("2026-05-26T10:00:00Z"), Instant.parse("2026-05-26T10:00:05Z") },
                new Object[] { Instant.parse("2026-05-26T11:00:00Z"), Instant.parse("2026-05-26T11:00:10Z") }));
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.avgResponseTimeSeconds()).isEqualTo(7.5);
        assertThat(overview.p50ResponseTimeSeconds()).isEqualTo(7.5);
    }

    @Test
    void overview_responseTime_intermediatesAreSkippedAndFinalAnswerIsMeasured() {
        stubAllRepositoryMethods();
        // The query skips intermediate output and returns the timestamp of the final answer.
        when(repository.findResponseTimes(any(), any(), any()))
                .thenReturn(List.<Object[]>of(new Object[] { Instant.parse("2026-05-26T10:00:00Z"), Instant.parse("2026-05-26T10:00:14Z") }));

        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);

        assertThat(overview.avgResponseTimeSeconds()).isEqualTo(14.0);
        assertThat(overview.p50ResponseTimeSeconds()).isEqualTo(14.0);
        assertThat(overview.p95ResponseTimeSeconds()).isEqualTo(14.0);
    }

    @Test
    void overview_responseTime_intermediateOnlyRunIsExcluded() {
        stubAllRepositoryMethods();
        // The query returns a null answer timestamp when only intermediate output exists.
        when(repository.findResponseTimes(any(), any(), any())).thenReturn(List.<Object[]>of(new Object[] { Instant.parse("2026-05-26T10:00:00Z"), null }));

        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);

        assertThat(overview.avgResponseTimeSeconds()).isEqualTo(0.0);
        assertThat(overview.p50ResponseTimeSeconds()).isEqualTo(0.0);
        assertThat(overview.p95ResponseTimeSeconds()).isEqualTo(0.0);
    }

    @Test
    void overview_responseTime_legacyNullIntermediateRowsStayMeasured() {
        stubAllRepositoryMethods();
        when(repository.findResponseTimes(any(), any(), any())).thenReturn(List.of(new Object[] { Instant.parse("2026-05-26T10:00:00Z"), Instant.parse("2026-05-26T10:00:05Z") },
                new Object[] { Instant.parse("2026-05-26T11:00:00Z"), Instant.parse("2026-05-26T11:00:10Z") }));

        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);

        assertThat(overview.avgResponseTimeSeconds()).isEqualTo(7.5);
        assertThat(overview.p50ResponseTimeSeconds()).isEqualTo(7.5);
    }

    @Test
    void overview_tokenCost_summedCorrectly() {
        stubAllRepositoryMethods();
        when(repository.computeTokenCost(any(), any(), any())).thenReturn(List.of(new Object[] { 1, 1.50, 2L }, new Object[] { 0, 0.75, 1L }));
        var overview = service.computeOverview(Instant.parse("2026-05-26T00:00:00Z"), Instant.parse("2026-05-27T00:00:00Z"), IrisDashboardAiSelection.ALL);
        assertThat(overview.totalTokenCostUsd()).isEqualTo(2.25);
        assertThat(overview.unpricedTokenCostRequests()).isEqualTo(3);
    }

    // -- Percentile tests -------------------------------------------------------

    @Test
    void percentile_emptyList_returnsZero() {
        assertThat(IrisAdminDashboardService.percentile(List.of(), 0.5)).isEqualTo(0.0);
    }

    @Test
    void percentile_singleElement_returnsThatElement() {
        var durations = List.of(Duration.ofSeconds(5));
        assertThat(IrisAdminDashboardService.percentile(durations, 0.5)).isEqualTo(5.0);
        assertThat(IrisAdminDashboardService.percentile(durations, 0.95)).isEqualTo(5.0);
    }

    @Test
    void percentile_multipleElements_interpolatesCorrectly() {
        var durations = List.of(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(4), Duration.ofSeconds(5));
        assertThat(IrisAdminDashboardService.percentile(durations, 0.5)).isEqualTo(3.0);
    }

    @Test
    void percentile_p95_interpolatesCorrectly() {
        var durations = List.of(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(4), Duration.ofSeconds(5));
        // p95 index = 0.95 * 4 = 3.8, interpolate between 4s and 5s: 4 + 0.8 * 1 = 4.8
        assertThat(IrisAdminDashboardService.percentile(durations, 0.95)).isEqualTo(4.8);
    }

    // -- Config test ------------------------------------------------------------

    @Test
    void getConfig_returnsProperties() {
        properties.setMaxQueryWindowDays(30);
        properties.setStaleThresholdMinutes(10);
        var config = service.getConfig();
        assertThat(config.maxQueryWindowDays()).isEqualTo(30);
        assertThat(config.staleThresholdMinutes()).isEqualTo(10);
    }

    // -- Stale-before tests -----------------------------------------------------

    @Test
    void computeStaleBefore_toBeforeStaleLimit_returnsTo() {
        Instant now = Instant.parse("2026-05-27T12:00:00Z");
        Instant to = Instant.parse("2026-05-27T11:50:00Z"); // 10 min before now, stale threshold is 5 min
        Instant result = service.computeStaleBefore(to, now);
        assertThat(result).isEqualTo(to);
    }

    @Test
    void computeStaleBefore_toAfterStaleLimit_returnsStaleLimit() {
        Instant now = Instant.parse("2026-05-27T12:00:00Z");
        Instant to = Instant.parse("2026-05-27T12:00:00Z"); // same as now
        Instant result = service.computeStaleBefore(to, now);
        // staleThresholdMinutes defaults to 5
        assertThat(result).isEqualTo(Instant.parse("2026-05-27T11:55:00Z"));
    }

    // -- Bucket generation tests ------------------------------------------------

    @Test
    void generateBuckets_dailySpan_correctBuckets() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-28T00:00:00Z");
        List<Instant> buckets = service.generateBuckets(from, to, "DAY");
        assertThat(buckets).hasSize(3); // May 25, 26, 27 (to is exclusive)
    }

    @Test
    void generateBuckets_unknownSpan_throwsBadRequest() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-28T00:00:00Z");
        assertThatThrownBy(() -> service.generateBuckets(from, to, "HOUR")).isInstanceOf(BadRequestAlertException.class);
    }

    @Test
    void generateBuckets_monthlySpan_correctBuckets() {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-04-01T00:00:00Z");
        List<Instant> buckets = service.generateBuckets(from, to, "MONTH");
        assertThat(buckets).hasSize(3); // Jan, Feb, Mar (to is exclusive)
    }

    @Test
    void generateBuckets_nonMidnightTo_ceilsToNextDay() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T15:00:00Z");
        List<Instant> buckets = service.generateBuckets(from, to, "DAY");
        assertThat(buckets).hasSize(3); // May 25, 26, 27
        assertThat(buckets.getLast()).isEqualTo(Instant.parse("2026-05-27T00:00:00Z"));
    }

    // -- Time-series tests ------------------------------------------------------

    @Test
    void computeTimeSeries_sessions_returnsBucketedData() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T00:00:00Z");
        when(repository.findDailySessions(any(), any(), any()))
                .thenReturn(List.of(new IrisDashboardDailySessionsDTO(LocalDate.of(2026, 5, 25), 2, 1), new IrisDashboardDailySessionsDTO(LocalDate.of(2026, 5, 26), 1, 1)));
        var result = service.computeTimeSeries(from, to, "DAY", IrisDashboardMetric.SESSIONS, IrisDashboardAiSelection.ALL);
        assertThat(result.metric()).isEqualTo(IrisDashboardMetric.SESSIONS);
        assertThat(result.entries()).hasSize(2); // May 25, 26 (to is exclusive)
        // First bucket (May 25): 2 total, 1 active
        assertThat(result.entries().getFirst().series().get("total")).isEqualTo(2.0);
        assertThat(result.entries().getFirst().series().get("active")).isEqualTo(1.0);
        // Second bucket (May 26): 1 total, 1 active
        assertThat(result.entries().get(1).series().get("total")).isEqualTo(1.0);
        assertThat(result.entries().get(1).series().get("active")).isEqualTo(1.0);
    }

    @Test
    void computeTimeSeries_messages_returnsBucketedData() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-26T00:00:00Z");
        when(repository.findDailyMessages(any(), any(), any())).thenReturn(List.of(new IrisDashboardDailyMessagesDTO(LocalDate.of(2026, 5, 25), 2, 1)));
        var result = service.computeTimeSeries(from, to, "DAY", IrisDashboardMetric.MESSAGES, IrisDashboardAiSelection.ALL);
        assertThat(result.entries()).hasSize(1); // May 25 (to is exclusive)
        assertThat(result.entries().getFirst().series().get("user")).isEqualTo(2.0);
        assertThat(result.entries().getFirst().series().get("llm")).isEqualTo(1.0);
        assertThat(result.entries().getFirst().series().get("total")).isEqualTo(3.0);
    }

    @Test
    void computeTimeSeries_tokenCost_returnsBucketedData() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-26T00:00:00Z");
        when(repository.findDailyCost(any(), any(), any())).thenReturn(List.of(new IrisDashboardDailyCostDTO(LocalDate.of(2026, 5, 25), 0.50, 0.25, 3)));
        var result = service.computeTimeSeries(from, to, "DAY", IrisDashboardMetric.TOKEN_COST, IrisDashboardAiSelection.ALL);
        assertThat(result.entries().getFirst().series().get("chat")).isEqualTo(0.50);
        assertThat(result.entries().getFirst().series().get("other")).isEqualTo(0.25);
        assertThat(result.entries().getFirst().series().get("total")).isEqualTo(0.75);
        assertThat(result.entries().getFirst().series().get("unpricedRequests")).isEqualTo(3);
    }

    // -- Breakdown tests --------------------------------------------------------

    @Test
    void computeBreakdown_chatMode_groupsByMode() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T00:00:00Z");
        when(repository.findSessionsByMode(from, to, "ALL", true))
                .thenReturn(List.of(new IrisDashboardModeSessionsDTO("CHAT", 2, 1), new IrisDashboardModeSessionsDTO("TUTOR_SUGGESTION", 1, 1)));
        when(repository.findResponsesByMode(from, to, "ALL"))
                .thenReturn(List.of(new IrisDashboardModeResponsesDTO("CHAT", 1, 0), new IrisDashboardModeResponsesDTO("TUTOR_SUGGESTION", 1, 1)));
        var result = service.computeBreakdown(from, to, IrisDashboardBreakdownDimension.CHAT_MODE, IrisDashboardAiSelection.ALL);
        assertThat(result).hasSize(2);
    }

    @Test
    void computeBreakdown_course_resolvesNames() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T00:00:00Z");
        when(repository.findTopCoursesBySessionCount(from, to, "ALL", 10))
                .thenReturn(List.of(new IrisDashboardCourseSessionsDTO(42, 15, "Intro to Programming"), new IrisDashboardCourseSessionsDTO(99, 8, null)));
        var result = service.computeBreakdown(from, to, IrisDashboardBreakdownDimension.COURSE, IrisDashboardAiSelection.ALL);
        assertThat(result).hasSize(2);
        assertThat(result.getFirst().label()).isEqualTo("Intro to Programming");
        assertThat(result.getFirst().values().get("sessions")).isEqualTo(15.0);
        assertThat(result.get(1).label()).isEqualTo("Unknown Course #99");
        assertThat(result.get(1).values().get("sessions")).isEqualTo(8.0);
    }

    @Test
    void computeBreakdown_model_returnsCostAndTokens() {
        Instant from = Instant.parse("2026-05-25T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T00:00:00Z");
        when(repository.computeTokenCostByModel(any(), any(), any()))
                .thenReturn(List.of(new Object[] { "gpt-4o", 100000L, 1.25, 2L }, new Object[] { "claude-sonnet", 50000L, 0.80, 0L }));

        var result = service.computeBreakdown(from, to, IrisDashboardBreakdownDimension.MODEL, IrisDashboardAiSelection.ALL);
        assertThat(result).hasSize(2);
        assertThat(result.getFirst().label()).isEqualTo("gpt-4o");
        assertThat(result.getFirst().values().get("totalTokens")).isEqualTo(100000.0);
        assertThat(result.getFirst().values().get("costUsd")).isEqualTo(1.25);
        assertThat(result.getFirst().values().get("unpricedRequests")).isEqualTo(2);
    }

    // -- mapResults test --------------------------------------------------------

    @Test
    void computeOverview_passesTheSelectedDecisionToEveryQuery() {
        stubAllRepositoryMethods();
        Instant from = Instant.parse("2026-05-26T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T00:00:00Z");

        service.computeOverview(from, to, IrisDashboardAiSelection.LOCAL);

        verify(repository).countTotalSessions(from, to, "LOCAL_AI");
        verify(repository).findMessageStats(from, to, "LOCAL_AI");
        verify(repository).findResponseTimes(from, to, "LOCAL_AI");
        verify(repository).findResponseCounts(from, to, "LOCAL_AI");
        verify(repository).computeTokenCost(from, to, "LOCAL_AI");
    }

    /**
     * The daily digest has no AI selection filter, so it must keep counting all users.
     */
    @Test
    void computeDigestData_countsAllUsers() {
        stubAllRepositoryMethods();
        Instant from = Instant.parse("2026-05-26T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T00:00:00Z");

        service.computeDigestData(from, to, to);

        verify(repository).countTotalSessions(from, to, "ALL");
        verify(repository).findResponseTimes(from, to, "ALL");
        verify(repository).findSessionsByMode(from, to, "ALL", false);
        verify(repository).findTopCoursesBySessionCount(from, to, "ALL", 5);
    }

    @Test
    void computeDigestDataProducesRankedCoursesAndSerializesUsdCostsWithExcludedRequests() {
        stubAllRepositoryMethods();
        Instant from = Instant.parse("2026-05-26T00:00:00Z");
        Instant to = Instant.parse("2026-05-27T00:00:00Z");
        when(repository.countTotalSessions(from, to, "ALL")).thenReturn(23L);
        when(repository.findMessageStats(from, to, "ALL")).thenReturn(new IrisDashboardMessageStatsDTO(70, 14, 18, 0, 0, 0, 0, 0));
        when(repository.computeTokenCost(from, to, "ALL")).thenReturn(List.of(new Object[] { 1, 0.75, 2L }, new Object[] { 0, 0.125, 1L }));
        when(repository.findSessionsByMode(from, to, "ALL", false))
                .thenReturn(List.of(new IrisDashboardModeSessionsDTO("CHAT", 15, 0), new IrisDashboardModeSessionsDTO("TUTOR_SUGGESTION", 8, 0)));
        when(repository.findTopCoursesBySessionCount(from, to, "ALL", 5))
                .thenReturn(List.of(new IrisDashboardCourseSessionsDTO(42, 15, "Intro to Programming & AI"), new IrisDashboardCourseSessionsDTO(99, 8, null)));
        var digest = service.computeDigestData(from, to, to);

        assertThat(digest.windowStart()).isEqualTo(from);
        assertThat(digest.windowEnd()).isEqualTo(to);
        assertThat(digest.staleBefore()).isEqualTo(to);
        assertThat(digest.totalSessions()).isEqualTo(23L);
        assertThat(digest.activeSessions()).isEqualTo(18L);
        assertThat(digest.totalMessages()).isEqualTo(70L);
        assertThat(digest.uniqueUsers()).isEqualTo(14L);
        assertThat(digest.totalTokenCostUsd()).isEqualTo(0.875);
        assertThat(digest.unpricedTokenCostRequests()).isEqualTo(3L);
        assertThat(digest.topCourses()).extracting(IrisDashboardDigestCourseDTO::courseName, IrisDashboardDigestCourseDTO::sessions, IrisDashboardDigestCourseDTO::costUsd)
                .containsExactly(tuple("Intro to Programming & AI", 15L, 0.0), tuple("Course #99", 8L, 0.0));
        assertThat(digest.chatModeBreakdown()).extracting(IrisDashboardDigestChatModeDTO::mode, IrisDashboardDigestChatModeDTO::sessions)
                .containsExactlyInAnyOrder(tuple("CHAT", 15L), tuple("TUTOR_SUGGESTION", 8L));
        assertThat(digest.dashboardPath()).isEqualTo("/admin/iris-dashboard");

        String json = JsonObjectMapper.get().writeValueAsString(digest);
        assertThat(json).contains("\"costUsd\":0.0", "\"totalTokenCostUsd\":0.875", "\"unpricedTokenCostRequests\":3").doesNotContain("costEur");
        assertThat(JsonObjectMapper.get().readValue(json, IrisDashboardDigestDTO.class)).isEqualTo(digest);
        verify(repository).findTopCoursesBySessionCount(from, to, "ALL", 5);
    }

    // -- Helpers ----------------------------------------------------------------

    private void stubAllRepositoryMethods() {
        when(repository.countTotalSessions(any(), any(), any())).thenReturn(0L);
        when(repository.findMessageStats(any(), any(), any())).thenReturn(new IrisDashboardMessageStatsDTO(0, 0, 0, 0, 0, 0, 0, 0));
        when(repository.findResponseCounts(any(), any(), any())).thenReturn(new IrisDashboardResponseCountsDTO(0L, 0, 0L, 0));
        when(repository.computeTokenCost(any(), any(), any())).thenReturn(List.of());
    }
}

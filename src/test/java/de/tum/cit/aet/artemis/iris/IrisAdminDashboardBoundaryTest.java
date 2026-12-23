package de.tum.cit.aet.artemis.iris;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardAiSelection;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardBreakdownDimension;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardMetric;
import de.tum.cit.aet.artemis.iris.config.IrisDashboardProperties;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyCostDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyMessagesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyRatingsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyResponsesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailySessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardMessageStatsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeResponsesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeSessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardResponseCountsDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisAdminDashboardRepository;
import de.tum.cit.aet.artemis.iris.service.IrisAdminDashboardService;

class IrisAdminDashboardBoundaryTest {

    private static final Instant FROM = Instant.parse("2026-05-25T00:00:00Z");

    private static final Instant MIDDLE = FROM.plusSeconds(86400);

    private static final Instant TO = MIDDLE.plusSeconds(86400);

    private IrisAdminDashboardRepository repository;

    private IrisAdminDashboardService service;

    @BeforeEach
    void setUp() {
        repository = mock(IrisAdminDashboardRepository.class);
        service = new IrisAdminDashboardService(repository, new IrisDashboardProperties());
        TimeUtil.setClock(Clock.fixed(TO.plusSeconds(86400), ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() {
        TimeUtil.resetClock();
    }

    @ParameterizedTest
    @EnumSource(IrisDashboardMetric.class)
    void bucketsIncludeStartExcludeEndAndIgnoreRowsOutsideRange(IrisDashboardMetric metric) {
        LocalDate day = LocalDate.ofInstant(FROM, ZoneOffset.UTC);
        Map<String, Double> expected;
        switch (metric) {
            case SESSIONS, ENGAGEMENT -> {
                when(repository.findDailySessions(FROM, TO, "ALL")).thenReturn(List.of(new IrisDashboardDailySessionsDTO(day.minusDays(1), 2, 1),
                        new IrisDashboardDailySessionsDTO(day, 2, 1), new IrisDashboardDailySessionsDTO(day.plusDays(2), 2, 1)));
                expected = metric == IrisDashboardMetric.SESSIONS ? Map.of("total", 2.0, "active", 1.0) : Map.of("rate", 50.0, "activeSessions", 1.0, "totalSessions", 2.0);
            }
            case MESSAGES -> {
                when(repository.findDailyMessages(FROM, TO, "ALL")).thenReturn(List.of(new IrisDashboardDailyMessagesDTO(day.minusDays(1), 1, 1),
                        new IrisDashboardDailyMessagesDTO(day, 1, 1), new IrisDashboardDailyMessagesDTO(day.plusDays(2), 1, 1)));
                expected = Map.of("user", 1.0, "llm", 1.0, "total", 2.0);
            }
            case RATINGS -> {
                when(repository.findDailyRatings(FROM, TO, "ALL")).thenReturn(List.of(new IrisDashboardDailyRatingsDTO(day.minusDays(1), 1, 1, 3),
                        new IrisDashboardDailyRatingsDTO(day, 1, 1, 3), new IrisDashboardDailyRatingsDTO(day.plusDays(2), 1, 1, 3)));
                expected = Map.of("thumbsUp", 1.0, "thumbsDown", 1.0, "total", 3.0);
            }
            case TOKEN_COST -> {
                when(repository.findDailyCost(FROM, TO, "ALL")).thenReturn(List.of(new IrisDashboardDailyCostDTO(day.minusDays(1), 0.25, 0.75, 3),
                        new IrisDashboardDailyCostDTO(day, 0.25, 0.75, 3), new IrisDashboardDailyCostDTO(day.plusDays(2), 0.25, 0.75, 3)));
                expected = Map.of("chat", 0.25, "other", 0.75, "total", 1.0, "unpricedRequests", 3.0);
            }
            case NO_RESPONSE_RATE -> {
                when(repository.findDailyResponses(FROM, TO, "ALL")).thenReturn(List.of(new IrisDashboardDailyResponsesDTO(day.minusDays(1), 2, 1),
                        new IrisDashboardDailyResponsesDTO(day, 2, 1), new IrisDashboardDailyResponsesDTO(day.plusDays(2), 2, 1)));
                expected = Map.of("rate", 50.0, "count", 1.0);
            }
            case RESPONSE_TIME -> {
                when(repository.findResponseTimes(FROM, TO, "ALL"))
                        .thenReturn(List.of(new Object[] { FROM.minusSeconds(1), FROM.plusSeconds(99) }, new Object[] { FROM, FROM.plusSeconds(2) },
                                new Object[] { FROM.plusSeconds(2), null }, new Object[] { FROM.plusSeconds(3), FROM.plusSeconds(2) }, new Object[] { TO, TO.plusSeconds(99) }));
                expected = Map.of("avg", 2.0, "p50", 2.0, "p95", 2.0);
            }
            default -> throw new IllegalArgumentException("Unhandled metric " + metric);
        }
        var series = service.computeTimeSeries(FROM, TO, "day", metric, IrisDashboardAiSelection.ALL);
        assertThat(series.entries()).hasSize(2);
        assertThat(series.entries().get(0).series()).containsExactlyInAnyOrderEntriesOf(expected);
        assertThat(series.entries().get(1).series().values()).allMatch(value -> value == 0.0);
    }

    @Test
    void monthlyRatesUseCombinedCountsAndKeepTheRequestedCalendarBoundaries() {
        Instant from = Instant.parse("2025-01-31T12:00:00Z");
        Instant to = Instant.parse("2025-03-01T10:00:00Z");
        when(repository.findDailyResponses(from, to, "ALL")).thenReturn(List.of(new IrisDashboardDailyResponsesDTO(LocalDate.of(2025, 1, 31), 1, 1),
                new IrisDashboardDailyResponsesDTO(LocalDate.of(2025, 2, 27), 9, 0), new IrisDashboardDailyResponsesDTO(LocalDate.of(2025, 2, 28), 4, 3)));

        var result = service.computeTimeSeries(from, to, "MONTH", IrisDashboardMetric.NO_RESPONSE_RATE, IrisDashboardAiSelection.ALL);

        assertThat(result.entries()).extracting(entry -> entry.series().get("rate")).containsExactly(10.0, 75.0);
        assertThat(result.entries()).extracting(entry -> entry.bucketStart()).containsExactly(Instant.parse("2025-01-31T00:00:00Z"), Instant.parse("2025-02-28T00:00:00Z"));
    }

    @Test
    void chatModeBreakdownAggregatesUnknownAndInactiveSessionsWithoutEligibleMessages() {
        when(repository.findSessionsByMode(FROM, TO, "ALL", true)).thenReturn(
                List.of(new IrisDashboardModeSessionsDTO("UNKNOWN", 1, 0), new IrisDashboardModeSessionsDTO("CHAT", 2, 1), new IrisDashboardModeSessionsDTO("EMPTY", 1, 0)));
        when(repository.findResponsesByMode(FROM, TO, "ALL"))
                .thenReturn(List.of(new IrisDashboardModeResponsesDTO("UNKNOWN", 1, 1), new IrisDashboardModeResponsesDTO("CHAT", 1, 0)));
        var result = service.computeBreakdown(FROM, TO, IrisDashboardBreakdownDimension.CHAT_MODE, IrisDashboardAiSelection.ALL);
        assertThat(result).filteredOn(entry -> entry.label().equals("UNKNOWN")).singleElement()
                .satisfies(entry -> assertThat(entry.values()).containsEntry("noResponseRate", 100.0).containsEntry("activeSessions", 0.0));
        assertThat(result).filteredOn(entry -> entry.label().equals("CHAT")).singleElement()
                .satisfies(entry -> assertThat(entry.values()).containsEntry("sessions", 2.0).containsEntry("activeSessions", 1.0).containsEntry("noResponseRate", 0.0));
        assertThat(result).filteredOn(entry -> entry.label().equals("EMPTY")).singleElement()
                .satisfies(entry -> assertThat(entry.values()).containsEntry("messages", 0.0).containsEntry("noResponseRate", 0.0));
    }

    @Test
    void responseTimesRejectInvalidTemporalValues() {
        when(repository.findResponseTimes(FROM, TO, "ALL")).thenReturn(List.<Object[]>of(new Object[] { null, FROM }), List.<Object[]>of(new Object[] { "invalid", FROM }));
        assertThatThrownBy(() -> service.computeTimeSeries(FROM, TO, "day", IrisDashboardMetric.RESPONSE_TIME, IrisDashboardAiSelection.ALL))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Cannot convert null to Instant");
        assertThatThrownBy(() -> service.computeTimeSeries(FROM, TO, "day", IrisDashboardMetric.RESPONSE_TIME, IrisDashboardAiSelection.ALL))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("java.lang.String");
    }

    @Test
    void overviewExcludesFreshMessagesAndNegativeResponseTimes() {
        Instant fresh = TO.plusSeconds(86400);
        Instant cutoff = service.computeStaleBefore(fresh, fresh);
        when(repository.findMessageStats(FROM, fresh, "ALL")).thenReturn(new IrisDashboardMessageStatsDTO(3, 1, 1, 0, 0, 0, 0, 0));
        when(repository.findResponseCounts(FROM, cutoff, "ALL")).thenReturn(new IrisDashboardResponseCountsDTO(2L, 2, 1L, 1));
        when(repository.findResponseTimes(FROM, fresh, "ALL")).thenReturn(List.of(new Object[] { FROM, FROM.minusSeconds(1) }, new Object[] { FROM, null }));
        var result = service.computeOverview(FROM, fresh, IrisDashboardAiSelection.ALL);
        assertThat(result.noResponseRate()).isEqualTo(50.0);
        assertThat(result.noResponseMessageCount()).isEqualTo(1);
        assertThat(result.avgResponseTimeSeconds()).isZero();
    }
}

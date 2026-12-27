package de.tum.cit.aet.artemis.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.admin.dto.FeatureUsageLabelDayCallsDTO;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/**
 * Tests how the daily use of a feature is cut into the slices of its trend line.
 */
class FeatureUsageTrendSliceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);

    @Test
    void shouldKeepOneSlicePerDayUpToThirtyDays() {
        Map<String, List<Long>> trend = FeatureUsageQueryService.trendByLabel(List.of(day("A", 0, 4), day("A", 29, 6)), FROM, 30);

        assertThat(trend.get("A")).hasSize(30).startsWith(4L).endsWith(6L);
    }

    @Test
    void shouldMergeDaysIntoThirtySlicesOfEqualLengthForALongWindow() {
        // 90 days become 30 slices of three days, and 180 days 30 slices of six
        assertThat(FeatureUsageQueryService.trendByLabel(List.of(day("A", 0, 1), day("A", 2, 2), day("A", 3, 4), day("A", 89, 8)), FROM, 90).get("A")).hasSize(30)
                .startsWith(3L, 4L).endsWith(8L);
        assertThat(FeatureUsageQueryService.trendByLabel(List.of(day("A", 5, 1), day("A", 6, 2), day("A", 179, 8)), FROM, 180).get("A")).hasSize(30).startsWith(1L, 2L)
                .endsWith(8L);
    }

    @Test
    void shouldSumTheCallsOfOneSlice() {
        assertThat(FeatureUsageQueryService.trendByLabel(List.of(day("A", 1, 5), day("A", 1, 7)), FROM, 7).get("A")).containsExactly(0L, 12L, 0L, 0L, 0L, 0L, 0L);
    }

    @Test
    void shouldIgnoreWhatIsOutsideTheWindowOrBelongsToNoFeature() {
        Map<String, List<Long>> trend = FeatureUsageQueryService.trendByLabel(List.of(day("A", -1, 9), day("A", 7, 9), new FeatureUsageLabelDayCallsDTO(null, FROM, 9)), FROM, 7);

        assertThat(trend).isEmpty();
    }

    @Test
    void shouldAddUpTheWholeCatalogueAndLeaveOutLabelsThatBelongToNoFeature() {
        String first = UserFeature.values()[0].name();
        String second = UserFeature.values()[1].name();

        List<Long> total = FeatureUsageQueryService.totalTrend(List.of(day(first, 1, 5), day(second, 1, 7), day(second, 3, 2), day("configuration/old-label", 1, 100)), FROM, 7);

        assertThat(total).containsExactly(0L, 12L, 0L, 2L, 0L, 0L, 0L);
    }

    @Test
    void shouldCutThePreviousWindowLikeTheCurrentOneAndKeepEmptySlices() {
        String label = UserFeature.values()[0].name();
        List<FeatureUsageLabelDayCallsDTO> days = List.of(day(label, -7, 4), day(label, -1, 6), day(label, 0, 9));

        // both windows have as many slices as days, whatever was used, so the chart can draw them on one axis
        assertThat(FeatureUsageQueryService.totalTrend(days, FROM.minusDays(7), 7)).containsExactly(4L, 0L, 0L, 0L, 0L, 0L, 6L);
        assertThat(FeatureUsageQueryService.totalTrend(days, FROM, 7)).containsExactly(9L, 0L, 0L, 0L, 0L, 0L, 0L);
        assertThat(FeatureUsageQueryService.totalTrend(List.of(), FROM, 90)).hasSize(30).containsOnly(0L);
    }

    private static FeatureUsageLabelDayCallsDTO day(String label, int offset, long calls) {
        return new FeatureUsageLabelDayCallsDTO(label, FROM.plusDays(offset), calls);
    }
}

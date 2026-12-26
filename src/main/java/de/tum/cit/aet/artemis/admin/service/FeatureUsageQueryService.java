package de.tum.cit.aet.artemis.admin.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.domain.FeatureUsageStatus;
import de.tum.cit.aet.artemis.admin.dto.FeatureAdoptionDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageActiveDaysDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageEntryDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageLabelDayCallsDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageOverviewDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageTrendPointDTO;
import de.tum.cit.aet.artemis.admin.dto.UserFeatureUsageDTO;
import de.tum.cit.aet.artemis.admin.repository.FeatureUsageStatisticsRepository;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.domain.FeatureKind;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureAdoptionContributor;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureAdoptionEntry;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/**
 * Assembles the feature usage report for the admin page and the weekly email.
 * <p>
 * The inventory is kept per endpoint; this is where it is rolled up into the user-facing features of the
 * {@link UserFeature} catalogue. Only actions and views count as use. Automatic calls by the client and calls by other
 * systems are reported next to them, but never decide whether a feature was used.
 */
@Profile(PROFILE_CORE)
@Service
@Lazy
public class FeatureUsageQueryService {

    private static final Logger log = LoggerFactory.getLogger(FeatureUsageQueryService.class);

    private final FeatureUsageStatisticsRepository featureUsageStatisticsRepository;

    private final List<FeatureAdoptionContributor> adoptionContributors;

    public FeatureUsageQueryService(FeatureUsageStatisticsRepository featureUsageStatisticsRepository, List<FeatureAdoptionContributor> adoptionContributors) {
        this.featureUsageStatisticsRepository = featureUsageStatisticsRepository;
        this.adoptionContributors = adoptionContributors;
    }

    /**
     * How much older than the newest registration a feature may be and still count as currently offered.
     * <p>
     * Nodes of a cluster restart at different moments, and a rolling deployment can spread over a while, so the newest
     * timestamp alone would classify perfectly live features as retired for as long as one node lags. A day of slack is far
     * longer than any deployment and far shorter than a release cycle.
     */
    private static final Duration REGISTRATION_TOLERANCE = Duration.ofDays(1);

    /**
     * How many slices the trend line of a feature row is made of at most. A 180 day window is drawn as 30 slices of six days,
     * because a line of 180 points in a table cell is noise and would make the report several times larger for nothing.
     */
    static final int MAX_TREND_POINTS = 30;

    private static final Map<String, UserFeature> FEATURES_BY_NAME = Arrays.stream(UserFeature.values())
            .collect(Collectors.toUnmodifiableMap(UserFeature::name, Function.identity()));

    /**
     * The moment before which a REST registration counts as retired, given the newest registration in the inventory.
     *
     * @param inventoryRefreshedAt the newest REST registration timestamp
     * @return the cutoff to compare a feature's {@code lastRegisteredAt} against
     */
    private static Instant retirementCutoff(Instant inventoryRefreshedAt) {
        return inventoryRefreshedAt.minus(REGISTRATION_TOLERANCE);
    }

    /**
     * Builds the report for the last {@code days} days.
     * <p>
     * The endpoints are grouped into user-facing features here rather than on the client, so the page and the weekly email
     * are built from one aggregation and cannot disagree.
     *
     * @param days       the length of the window
     * @param callerRole restrict the counters to callers of this role, or {@code null} for every caller
     * @return the report, with every catalogue feature and every inventory row
     */
    public FeatureUsageOverviewDTO getOverview(int days, @Nullable Role callerRole) {
        LocalDate from = windowStart(days);
        Instant inventoryRefreshedAt = featureUsageStatisticsRepository.findInventoryRefreshedAt().orElse(Instant.EPOCH);
        Instant retiredBefore = retirementCutoff(inventoryRefreshedAt);
        List<FeatureUsageEntryDTO> endpoints = (callerRole == null ? featureUsageStatisticsRepository.findUsageSince(from)
                : featureUsageStatisticsRepository.findUsageSinceForRole(from, callerRole)).stream().map(entry -> entry.withRetired(isRetired(entry, retiredBefore)))
                .sorted(Comparator.comparingLong(FeatureUsageEntryDTO::callCount).reversed().thenComparing(FeatureUsageEntryDTO::module)
                        .thenComparing(FeatureUsageEntryDTO::identifier))
                .toList();

        // Grouped per feature in the database: the per-endpoint counts cannot be combined into this without either double
        // counting a shared day or losing the days only one endpoint was used on.
        Map<String, FeatureUsageActiveDaysDTO> activeDaysByLabel = (callerRole == null ? featureUsageStatisticsRepository.findActiveDaysPerFeatureSince(from)
                : featureUsageStatisticsRepository.findActiveDaysPerFeatureSinceForRole(from, callerRole)).stream()
                .collect(Collectors.toMap(FeatureUsageActiveDaysDTO::featureLabel, Function.identity()));
        // One query covers both windows: the one before this one, so that a feature's use can be read as a direction, and this
        // one, which the rows' trends are cut from. Like the window itself it is restricted to the caller role, otherwise the two
        // would answer different questions.
        List<FeatureUsageLabelDayCallsDTO> dailyUse = callerRole == null ? featureUsageStatisticsRepository.findDailyUsePerFeatureSince(from.minusDays(days))
                : featureUsageStatisticsRepository.findDailyUsePerFeatureSinceForRole(from.minusDays(days), callerRole);
        Map<UserFeature, Long> previousUseByFeature = previousUseByFeature(dailyUse, from);
        Map<String, List<Long>> trendByLabel = trendByLabel(dailyUse, from, days);
        List<UserFeatureUsageDTO> features = summarizePerFeature(endpoints, activeDaysByLabel, previousUseByFeature, trendByLabel);
        long previousUsedFeatures = countFeatures(features, feature -> feature.status() != FeatureUsageStatus.NOT_AVAILABLE && feature.previousUseCount() > 0);

        return new FeatureUsageOverviewDTO(days, from, callerRole, countFeatures(features, feature -> feature.status() != FeatureUsageStatus.NOT_AVAILABLE),
                countFeatures(features, feature -> feature.status() == FeatureUsageStatus.USED),
                countFeatures(features, feature -> feature.status() == FeatureUsageStatus.ONLY_AUTOMATIC),
                countFeatures(features, feature -> feature.status() == FeatureUsageStatus.UNUSED),
                countFeatures(features, feature -> feature.status() == FeatureUsageStatus.NOT_AVAILABLE), countFeatures(features, UserFeatureUsageDTO::noActions),
                endpoints.stream().filter(FeatureUsageEntryDTO::retired).count(), features.stream().mapToLong(UserFeatureUsageDTO::actionCount).sum(),
                features.stream().mapToLong(UserFeatureUsageDTO::viewCount).sum(), features.stream().mapToLong(UserFeatureUsageDTO::automaticCount).sum(),
                features.stream().mapToLong(UserFeatureUsageDTO::systemCount).sum(), features.stream().mapToLong(UserFeatureUsageDTO::previousUseCount).sum(), previousUsedFeatures,
                totalTrend(dailyUse, from, days), totalTrend(dailyUse, from.minusDays(days), days), inventoryRefreshedAt,
                featureUsageStatisticsRepository.findRecordingSince().orElse(null), features, endpoints, featureUsageStatisticsRepository.findRoleDistributionSince(from));
    }

    /**
     * Rolls the days before {@code from} up into the actions and views of the previous window per catalogue feature. Rows that
     * belong to no catalogue feature are dropped, like in the report, so that both windows cover the same set.
     */
    private static Map<UserFeature, Long> previousUseByFeature(List<FeatureUsageLabelDayCallsDTO> days, LocalDate from) {
        Map<UserFeature, Long> useByFeature = new EnumMap<>(UserFeature.class);
        for (FeatureUsageLabelDayCallsDTO day : days) {
            UserFeature feature = day.usageDay().isBefore(from) ? resolveFeature(day.featureLabel()) : null;
            if (feature != null) {
                useByFeature.merge(feature, day.callCount(), Long::sum);
            }
        }
        return useByFeature;
    }

    /**
     * Condenses the daily use of the whole catalogue into slices, cut exactly like {@link #trendByLabel}.
     * <p>
     * Labels outside the catalogue are left out, like in the headline, so that the chart adds up to the number above it.
     *
     * @param days   the days that saw an action or a view, per feature label
     * @param from   the first day of the window
     * @param window the length of the window in days
     * @return one count per slice, oldest first. Slices without use are zero, so two windows always have the same length.
     */
    static List<Long> totalTrend(List<FeatureUsageLabelDayCallsDTO> days, LocalDate from, int window) {
        List<FeatureUsageLabelDayCallsDTO> catalogued = days.stream().filter(day -> resolveFeature(day.featureLabel()) != null).toList();
        long[] total = new long[(window + sliceDays(window) - 1) / sliceDays(window)];
        trendByLabel(catalogued, from, window).values().forEach(slices -> {
            for (int slice = 0; slice < total.length; slice++) {
                total[slice] += slices.get(slice);
            }
        });
        return Arrays.stream(total).boxed().toList();
    }

    private static int sliceDays(int window) {
        return (window + MAX_TREND_POINTS - 1) / MAX_TREND_POINTS;
    }

    /**
     * Condenses the daily use of every feature into at most {@link #MAX_TREND_POINTS} slices of equal length, oldest first.
     * <p>
     * Computed here, next to the aggregation, so that the sparkline of a row and its numbers come from the same buckets, and
     * so that the client never has to know how the window is cut.
     *
     * @param days   the days that saw an action or a view, per feature label
     * @param from   the first day of the window
     * @param window the length of the window in days
     * @return per feature label one count per slice. Labels without any use are absent.
     */
    static Map<String, List<Long>> trendByLabel(List<FeatureUsageLabelDayCallsDTO> days, LocalDate from, int window) {
        int sliceDays = sliceDays(window);
        int slices = (window + sliceDays - 1) / sliceDays;
        Map<String, long[]> slicesByLabel = new HashMap<>();
        for (FeatureUsageLabelDayCallsDTO day : days) {
            if (day.featureLabel() == null) {
                continue;
            }
            long offset = ChronoUnit.DAYS.between(from, day.usageDay());
            // checked before dividing: integer division would round a day before the window towards the first slice
            if (offset >= 0 && offset < window) {
                slicesByLabel.computeIfAbsent(day.featureLabel(), label -> new long[slices])[(int) (offset / sliceDays)] += day.callCount();
            }
        }
        Map<String, List<Long>> trendByLabel = new HashMap<>();
        slicesByLabel.forEach((label, counts) -> trendByLabel.put(label, Arrays.stream(counts).boxed().toList()));
        return trendByLabel;
    }

    /**
     * Resolves the feature an inventory row serves.
     * <p>
     * A row that is no longer offered keeps the label it was last registered with, which may be a label from before the
     * catalogue or a constant that has since been removed. Such a row is reported as an endpoint, but belongs to no feature.
     *
     * @param featureLabel the stored label
     * @return the catalogue entry, or {@code null} if the label resolves to none
     */
    @Nullable
    public static UserFeature resolveFeature(@Nullable String featureLabel) {
        return featureLabel == null ? null : FEATURES_BY_NAME.get(featureLabel);
    }

    /**
     * Rolls the inventory rows up into one entry per catalogue feature, in catalogue order.
     * <p>
     * Every catalogue feature gets an entry, including the ones without a single inventory row: those are the features this
     * deployment does not offer, and leaving them out would hide that from the page. Retired rows contribute their calls,
     * because they are part of the feature's history in the window, but not to whether the feature is still offered.
     *
     * @param endpoints            the inventory rows of the window
     * @param activeDaysByLabel    the exact distinct-day counts per feature label
     * @param previousUseByFeature actions and views of the window before, per feature
     * @param trendByLabel         the condensed daily use of the window, per feature label
     * @return one entry per catalogue feature
     */
    static List<UserFeatureUsageDTO> summarizePerFeature(List<FeatureUsageEntryDTO> endpoints, Map<String, FeatureUsageActiveDaysDTO> activeDaysByLabel,
            Map<UserFeature, Long> previousUseByFeature, Map<String, List<Long>> trendByLabel) {
        Map<UserFeature, List<FeatureUsageEntryDTO>> endpointsByFeature = new EnumMap<>(UserFeature.class);
        for (FeatureUsageEntryDTO endpoint : endpoints) {
            UserFeature feature = resolveFeature(endpoint.featureLabel());
            if (feature != null) {
                endpointsByFeature.computeIfAbsent(feature, key -> new ArrayList<>()).add(endpoint);
            }
        }
        return Arrays.stream(UserFeature.values()).map(feature -> summarize(feature, endpointsByFeature.getOrDefault(feature, List.of()), activeDaysByLabel.get(feature.name()),
                previousUseByFeature.getOrDefault(feature, 0L), trendByLabel.getOrDefault(feature.name(), List.of()))).toList();
    }

    private static UserFeatureUsageDTO summarize(UserFeature feature, List<FeatureUsageEntryDTO> endpoints, @Nullable FeatureUsageActiveDaysDTO activeDays, long previousUseCount,
            List<Long> trend) {
        List<FeatureUsageEntryDTO> offered = endpoints.stream().filter(endpoint -> !endpoint.retired()).toList();
        List<FeatureUsageEntryDTO> use = endpoints.stream().filter(FeatureUsageEntryDTO::countsAsUse).toList();
        long actionCount = sumCalls(endpoints, FeatureInteraction.ACTION);
        long viewCount = sumCalls(endpoints, FeatureInteraction.VIEW);
        long automaticCount = sumCalls(endpoints, FeatureInteraction.AUTOMATIC);
        long systemCount = sumCalls(endpoints, FeatureInteraction.SYSTEM);
        boolean hasActionEndpoints = offered.stream().anyMatch(endpoint -> endpoint.interaction() == FeatureInteraction.ACTION);

        FeatureUsageStatus status;
        if (offered.isEmpty()) {
            status = FeatureUsageStatus.NOT_AVAILABLE;
        }
        else if (actionCount + viewCount > 0) {
            status = FeatureUsageStatus.USED;
        }
        else if (automaticCount + systemCount > 0) {
            status = FeatureUsageStatus.ONLY_AUTOMATIC;
        }
        else {
            status = FeatureUsageStatus.UNUSED;
        }
        boolean noActions = status == FeatureUsageStatus.USED && hasActionEndpoints && actionCount == 0;

        return new UserFeatureUsageDTO(feature, feature.getArea(), status, noActions, actionCount, viewCount, automaticCount, systemCount,
                use.stream().mapToLong(FeatureUsageEntryDTO::errorCount).sum(), use.stream().mapToLong(FeatureUsageEntryDTO::durationSumMs).sum(),
                use.stream().mapToInt(FeatureUsageEntryDTO::durationMaxMs).max().orElse(0), activeDays == null ? 0 : activeDays.activeDays(),
                activeDays == null ? 0 : activeDays.actionDays(), latestDay(use),
                latestDay(use.stream().filter(endpoint -> endpoint.interaction() == FeatureInteraction.ACTION).toList()),
                offered.stream().map(FeatureUsageEntryDTO::module).distinct().sorted().toList(), offered.size(), hasActionEndpoints, previousUseCount, trend);
    }

    @Nullable
    private static LocalDate latestDay(List<FeatureUsageEntryDTO> endpoints) {
        return endpoints.stream().map(FeatureUsageEntryDTO::lastUsedDay).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
    }

    private static long sumCalls(List<FeatureUsageEntryDTO> endpoints, FeatureInteraction interaction) {
        return endpoints.stream().filter(endpoint -> endpoint.interaction() == interaction).mapToLong(FeatureUsageEntryDTO::callCount).sum();
    }

    private static long countFeatures(List<UserFeatureUsageDTO> features, Predicate<UserFeatureUsageDTO> condition) {
        return features.stream().filter(condition).count();
    }

    /**
     * The first day of a window of {@code days} days that ends today, in UTC like the buckets.
     *
     * @param days the length of the window
     * @return the first day to include
     */
    static LocalDate windowStart(int days) {
        return LocalDate.now(ZoneOffset.UTC).minusDays(days - 1L);
    }

    /**
     * Only REST features can be recognised as retired, because they are re-registered from the mapping table on every
     * startup. Git and background features are registered the first time they are used, so an old timestamp there means
     * "rarely used", not "gone", and treating it as gone would quietly hide them from the report.
     */
    private static boolean isRetired(FeatureUsageEntryDTO feature, Instant retiredBefore) {
        return feature.featureKind() == FeatureKind.REST && feature.lastRegisteredAt().isBefore(retiredBefore);
    }

    /**
     * Returns the daily calls of one feature per interaction over the last {@code days} days.
     *
     * @param feature    the feature to chart, summed over every endpoint that serves it
     * @param days       the length of the window
     * @param callerRole optional filter, restricting the totals to callers whose highest global role is this one
     * @return the daily totals per interaction in chronological order, without the days that saw no calls
     */
    public List<FeatureUsageTrendPointDTO> getFeatureTrend(UserFeature feature, int days, @Nullable Role callerRole) {
        LocalDate from = windowStart(days);
        // Mirrors getOverview: a chart opened on a role-filtered table has to answer the same question the table does.
        if (callerRole != null) {
            return featureUsageStatisticsRepository.findDailyUsageOfFeatureSinceForRole(feature.name(), from, callerRole);
        }
        return featureUsageStatisticsRepository.findDailyUsageOfFeatureSince(feature.name(), from);
    }

    /**
     * Returns the daily calls of individual inventory rows per interaction over the last {@code days} days.
     *
     * @param featureIds the inventory rows to chart, summed per day
     * @param days       the length of the window
     * @param callerRole optional filter, restricting the totals to callers whose highest global role is this one
     * @return the daily totals per interaction in chronological order, without the days that saw no calls
     */
    public List<FeatureUsageTrendPointDTO> getTrend(Collection<Long> featureIds, int days, @Nullable Role callerRole) {
        if (featureIds.isEmpty()) {
            return List.of();
        }
        LocalDate from = windowStart(days);
        if (callerRole != null) {
            return featureUsageStatisticsRepository.findDailyUsageSinceForRole(featureIds, from, callerRole);
        }
        return featureUsageStatisticsRepository.findDailyUsageSince(featureIds, from);
    }

    /**
     * Collects the adoption counts of every module that reports any.
     * <p>
     * A contributor that fails must not take the whole page down with it, so each is asked separately and a failure is
     * reported as no entries rather than as an error.
     *
     * @return the adoption entries, grouped by module and then by setting
     */
    public List<FeatureAdoptionDTO> getAdoption() {
        return adoptionContributors.stream().flatMap(contributor -> collectSafely(contributor).stream())
                .map(entry -> new FeatureAdoptionDTO(entry.module(), entry.key(), entry.feature(), entry.count(), entry.total()))
                .sorted(Comparator.comparing(FeatureAdoptionDTO::module).thenComparing(FeatureAdoptionDTO::key)).toList();
    }

    private List<FeatureAdoptionEntry> collectSafely(FeatureAdoptionContributor contributor) {
        try {
            return contributor.collectAdoption();
        }
        catch (Exception e) {
            log.error("Feature adoption contributor {} failed, its entries are missing from the report", contributor.getClass().getSimpleName(), e);
            return List.of();
        }
    }
}

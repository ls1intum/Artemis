package de.tum.cit.aet.artemis.admin.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.domain.FeatureUsageStatus;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageAreaSummaryDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageDigestDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageFeatureChangeDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageOverviewDTO;
import de.tum.cit.aet.artemis.admin.dto.UserFeatureUsageDTO;
import de.tum.cit.aet.artemis.core.service.featureusage.ProductArea;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/**
 * Aggregates the weekly feature usage digest.
 * <p>
 * Built on the same report the admin page shows, so the email and the page can never disagree. The numbers are rolled up per
 * product area, because a table of every feature is unreadable in an email and would defeat the point: the digest is there
 * to make someone open the page, not to replace it. Features appear by name only where the name is the finding: the few
 * that grew or fell most, and the ones nobody used. Use means actions and views, as on the page.
 */
@Profile(PROFILE_CORE)
@Service
@Lazy
public class FeatureUsageDigestService {

    /** A week. The email is weekly, so anything else would compare unlike windows. */
    public static final int DIGEST_WINDOW_IN_DAYS = 7;

    /** How many risers and how many fallers the email lists. More would turn a summary back into the report. */
    static final int MAX_CHANGES = 3;

    /** How many features that stopped the email names. */
    static final int MAX_STOPPED = 5;

    /** How many features the email names that nobody used. The rest is a count, and the page lists them. */
    static final int MAX_UNUSED_FEATURES_LISTED = 15;

    /** How many areas the email lists in its table. */
    static final int MAX_AREAS = 6;

    /** How many of those are reserved for areas that offer features nobody used, so that a dead area cannot be crowded out. */
    static final int MAX_IDLE_AREAS = 2;

    /**
     * What a feature has to change by, in percent, to count as growing or declining. Smaller moves are the ordinary swing of a
     * week and would fill the list with noise.
     */
    static final long MIN_CHANGE_PERCENT = 10;

    /** How many uses either window needs for the change to mean something: three uses against two is not a trend. */
    static final long MIN_USES_FOR_CHANGE = 10;

    private final FeatureUsageQueryService featureUsageQueryService;

    public FeatureUsageDigestService(FeatureUsageQueryService featureUsageQueryService) {
        this.featureUsageQueryService = featureUsageQueryService;
    }

    /**
     * Builds the digest for the last {@link #DIGEST_WINDOW_IN_DAYS} days.
     *
     * @return the digest, with the busiest areas first
     */
    public FeatureUsageDigestDTO buildWeeklyDigest() {
        FeatureUsageOverviewDTO overview = featureUsageQueryService.getOverview(DIGEST_WINDOW_IN_DAYS, null);
        LocalDate to = LocalDate.now(ZoneOffset.UTC);

        // Without a recording of the whole window before, every feature would read as new and every figure as a rise, which
        // says something about the missing data and nothing about use. The page does not compare then, and neither does the mail.
        boolean comparable = overview.recordingSince() != null
                && !overview.recordingSince().isAfter(overview.from().minusDays(DIGEST_WINDOW_IN_DAYS).atStartOfDay(ZoneOffset.UTC).toInstant());

        // An area counts as reported when it offers features or saw use in either window: one whose last feature went away
        // still has to explain the drop in the headline, which counts every catalogue feature in both windows. The table lists
        // the busiest of them and the mail says how many it left out, so such an area is at least counted.
        List<FeatureUsageAreaSummaryDTO> summaries = Arrays.stream(ProductArea.values()).map(area -> summarize(area, overview.features()))
                .filter(summary -> summary.availableFeatures() > 0 || summary.useCount() > 0 || summary.previousUseCount() > 0).toList();
        // The ones that were used before come first: an area that went from busy to silent matters more than one that never was used
        List<FeatureUsageAreaSummaryDTO> idleAreas = summaries.stream().filter(summary -> summary.useCount() == 0 && summary.availableFeatures() > 0)
                .sorted(Comparator.comparingLong(FeatureUsageAreaSummaryDTO::previousUseCount).reversed()).limit(MAX_IDLE_AREAS).toList();
        List<FeatureUsageAreaSummaryDTO> busyAreas = summaries.stream().filter(summary -> summary.useCount() > 0)
                .sorted(Comparator.comparingLong(FeatureUsageAreaSummaryDTO::useCount).reversed()).limit(MAX_AREAS - (long) idleAreas.size()).toList();
        List<FeatureUsageAreaSummaryDTO> areas = Stream.concat(busyAreas.stream(), idleAreas.stream()).map(area -> comparable ? area : area.withoutPrevious()).toList();

        List<FeatureUsageFeatureChangeDTO> changes = overview.features().stream().filter(feature -> feature.status() != FeatureUsageStatus.NOT_AVAILABLE)
                .map(feature -> new FeatureUsageFeatureChangeDTO(feature.feature(), feature.area(), feature.useCount(), feature.previousUseCount())).toList();
        List<FeatureUsageFeatureChangeDTO> risers = changes.stream().filter(change -> comparable && change.difference() > 0 && isNoticeable(change))
                .sorted(Comparator.comparingLong(FeatureUsageFeatureChangeDTO::difference).reversed()).limit(MAX_CHANGES).toList();
        List<FeatureUsageFeatureChangeDTO> fallers = changes.stream().filter(change -> comparable && change.useCount() > 0 && change.difference() < 0 && isNoticeable(change))
                .sorted(Comparator.comparingLong(FeatureUsageFeatureChangeDTO::difference)).limit(MAX_CHANGES).toList();
        List<FeatureUsageFeatureChangeDTO> stopped = changes.stream().filter(change -> comparable && change.useCount() == 0 && change.previousUseCount() >= MIN_USES_FOR_CHANGE)
                .sorted(Comparator.comparingLong(FeatureUsageFeatureChangeDTO::difference)).limit(MAX_STOPPED).toList();

        // The catalogue lists related features together, so keeping its order keeps the names of one area side by side
        // Those that stopped have their own list, so a feature is named once
        Set<UserFeature> stoppedFeatures = stopped.stream().map(FeatureUsageFeatureChangeDTO::feature).collect(Collectors.toSet());
        List<UserFeature> neverUsed = overview.features().stream().filter(
                feature -> (feature.status() == FeatureUsageStatus.UNUSED || feature.status() == FeatureUsageStatus.ONLY_AUTOMATIC) && !stoppedFeatures.contains(feature.feature()))
                .map(UserFeatureUsageDTO::feature).toList();

        // The same figure as the page's headline: actions and views of every catalogue feature, offered here or not
        long useCount = overview.actionCount() + overview.viewCount();
        return new FeatureUsageDigestDTO(DIGEST_WINDOW_IN_DAYS, overview.from(), to, useCount, comparable ? overview.previousUseCount() : 0, overview.availableFeatures(),
                overview.usedFeatures(), comparable ? overview.previousUsedFeatures() : 0, overview.onlyAutomatic() + overview.unusedFeatures(), comparable,
                overview.recordingSince(), areas, summaries.size() - (long) areas.size(), risers, fallers, stopped, neverUsed.size(),
                neverUsed.stream().limit(MAX_UNUSED_FEATURES_LISTED).toList());
    }

    /** Whether a change is big enough, in relative and in absolute terms, to be worth a line in the email. */
    private static boolean isNoticeable(FeatureUsageFeatureChangeDTO change) {
        if (Math.max(change.useCount(), change.previousUseCount()) < MIN_USES_FOR_CHANGE) {
            return false;
        }
        // Compared unrounded: 219 against 200 is 9.5 percent, which the displayed 10 must not let through
        return change.previousUseCount() == 0 || Math.abs(change.difference()) * 100 >= MIN_CHANGE_PERCENT * change.previousUseCount();
    }

    private static FeatureUsageAreaSummaryDTO summarize(ProductArea area, List<UserFeatureUsageDTO> features) {
        List<UserFeatureUsageDTO> ofArea = features.stream().filter(feature -> feature.area() == area).toList();
        List<UserFeatureUsageDTO> available = ofArea.stream().filter(feature -> feature.status() != FeatureUsageStatus.NOT_AVAILABLE).toList();
        // Use is summed over every feature of the area, like the headline, so the rows add up to it
        return new FeatureUsageAreaSummaryDTO(area, ofArea.stream().mapToLong(UserFeatureUsageDTO::useCount).sum(),
                ofArea.stream().mapToLong(UserFeatureUsageDTO::previousUseCount).sum(), available.stream().filter(feature -> feature.status() == FeatureUsageStatus.USED).count(),
                available.size());
    }
}

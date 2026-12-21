package de.tum.cit.aet.artemis.admin.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/**
 * The weekly feature usage summary that goes out by email.
 * <p>
 * Deliberately a summary and not a copy of the admin page. The email exists to make someone open the page, so it carries
 * the few numbers that tell them whether it is worth doing. Use means actions and views throughout; automatic calls are
 * only reported as the number of features that received nothing else.
 *
 * @param days                 the length of the window
 * @param from                 the first day covered
 * @param to                   the last day covered
 * @param useCount             actions and views across all features in the window
 * @param previousUseCount     actions and views over the equally long window before it
 * @param availableFeatures    features this deployment offers
 * @param usedFeatures         of those, how many saw an action or a view
 * @param previousUsedFeatures of those, how many saw one in the window before
 * @param unusedFeatures       of those, how many saw neither, which is the number the page is really about. It includes the
 *                                 features that stopped, which are listed by name separately.
 * @param comparable           whether the window before was recorded in full. If not, the previous figures are zero and the
 *                                 digest names no change, because every feature would read as new.
 * @param recordingSince       when this deployment started recording, so a young instance cannot imply a year of evidence
 * @param areas                the areas the email lists: the busiest ones, plus up to two that offer features nobody used, so
 *                                 that an area that went quiet is a row and not an omission. Busiest first.
 * @param moreAreas            how many areas the email leaves out, so it can say so
 * @param risers               the features whose use grew most in absolute terms, so the email says where the activity is
 * @param fallers              the features whose use fell most, while still being used
 * @param stopped              the features that were used in the window before and not at all in this one, which is the
 *                                 finding that most needs a reaction
 * @param neverUsedFeatures    the unused features that are not listed as stopped, which the list below names
 * @param neverUsedFeatureList the first of those, in catalogue order and cut off at a length an email can carry. The count
 *                                 above says how many there really are, so the email can say "and 12 more".
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FeatureUsageDigestDTO(int days, LocalDate from, LocalDate to, long useCount, long previousUseCount, long availableFeatures, long usedFeatures,
        long previousUsedFeatures, long unusedFeatures, boolean comparable, @Nullable Instant recordingSince, List<FeatureUsageAreaSummaryDTO> areas, long moreAreas,
        List<FeatureUsageFeatureChangeDTO> risers, List<FeatureUsageFeatureChangeDTO> fallers, List<FeatureUsageFeatureChangeDTO> stopped, long neverUsedFeatures,
        List<UserFeature> neverUsedFeatureList) {

    /**
     * The change of the headline use against the previous window, in percent, or {@code null} when there is nothing to compare.
     *
     * @return the signed percentage change, or {@code null} if the previous window saw no use
     */
    public @Nullable Long useChangePercent() {
        return previousUseCount == 0 ? null : Math.round((useCount - previousUseCount) * 100.0 / previousUseCount);
    }

    /**
     * How many more features were used than in the previous window, which is negative when fewer were.
     *
     * @return the signed difference, or zero when the window before was not recorded in full
     */
    public long usedFeaturesDifference() {
        return comparable ? usedFeatures - previousUsedFeatures : 0;
    }

    /**
     * Whether anything at all was used in the window. A digest with no data at all reads as a broken deployment, so the
     * template says so explicitly instead of showing a table of zeros.
     *
     * @return true if no action and no view was recorded
     */
    public boolean isEmpty() {
        return useCount == 0;
    }
}

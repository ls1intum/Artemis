package de.tum.cit.aet.artemis.admin.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.service.featureusage.ProductArea;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/**
 * How the use of one feature changed against the window before, for the biggest risers and fallers of the weekly email.
 * <p>
 * Use means actions and views, as everywhere else.
 *
 * @param feature          the catalogue entry
 * @param area             the product area it is listed under
 * @param useCount         actions and views over the window
 * @param previousUseCount actions and views over the equally long window before it
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FeatureUsageFeatureChangeDTO(UserFeature feature, ProductArea area, long useCount, long previousUseCount) {

    /**
     * The absolute change in uses, which is what ranks a change: a jump from 2 to 4 doubles a feature and tells nobody
     * anything, while one from 400 to 600 does.
     *
     * @return uses now minus uses before, negative for a drop
     */
    public long difference() {
        return useCount - previousUseCount;
    }

    /**
     * The change in percent, or {@code null} when the feature was not used before and there is nothing to compare against.
     *
     * @return the signed percentage change, or {@code null} if the previous window saw no use
     */
    @Nullable
    public Long changePercent() {
        if (previousUseCount == 0) {
            return null;
        }
        return Math.round(difference() * 100.0 / previousUseCount);
    }
}

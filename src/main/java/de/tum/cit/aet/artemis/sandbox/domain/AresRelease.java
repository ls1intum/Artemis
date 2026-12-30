package de.tum.cit.aet.artemis.sandbox.domain;

import java.util.List;
import java.util.Set;

/**
 * What one Ares release accepts, and what changes for an exercise that moves to it.
 *
 * @param aresVersion          the release, as it is pinned in the build file
 * @param minimumFormatVersion the oldest policy-format version it accepts; 0 if the manifest does not state what the release accepts
 * @param maximumFormatVersion the newest policy-format version it accepts; 0 if the manifest does not state what the release accepts
 * @param fields               the field paths it accepts; empty if the manifest does not state what the release accepts
 * @param upgradeNotes         what an instructor has to check when an exercise moves to this release from an older one, e.g. a permission that is no longer
 *                                 granted implicitly; empty if there is nothing to check
 */
public record AresRelease(String aresVersion, int minimumFormatVersion, int maximumFormatVersion, Set<String> fields, List<String> upgradeNotes) {

    private static final String TEST_BEHAVIOR = "regardingTheSupervisedCode.theFollowingTestBehaviorIsConfigured.";

    /** The categories of test behavior settings that the policy editor offers. */
    private static final Set<String> TEST_BEHAVIOR_CATEGORIES = Set.of(TEST_BEHAVIOR + "regardingTheStrictTimeoutForTheTestCases",
            TEST_BEHAVIOR + "regardingTheOutputOfTheTestCases", TEST_BEHAVIOR + "regardingTheFailureFeedbackForTheTestCases",
            TEST_BEHAVIOR + "regardingTheVisibilityAndScheduleOfTheTestCases");

    /**
     * @return whether the manifest states which format versions and fields the release accepts; a release without them cannot be checked, like one the
     *         manifest does not list
     */
    public boolean checkable() {
        return !fields.isEmpty();
    }

    /**
     * @return whether the release reads every category of test behavior settings, which only policy format 2 has
     */
    public boolean acceptsTestBehavior() {
        return maximumFormatVersion >= 2 && fields.containsAll(TEST_BEHAVIOR_CATEGORIES);
    }
}

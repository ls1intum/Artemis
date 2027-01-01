package de.tum.cit.aet.artemis.iris.service.settings;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettings;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettingsEntity;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisRateLimitConfiguration;
import de.tum.cit.aet.artemis.iris.dto.IrisCourseSettingsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisCourseSettingsWithRateLimitDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisRateLimitConfigurationDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisCourseSettingsRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisCourseSettingsRepository.CourseSettingsRow;

/**
 * Service entry point for interacting with the new single layer Iris settings model.
 */
@Service
@Conditional(IrisEnabled.class)
@Lazy
public class IrisSettingsService {

    private final IrisCourseSettingsRepository irisCourseSettingsRepository;

    private final CourseRepository courseRepository;

    private final int configuredDefaultRateLimit;

    private final int configuredDefaultTimeframeHours;

    private final FeatureToggleService featureToggleService;

    public IrisSettingsService(IrisCourseSettingsRepository irisCourseSettingsRepository, CourseRepository courseRepository,
            @Value("${artemis.iris.ratelimit.default-limit:0}") int configuredDefaultRateLimit,
            @Value("${artemis.iris.ratelimit.default-timeframe-hours:0}") int configuredDefaultTimeframeHours, FeatureToggleService featureToggleService) {
        this.irisCourseSettingsRepository = irisCourseSettingsRepository;
        this.courseRepository = courseRepository;
        this.configuredDefaultRateLimit = configuredDefaultRateLimit;
        this.configuredDefaultTimeframeHours = configuredDefaultTimeframeHours;
        this.featureToggleService = featureToggleService;
    }

    /**
     * The course flag decides whether a course's students get struggle detection; this decides whether anyone can.
     * Read live rather than snapshotted: an admin turning the feature off is meant to take effect at once, on every
     * node, without a restart.
     *
     * @return {@code true} by default, unless the installation turned the mechanism off; {@code false} if the
     *         feature state is missing or cannot be read
     */
    public boolean isGlobalStruggleEnabled() {
        return featureToggleService.isFeatureEnabled(Feature.IrisProactiveStruggle);
    }

    /**
     * Returns the effective settings for the given course.
     *
     * @param course the course
     * @return settings DTO (defaults if no custom settings exist)
     */
    public IrisCourseSettings getSettingsForCourse(@NonNull Course course) {
        return getSettingsForCourse(course.getId());
    }

    /**
     * Returns the effective settings for the given course id.
     *
     * @param courseId the course id
     * @return settings DTO (defaults if no custom settings exist)
     */
    public IrisCourseSettings getSettingsForCourse(long courseId) {
        return irisCourseSettingsRepository.findByCourseId(courseId).map(IrisCourseSettingsEntity::getSettings).orElseGet(IrisCourseSettings::defaultSettings);
    }

    /**
     * Returns the Iris settings mapped to a DTO for REST responses.
     *
     * @param courseId the course id
     * @return DTO containing the payload with effective rate limits
     */
    public IrisCourseSettingsWithRateLimitDTO getCourseSettingsWithRateLimit(long courseId) {
        return toRestSettings(courseId, getSettingsForCourse(courseId));
    }

    /**
     * Updates the Iris settings of a course. Every course owns a permanent settings row, created with the course, so this
     * only changes its payload and never inserts a row.
     * <p>
     * Handles null payloads (uses current settings), sanitization, and instructor restrictions.
     *
     * @param courseId the course id
     * @param payload  the new payload (nullable, will use current settings if null)
     * @param isAdmin  whether the requesting user is an admin (admins can change variant and rate limits)
     * @return DTO representing the persisted state
     */
    public IrisCourseSettingsWithRateLimitDTO updateCourseSettings(long courseId, IrisCourseSettings payload, boolean isAdmin) {
        var current = getSettingsForCourse(courseId);
        var request = Objects.requireNonNullElse(payload, current);
        // A full PUT cannot tell "this was cleared" from "the client does not know this field": both arrive as null.
        // Merging the persisted value is what keeps a decision alive across a save from any of the three clients
        // that write these settings, only one of which edits the two proactive flags.
        request = IrisCourseSettings.of(request.enabled(), request.customInstructions(), request.variant(), request.supportLevel(), request.rateLimit(),
                mergeOmitted(request.proactiveStruggleEnabled(), current.proactiveStruggleEnabled()),
                mergeOmitted(request.legacyBuildTriggersEnabled(), current.legacyBuildTriggersEnabled()));
        var sanitizedRequest = sanitizePayload(request);
        var sanitizedCurrent = sanitizePayload(current);

        if (!isAdmin) {
            enforceInstructorRestrictions(sanitizedRequest, sanitizedCurrent);
        }

        if (irisCourseSettingsRepository.updateSettings(courseId, sanitizedRequest) != 1) {
            // Nothing was stored, so answering with the requested values would claim a change that did not happen
            throw new EntityNotFoundException("IrisCourseSettings", courseId);
        }
        return toRestSettings(courseId, sanitizedRequest);
    }

    private IrisCourseSettingsWithRateLimitDTO toRestSettings(long courseId, IrisCourseSettings settings) {
        var defaults = getApplicationRateLimitDefaults();
        var effective = resolveEffectiveRateLimit(settings, defaults);
        return new IrisCourseSettingsWithRateLimitDTO(courseId, IrisCourseSettingsDTO.of(settings), IrisRateLimitConfigurationDTO.of(effective),
                IrisRateLimitConfigurationDTO.of(defaults));
    }

    /**
     * @param courseId the course ID
     * @return the rate limit configuration used for enforcement in this course
     */
    public IrisRateLimitConfiguration getEffectiveRateLimit(long courseId) {
        return resolveEffectiveRateLimit(getSettingsForCourse(courseId), getApplicationRateLimitDefaults());
    }

    // Resolves one nullable flag of an incoming payload against what is stored.
    private static @Nullable Boolean mergeOmitted(@Nullable Boolean requested, @Nullable Boolean stored) {
        return requested != null ? requested : stored;
    }

    // Validates that non-admin users are not trying to change restricted settings. Variant and rate limits are deployment concerns and
    // stay admin-only; everything else on the course, the proactive toggles included, is a teaching decision its instructor owns.
    private void enforceInstructorRestrictions(IrisCourseSettings request, IrisCourseSettings current) {
        if (!Objects.equals(request.variant(), current.variant())) {
            throw new AccessForbiddenAlertException("Only administrators can change the Iris pipeline variant", "IrisSettings", "irisVariantRestricted");
        }

        if (!Objects.equals(request.rateLimit(), current.rateLimit())) {
            throw new AccessForbiddenAlertException("Only administrators can change Iris rate limits", "IrisSettings", "irisRateLimitRestricted");
        }

    }

    /**
     * Checks whether Iris is enabled for the given course id.
     *
     * @param courseId the course id
     * @return {@code true} if enabled
     */
    public boolean isEnabledForCourse(long courseId) {
        return getSettingsForCourse(courseId).enabled();
    }

    /**
     * Checks whether Iris is enabled for the given course.
     *
     * @param course the course entity
     * @return {@code true} if enabled
     */
    public boolean isEnabledForCourse(@NonNull Course course) {
        return isEnabledForCourse(course.getId());
    }

    /**
     * Keeps only the course IDs whose Iris course settings are enabled.
     * <p>
     * A course without a settings row counts as enabled, because {@link IrisCourseSettings#defaultSettings()} defaults to enabled. The settings are resolved with a single query,
     * so scoping to many courses does not turn into one lookup per course.
     *
     * @param courseIds the course IDs to filter
     * @return the subset whose Iris settings are enabled, in the order of the input
     */
    public List<Long> filterCourseIdsWithIrisEnabled(Collection<Long> courseIds) {
        if (courseIds.isEmpty()) {
            return List.of();
        }
        var disabledCourseIds = irisCourseSettingsRepository.findAllByCourseIdIn(courseIds).stream().filter(row -> !row.settings().enabled()).map(CourseSettingsRow::courseId)
                .collect(Collectors.toSet());
        return courseIds.stream().filter(courseId -> !disabledCourseIds.contains(courseId)).toList();
    }

    /**
     * Returns the IDs of all courses whose Iris course settings are disabled. A course without a settings row counts as enabled, see
     * {@link #filterCourseIdsWithIrisEnabled}. Reads every settings row, because the flag lives in the JSON payload; only an unscoped
     * request by an administrator needs this, since every other caller has a bounded course list to filter instead.
     *
     * @return the IDs of the courses with Iris disabled
     */
    public List<Long> findCourseIdsWithIrisDisabled() {
        return irisCourseSettingsRepository.findAllBy().stream().filter(row -> !row.settings().enabled()).map(CourseSettingsRow::courseId).toList();
    }

    /**
     * Ensures Iris is enabled for the supplied course, otherwise throws an access exception.
     *
     * @param course the course
     */
    public void ensureEnabledForCourseOrElseThrow(Course course) {
        if (!isEnabledForCourse(course)) {
            throw new AccessForbiddenAlertException("Iris is disabled for course " + course.getId(), "Iris", "iris.course_disabled");
        }
    }

    /**
     * Shortcut to fetch a course by id and return the settings.
     *
     * @param courseId the course id
     * @return the Iris settings for the course
     */
    public IrisCourseSettings getSettingsForCourseOrThrow(long courseId) {
        courseRepository.findByIdElseThrow(courseId);
        return getSettingsForCourse(courseId);
    }

    /**
     * Returns the application-level default rate limit configuration.
     * <p>
     * Interprets the configured values as follows:
     * - (-1, -1) = unlimited (returns null, null)
     * - Not set / both 0 with old config = unlimited (returns null, null)
     * - Otherwise: requests < 0 → 0 (blocking), timeframe < 1 → 1 (minimum 1 hour)
     *
     * @return the default rate limit configuration from application properties
     */
    public IrisRateLimitConfiguration getApplicationRateLimitDefaults() {
        // (-1, -1) means unlimited
        if (configuredDefaultRateLimit == -1 && configuredDefaultTimeframeHours == -1) {
            return new IrisRateLimitConfiguration(null, null);
        }

        // Sanitize: requests < 0 → 0 (blocking), timeframe < 1 → 1 (minimum)
        int requests = Math.max(configuredDefaultRateLimit, 0);
        int timeframe = Math.max(configuredDefaultTimeframeHours, 1);

        // If both end up as 0/1 due to old config with 0,0, treat as unlimited
        if (requests == 0 && timeframe == 1 && configuredDefaultRateLimit == 0 && configuredDefaultTimeframeHours == 0) {
            return new IrisRateLimitConfiguration(null, null);
        }

        return new IrisRateLimitConfiguration(requests, timeframe);
    }

    /**
     * Sanitizes a payload before it is used for permission checks or persistence.
     *
     * @param payload incoming payload
     * @return sanitized payload
     */
    public IrisCourseSettings sanitizePayload(IrisCourseSettings payload) {
        if (payload == null) {
            return IrisCourseSettings.defaultSettings();
        }
        var sanitizedRateLimit = sanitizeRateLimit(payload.rateLimit());
        // The raw nullable value, not the effective one: collapsing null to true here would destroy the
        // "undecided" state before updateCourseSettings gets to merge it.
        return IrisCourseSettings.of(payload.enabled(), payload.customInstructions(), payload.variant(), payload.supportLevel(), sanitizedRateLimit,
                payload.proactiveStruggleEnabled(), payload.legacyBuildTriggersEnabled());
    }

    private IrisRateLimitConfiguration sanitizeRateLimit(IrisRateLimitConfiguration rateLimit) {
        if (rateLimit == null) {
            return null; // null = use defaults, non-null = explicit override
        }

        boolean hasRequests = rateLimit.requests() != null;
        boolean hasTimeframe = rateLimit.timeframeHours() != null;

        // Both empty = use defaults (return null)
        if (!hasRequests && !hasTimeframe) {
            return null;
        }

        // One filled, one empty = invalid
        if (hasRequests != hasTimeframe) {
            throw new BadRequestAlertException("Both rate limit fields must be filled or both must be empty", "IrisSettings", "irisRateLimitBothRequired");
        }

        // Both filled - validate values
        // Note: 0 requests means "no requests allowed" (blocking)
        if (rateLimit.requests() < 0) {
            throw new BadRequestAlertException("Rate limit requests must be 0 or greater", "IrisSettings", "irisRateLimitRequestsInvalid");
        }

        if (rateLimit.timeframeHours() <= 0) {
            throw new BadRequestAlertException("Rate limit timeframe must be greater than 0", "IrisSettings", "irisRateLimitTimeframeInvalid");
        }

        return rateLimit;
    }

    private IrisRateLimitConfiguration resolveEffectiveRateLimit(@NonNull IrisCourseSettings settings, IrisRateLimitConfiguration defaults) {
        defaults = Objects.requireNonNullElse(defaults, IrisRateLimitConfiguration.empty());

        // null rateLimit = no override, use defaults
        if (settings.rateLimit() == null) {
            return defaults;
        }

        // Non-null rateLimit = explicit override (null values inside = unlimited)
        return settings.rateLimit();
    }
}

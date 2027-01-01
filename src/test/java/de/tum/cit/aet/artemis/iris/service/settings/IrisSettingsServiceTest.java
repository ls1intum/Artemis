package de.tum.cit.aet.artemis.iris.service.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.iris.AbstractIrisIntegrationTest;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettings;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisPipelineVariant;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisRateLimitConfiguration;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisSupportLevel;
import de.tum.cit.aet.artemis.iris.repository.IrisCourseSettingsRepository;

class IrisSettingsServiceTest extends AbstractIrisIntegrationTest {

    private static final String TEST_PREFIX = "irissettingsservice";

    @Autowired
    private IrisSettingsService irisSettingsService;

    @Autowired
    private IrisCourseSettingsRepository irisCourseSettingsRepository;

    private Course course;

    @BeforeEach
    void setUp() {
        course = courseUtilService.createCourse();
    }

    @Test
    void getSettingsForCourse_returnsStoredDefaultsForNewCourse() {
        var settings = irisSettingsService.getSettingsForCourse(course);

        assertThat(settings.enabled()).isTrue();
        assertThat(settings.customInstructions()).isNull();
        assertThat(settings.variant()).isEqualTo(IrisPipelineVariant.DEFAULT);
        assertThat(settings.rateLimit()).isNull();
    }

    @Test
    void getSettingsForCourse_returnsStoredSettings() {
        var customRateLimit = new IrisRateLimitConfiguration(12, 6);
        var payload = IrisCourseSettings.of(false, "stored", IrisPipelineVariant.ADVANCED, IrisSupportLevel.MODERATE, customRateLimit);
        irisSettingsService.updateCourseSettings(course.getId(), payload, true);

        var settings = irisSettingsService.getSettingsForCourse(course.getId());

        assertThat(settings.enabled()).isFalse();
        assertThat(settings.customInstructions()).isEqualTo("stored");
        assertThat(settings.variant()).isEqualTo(IrisPipelineVariant.ADVANCED);
        assertThat(settings.rateLimit()).isEqualTo(customRateLimit);
    }

    /**
     * The null-ness of the parameter is a static contract now, expressed with {@code @NonNull} rather than a
     * {@code requireNonNull} call, so there is no message of ours to assert. What is still worth pinning is that the
     * method fails rather than quietly answering with the default settings for no course at all.
     */
    @Test
    void getSettingsForCourse_throwsOnNullCourse() {
        assertThatThrownBy(() -> irisSettingsService.getSettingsForCourse((Course) null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void isEnabledForCourse_usesDefaultsForNewCourse() {
        assertThat(irisSettingsService.isEnabledForCourse(course.getId())).isTrue();
    }

    @Test
    void isEnabledForCourse_reflectsDisabledCourse() {
        disableIrisFor(course);

        assertThat(irisSettingsService.isEnabledForCourse(course)).isFalse();
        assertThat(irisSettingsService.isEnabledForCourse(course.getId())).isFalse();
    }

    @Test
    void courseLists_reflectDisabledCoursesAndTreatAMissingRowAsEnabled() {
        var enabledCourse = courseUtilService.createCourse();
        var courseWithoutSettings = courseUtilService.createCourse();
        irisCourseSettingsRepository.deleteByCourseId(courseWithoutSettings.getId());
        disableIrisFor(course);

        assertThat(irisSettingsService.filterCourseIdsWithIrisEnabled(List.of(courseWithoutSettings.getId(), course.getId(), enabledCourse.getId())))
                .containsExactly(courseWithoutSettings.getId(), enabledCourse.getId());
        assertThat(irisSettingsService.findCourseIdsWithIrisDisabled()).contains(course.getId()).doesNotContain(enabledCourse.getId(), courseWithoutSettings.getId());
    }

    @Test
    void isEnabledForCourse_throwsOnNullCourse() {
        assertThatThrownBy(() -> irisSettingsService.isEnabledForCourse((Course) null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void getCourseSettingsWithRateLimit_usesApplicationDefaultsWhenOverridesMissing() {
        enableIrisFor(course);

        var dto = irisSettingsService.getCourseSettingsWithRateLimit(course.getId());

        assertThat(dto.settings().enabled()).isTrue();
        assertThat(dto.applicationRateLimitDefaults()).isNotNull();
        assertThat(dto.effectiveRateLimit()).isNotNull();
    }

    @Test
    void updateCourseSettings_failsInsteadOfFakingASaveWhenTheCourseHasNoSettingsRow() {
        // Every course owns a settings row; if it is gone, answering with the requested values would claim a save that never happened
        irisCourseSettingsRepository.deleteByCourseId(course.getId());
        var payload = IrisCourseSettings.of(false, "never stored", IrisPipelineVariant.ADVANCED, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(100, 24));

        assertThatThrownBy(() -> irisSettingsService.updateCourseSettings(course.getId(), payload, true)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void updateCourseSettings_sanitizesCustomInstructions() {
        var payload = IrisCourseSettings.of(false, "  keep trimmed  ", IrisPipelineVariant.ADVANCED, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(100, 24));

        var dto = irisSettingsService.updateCourseSettings(course.getId(), payload, true);

        assertThat(dto.settings().customInstructions()).isEqualTo("keep trimmed");
        assertThat(dto.settings().rateLimit().requests()).isEqualTo(100);
        assertThat(dto.settings().rateLimit().timeframeHours()).isEqualTo(24);
    }

    /**
     * The reason the legacy-trigger field is nullable at all. Two of the three Angular components that PUT these
     * settings never touch the switch and send whatever they read back, and a full PUT overwrites everything. Without
     * the merge, saving the enabled toggle from the onboarding page would quietly re-arm Artemis' own proactive
     * events on a course whose admin had turned them off.
     */
    @Test
    void updateCourseSettings_aPayloadWithoutTheLegacyFlagKeepsTheStoredDecision() {
        irisSettingsService.updateCourseSettings(course.getId(), IrisCourseSettings.of(true, null, null, null, null, false, false), true);

        var unaware = IrisCourseSettings.of(true, "changed by a client that does not know the flag", null, null, null, false, null);
        var dto = irisSettingsService.updateCourseSettings(course.getId(), unaware, true);

        assertThat(dto.settings().legacyBuildTriggersEnabled()).isFalse();
        assertThat(dto.settings().customInstructions()).isEqualTo("changed by a client that does not know the flag");
    }

    @Test
    void updateCourseSettings_anExplicitLegacyDecisionIsPersisted() {
        var dto = irisSettingsService.updateCourseSettings(course.getId(), IrisCourseSettings.of(true, null, null, null, null, false, false), true);
        assertThat(dto.settings().toDomain().legacyBuildTriggersEffective()).isFalse();

        var reEnabled = irisSettingsService.updateCourseSettings(course.getId(), IrisCourseSettings.of(true, null, null, null, null, false, true), true);
        assertThat(reEnabled.settings().toDomain().legacyBuildTriggersEffective()).isTrue();
    }

    @Test
    void updateCourseSettings_anUntouchedCourseReadsAsOn() {
        var dto = irisSettingsService.updateCourseSettings(course.getId(), IrisCourseSettings.of(true, null, null, null, null), true);

        assertThat(dto.settings().legacyBuildTriggersEnabled()).isNull();
        assertThat(dto.settings().toDomain().legacyBuildTriggersEffective()).isTrue();
    }

    @Test
    void updateCourseSettings_anInstructorOwnsBothProactiveToggles() {
        // Both flags are course-scoped teaching decisions, so a non-admin save may set either one.
        var saved = irisSettingsService.updateCourseSettings(course.getId(), IrisCourseSettings.of(true, "instructor edit", null, null, null, true, false), false);

        assertThat(saved.settings().proactiveStruggleEnabled()).isTrue();
        assertThat(saved.settings().legacyBuildTriggersEnabled()).isFalse();
        assertThat(saved.settings().customInstructions()).isEqualTo("instructor edit");
    }

    @Test
    void updateCourseSettings_aClientThatOmitsTheProactiveFlagsLeavesThemAlone() {
        irisSettingsService.updateCourseSettings(course.getId(), IrisCourseSettings.of(true, null, null, null, null, true, false), false);

        // Null is "this client does not edit the field", not "reset it": both stored decisions have to survive a
        // save from the two clients that only ever touch `enabled`, and from a browser predating the fields.
        var saved = irisSettingsService.updateCourseSettings(course.getId(), IrisCourseSettings.of(true, "later edit", null, null, null, null, null), false);

        assertThat(saved.settings().proactiveStruggleEnabled()).isTrue();
        assertThat(saved.settings().legacyBuildTriggersEnabled()).isFalse();
        assertThat(saved.settings().customInstructions()).isEqualTo("later edit");
    }

    @Test
    void updateCourseSettings_rejectsNegativeRateLimit() {
        enableIrisFor(course);

        var invalidPayload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(-1, 24));

        assertThatThrownBy(() -> irisSettingsService.updateCourseSettings(course.getId(), invalidPayload, true)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Rate limit requests must be 0 or greater");
    }

    @Test
    void updateCourseSettings_rejectsPartialRateLimit_onlyRequests() {
        enableIrisFor(course);

        var invalidPayload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(100, null));

        assertThatThrownBy(() -> irisSettingsService.updateCourseSettings(course.getId(), invalidPayload, true)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Both rate limit fields must be filled or both must be empty");
    }

    @Test
    void updateCourseSettings_rejectsPartialRateLimit_onlyTimeframe() {
        enableIrisFor(course);

        var invalidPayload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(null, 24));

        assertThatThrownBy(() -> irisSettingsService.updateCourseSettings(course.getId(), invalidPayload, true)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Both rate limit fields must be filled or both must be empty");
    }

    @Test
    void updateCourseSettings_rejectsZeroTimeframe() {
        enableIrisFor(course);

        var invalidPayload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(100, 0));

        assertThatThrownBy(() -> irisSettingsService.updateCourseSettings(course.getId(), invalidPayload, true)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Rate limit timeframe must be greater than 0");
    }

    @Test
    void updateCourseSettings_rejectsNegativeTimeframe() {
        enableIrisFor(course);

        var invalidPayload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(100, -5));

        assertThatThrownBy(() -> irisSettingsService.updateCourseSettings(course.getId(), invalidPayload, true)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Rate limit timeframe must be greater than 0");
    }

    @Test
    void updateCourseSettings_acceptsBothFieldsEmpty() {
        enableIrisFor(course);

        // Both null = use defaults (should return null rateLimit)
        var payload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(null, null));

        var dto = irisSettingsService.updateCourseSettings(course.getId(), payload, true);

        assertThat(dto.settings().rateLimit()).isNull();
    }

    @Test
    void updateCourseSettings_acceptsNullRateLimit() {
        enableIrisFor(course);

        // null rateLimit = use defaults
        var payload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, null);

        var dto = irisSettingsService.updateCourseSettings(course.getId(), payload, true);

        assertThat(dto.settings().rateLimit()).isNull();
    }

    @Test
    void updateCourseSettings_acceptsBothFieldsFilled() {
        enableIrisFor(course);

        var payload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(100, 24));

        var dto = irisSettingsService.updateCourseSettings(course.getId(), payload, true);

        assertThat(dto.settings().rateLimit()).isNotNull();
        assertThat(dto.settings().rateLimit().requests()).isEqualTo(100);
        assertThat(dto.settings().rateLimit().timeframeHours()).isEqualTo(24);
    }

    @Test
    void updateCourseSettings_acceptsZeroRequests() {
        enableIrisFor(course);

        // 0 requests means "blocking" (no requests allowed) - should be allowed as a valid configuration
        var payload = IrisCourseSettings.of(true, null, null, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(0, 24));

        var dto = irisSettingsService.updateCourseSettings(course.getId(), payload, true);

        // 0 is stored as-is (rate limit service treats it as blocking)
        assertThat(dto.settings().rateLimit()).isNotNull();
        assertThat(dto.settings().rateLimit().requests()).isZero();
        assertThat(dto.settings().rateLimit().timeframeHours()).isEqualTo(24);
    }

    @Test
    void sanitizePayload_returnsDefaultSettingsForNull() {
        var sanitized = irisSettingsService.sanitizePayload(null);

        assertThat(sanitized).isEqualTo(IrisCourseSettings.defaultSettings());
    }

    @Test
    void sanitizePayload_convertsEmptyRateLimitToNull() {
        var payload = IrisCourseSettings.of(true, "instructions", IrisPipelineVariant.DEFAULT, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(null, null));

        var sanitized = irisSettingsService.sanitizePayload(payload);

        assertThat(sanitized.rateLimit()).isNull();
    }

    @Test
    void sanitizePayload_preservesNullRateLimit() {
        var payload = IrisCourseSettings.of(true, "instructions", IrisPipelineVariant.DEFAULT, IrisSupportLevel.MODERATE, null);

        var sanitized = irisSettingsService.sanitizePayload(payload);

        assertThat(sanitized.rateLimit()).isNull();
    }

    @Test
    void sanitizePayload_acceptsValidRateLimit() {
        var payload = IrisCourseSettings.of(true, "instructions", IrisPipelineVariant.DEFAULT, IrisSupportLevel.MODERATE, new IrisRateLimitConfiguration(5, 2));

        var sanitized = irisSettingsService.sanitizePayload(payload);

        assertThat(sanitized.rateLimit()).isEqualTo(new IrisRateLimitConfiguration(5, 2));
    }

    @Test
    void sanitizePayload_preservesSupportLevel() {
        var payload = IrisCourseSettings.of(true, "instructions", IrisPipelineVariant.DEFAULT, IrisSupportLevel.HIGH, null);

        var sanitized = irisSettingsService.sanitizePayload(payload);

        assertThat(sanitized.supportLevel()).isEqualTo(IrisSupportLevel.HIGH);
    }

    @Test
    void updateCourseSettings_asInstructor_canChangeSupportLevel() {
        enableIrisFor(course);
        var current = irisSettingsService.getSettingsForCourse(course.getId());
        var payload = IrisCourseSettings.of(current.enabled(), current.customInstructions(), current.variant(), IrisSupportLevel.LOW, current.rateLimit());

        // isAdmin = false: support level is intentionally instructor-editable, so this must not throw
        var dto = irisSettingsService.updateCourseSettings(course.getId(), payload, false);

        assertThat(dto.settings().supportLevel()).isEqualTo(IrisSupportLevel.LOW);
        assertThat(irisSettingsService.getSettingsForCourse(course.getId()).supportLevel()).isEqualTo(IrisSupportLevel.LOW);
    }

    @Test
    void getApplicationRateLimitDefaults_returnsUnlimitedForMinusOnes() {
        var service = createServiceWithDefaults(-1, -1);

        var defaults = service.getApplicationRateLimitDefaults();

        assertThat(defaults.requests()).isNull();
        assertThat(defaults.timeframeHours()).isNull();
    }

    @Test
    void getApplicationRateLimitDefaults_returnsUnlimitedForLegacyZeros() {
        var service = createServiceWithDefaults(0, 0);

        var defaults = service.getApplicationRateLimitDefaults();

        assertThat(defaults.requests()).isNull();
        assertThat(defaults.timeframeHours()).isNull();
    }

    @Test
    void getApplicationRateLimitDefaults_sanitizesNegativeAndZeroValues() {
        var service = createServiceWithDefaults(-5, 0);

        var defaults = service.getApplicationRateLimitDefaults();

        assertThat(defaults.requests()).isZero();
        assertThat(defaults.timeframeHours()).isEqualTo(1);
    }

    @Test
    void getApplicationRateLimitDefaults_returnsZeroOneWhenConfigNotLegacy() {
        var service = createServiceWithDefaults(0, 1);

        var defaults = service.getApplicationRateLimitDefaults();

        assertThat(defaults.requests()).isZero();
        assertThat(defaults.timeframeHours()).isEqualTo(1);
    }

    @Test
    void getApplicationRateLimitDefaults_sanitizesNegativeTimeframe() {
        var service = createServiceWithDefaults(5, -2);

        var defaults = service.getApplicationRateLimitDefaults();

        assertThat(defaults.requests()).isEqualTo(5);
        assertThat(defaults.timeframeHours()).isEqualTo(1);
    }

    @Test
    void getApplicationRateLimitDefaults_sanitizesNegativeRequests() {
        var service = createServiceWithDefaults(-3, 4);

        var defaults = service.getApplicationRateLimitDefaults();

        assertThat(defaults.requests()).isZero();
        assertThat(defaults.timeframeHours()).isEqualTo(4);
    }

    @Test
    void getApplicationRateLimitDefaults_returnsConfiguredValues() {
        var service = createServiceWithDefaults(20, 12);

        var defaults = service.getApplicationRateLimitDefaults();

        assertThat(defaults.requests()).isEqualTo(20);
        assertThat(defaults.timeframeHours()).isEqualTo(12);
    }

    @Test
    void getSettingsForCourseOrThrow_returnsSettings() {
        enableIrisFor(course);
        configureCourseSettings(course, "test instructions", IrisPipelineVariant.ADVANCED);

        var settings = irisSettingsService.getSettingsForCourseOrThrow(course.getId());

        assertThat(settings).isNotNull();
        assertThat(settings.enabled()).isTrue();
        assertThat(settings.customInstructions()).isEqualTo("test instructions");
        assertThat(settings.variant()).isEqualTo(IrisPipelineVariant.ADVANCED);
    }

    @Test
    void getSettingsForCourseOrThrow_throwsWhenCourseNotFound() {
        long nonExistentCourseId = 99999L;

        assertThatThrownBy(() -> irisSettingsService.getSettingsForCourseOrThrow(nonExistentCourseId)).isInstanceOf(EntityNotFoundException.class).hasMessageContaining("Course");
    }

    @Test
    void getSettingsForCourseOrThrow_returnsStoredDefaultsForNewCourse() {
        var settings = irisSettingsService.getSettingsForCourseOrThrow(course.getId());

        assertThat(settings.enabled()).isTrue();
        assertThat(settings.customInstructions()).isNull();
        assertThat(settings.variant()).isEqualTo(IrisPipelineVariant.DEFAULT);
        assertThat(settings.rateLimit()).isNull();
    }

    private IrisSettingsService createServiceWithDefaults(int defaultLimit, int defaultTimeframeHours) {
        return new IrisSettingsService(mock(IrisCourseSettingsRepository.class), mock(CourseRepository.class), defaultLimit, defaultTimeframeHours,
                mock(FeatureToggleService.class));
    }
}

package de.tum.cit.aet.artemis.core.service.feature;

import static de.tum.cit.aet.artemis.core.web.CoreWebsocketTopics.FEATURE_TOGGLES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.admin.service.RateLimitConfigurationService;
import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.config.ApplicationConfiguration;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;

class FeatureToggleInitializationTest {

    @ParameterizedTest
    @CsvSource({ "false,false,false", "true,false,false", "false,true,false", "true,true,true" })
    void combinedReconcileSeedRequiresBothPassesAndOtherSeedsRemainIndependent(boolean missing, boolean drift, boolean combined) {
        var provider = new LocalDataProviderService();
        var rateLimit = mock(RateLimitConfigurationService.class);
        when(rateLimit.isRateLimitingEnabled()).thenReturn(true);
        var profiles = mock(ProfileService.class);
        when(profiles.isDevActive()).thenReturn(true);
        var service = new FeatureToggleService(mock(WebsocketMessagingService.class), provider, profiles, rateLimit, true, missing, drift, true);
        ReflectionTestUtils.setField(service, "scienceEnabledOnStart", true);
        assertThat(service.isFeatureEnabled(Feature.GlobalSearchReconcile)).isEqualTo(combined);
        assertThat(service.isFeatureEnabled(Feature.GlobalSearchReconcileOrphan)).isTrue();
        assertThat(service.isFeatureEnabled(Feature.GlobalSearch)).isTrue();
        assertThat(service.isFeatureEnabled(Feature.Science)).isTrue();
        assertThat(service.isFeatureEnabled(Feature.RateLimit)).isTrue();
        assertThat(service.isFeatureEnabled(Feature.LectureContentProcessing)).isFalse();
        assertThat(service.isFeatureEnabled(Feature.Deimos)).isFalse();
    }

    @Test
    void irisSolutionChoiceDefaultsToEnabledAndPreservesTheGlobalChoiceAcrossServiceReinitialization() {
        var provider = new LocalDataProviderService();
        var websocket = mock(WebsocketMessagingService.class);
        var profiles = mock(ProfileService.class);
        var rateLimit = mock(RateLimitConfigurationService.class);
        var service = new FeatureToggleService(websocket, provider, profiles, rateLimit, false, false, false, false);
        assertThat(service.isFeatureEnabled(Feature.IrisSolutionChoice)).isTrue();
        service.disableFeature(Feature.IrisSolutionChoice);

        var restarted = new FeatureToggleService(websocket, provider, profiles, rateLimit, false, false, false, false);
        assertThat(restarted.isFeatureEnabled(Feature.IrisSolutionChoice)).isFalse();
        restarted.enableFeature(Feature.IrisSolutionChoice);
        assertThat(service.isFeatureEnabled(Feature.IrisSolutionChoice)).isTrue();
    }

    @Test
    void smartQuizzesDefaultsToDisabledAndKeepsAnExistingEnabledChoice() {
        var provider = new LocalDataProviderService();
        var websocket = mock(WebsocketMessagingService.class);
        var profiles = mock(ProfileService.class);
        var rateLimit = mock(RateLimitConfigurationService.class);
        var service = new FeatureToggleService(websocket, provider, profiles, rateLimit, false, false, false, false);

        assertThat(service.disabledFeatures()).contains(Feature.SmartQuizzes);
        service.enableFeature(Feature.SmartQuizzes);

        var reinitializedService = new FeatureToggleService(websocket, provider, profiles, rateLimit, false, false, false, false);
        assertThat(reinitializedService.isFeatureEnabled(Feature.SmartQuizzes)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({ ",,false", ",true,true", ",false,false", "true,,true", "false,,false", "true,false,true", "false,true,false", "true,true,true", "false,false,false" })
    void startupAppliesTheConfiguredFeatureValue(Boolean configured, Boolean saved, boolean expected) {
        assertStartupValue(Feature.SmartQuizzes, "artemis.hyperion.quiz-pool.enabled-on-startup", configured, saved, expected);
        assertStartupValue(Feature.AtlasAgent, "artemis.atlas.agent.enabled-on-startup", configured, saved, expected);
    }

    private void assertStartupValue(Feature feature, String property, Boolean configured, Boolean saved, boolean expected) {
        var provider = new LocalDataProviderService();
        DistributedMap<Feature, Boolean> features = provider.getMap("features");
        if (saved != null) {
            features.put(feature, saved);
        }
        var websocket = mock(WebsocketMessagingService.class);
        var runner = startupContext(provider, websocket);
        if (configured != null) {
            runner = runner.withPropertyValues(property + "=" + configured);
        }
        runner.run(context -> {
            context.getBean(ApplicationRunner.class).run(new DefaultApplicationArguments());
            if (configured != null) {
                assertThat(features.get(feature)).as("%s shared state before the first feature read", feature).isEqualTo(expected);
            }
            var service = context.getBean(FeatureToggleService.class);
            assertThat(service.isFeatureEnabled(feature)).as("%s after startup", feature).isEqualTo(expected);
            if (configured != null && expected != Boolean.TRUE.equals(saved)) {
                verify(websocket).sendMessage(FEATURE_TOGGLES.at(), service.enabledFeatures());
            }
            else {
                verifyNoInteractions(websocket);
            }
            service.updateFeatureToggles(Map.of(feature, !expected));
            assertThat(service.isFeatureEnabled(feature)).as("%s after an admin update", feature).isEqualTo(!expected);
        });
    }

    @Test
    void smartQuizzesAndAtlasAgentCanHaveDifferentStartupValues() {
        var provider = new LocalDataProviderService();
        DistributedMap<Feature, Boolean> features = provider.getMap("features");
        features.put(Feature.SmartQuizzes, true);
        startupContext(provider, mock(WebsocketMessagingService.class))
                .withPropertyValues("artemis.hyperion.quiz-pool.enabled-on-startup=false", "artemis.atlas.agent.enabled-on-startup=true").run(context -> {
                    context.getBean(ApplicationRunner.class).run(new DefaultApplicationArguments());
                    assertThat(features.get(Feature.SmartQuizzes)).isFalse();
                    assertThat(features.get(Feature.AtlasAgent)).isTrue();
                });
    }

    private ApplicationContextRunner startupContext(DistributedDataProvider provider, WebsocketMessagingService websocket) {
        return new ApplicationContextRunner().withUserConfiguration(ApplicationConfiguration.class, FeatureToggleService.class).withPropertyValues("spring.profiles.active=core")
                .withBean(DistributedDataProvider.class, () -> provider).withBean(WebsocketMessagingService.class, () -> websocket)
                .withBean(ProfileService.class, () -> mock(ProfileService.class)).withBean(RateLimitConfigurationService.class, () -> mock(RateLimitConfigurationService.class));
    }

    @Test
    void existingRuntimeChoicesSurviveReinitializationAndLectureConfigCanEnableDevelopment() {
        var provider = new LocalDataProviderService();
        DistributedMap<Feature, Boolean> map = provider.getMap("features");
        for (Feature feature : Feature.values()) {
            map.put(feature, false);
        }
        map.put(Feature.LectureContentProcessing, true);
        var profiles = mock(ProfileService.class);
        when(profiles.isDevActive()).thenReturn(true);
        var rateLimit = mock(RateLimitConfigurationService.class);
        when(rateLimit.isRateLimitingEnabled()).thenReturn(true);
        var websocket = mock(WebsocketMessagingService.class);
        var service = new FeatureToggleService(websocket, provider, profiles, rateLimit, true, true, true, true);
        ReflectionTestUtils.setField(service, "lectureContentProcessingEnabledOnStart", true);
        assertThat(service.enabledFeatures()).containsExactly(Feature.LectureContentProcessing);
        assertThat(service.disabledFeatures()).contains(Feature.GlobalSearch, Feature.GlobalSearchReconcile, Feature.GlobalSearchReconcileOrphan, Feature.RateLimit);
        service.enableFeature(Feature.GlobalSearch);
        assertThat(service.isFeatureEnabled(Feature.GlobalSearch)).isTrue();
        service.disableFeature(Feature.LectureContentProcessing);
        assertThat(service.enabledFeatures()).containsExactly(Feature.GlobalSearch);
        service.updateFeatureToggles(Map.of(Feature.GlobalSearch, false, Feature.Science, true));
        assertThat(service.enabledFeatures()).containsExactly(Feature.Science);
        verify(websocket).sendMessage(eq(FEATURE_TOGGLES.at()), eq(List.of(Feature.Science)));
    }

    /**
     * AtlasML and Memiris were removed but keep their enum positions for the Redis key encoding. A value an older node
     * stored for one of them is dropped at startup, writes for it are ignored, and a value an older node writes later
     * never makes it look enabled.
     */
    @ParameterizedTest
    @EnumSource(value = Feature.class, names = { "AtlasML", "Memiris" })
    void aRetiredFeatureIsRemovedAtStartupAndNeverReportedAsEnabled(Feature retired) {
        var provider = new LocalDataProviderService();
        DistributedMap<Feature, Boolean> map = provider.getMap("features");
        map.put(retired, true);
        var service = new FeatureToggleService(mock(WebsocketMessagingService.class), provider, mock(ProfileService.class), mock(RateLimitConfigurationService.class), false, false,
                false, false);

        assertThat(service.enabledFeatures()).doesNotContain(retired);
        assertThat(map.containsKey(retired)).isFalse();

        service.enableFeature(retired);
        service.disableFeature(retired);
        service.updateFeatureToggles(Map.of(retired, true, Feature.Science, true));
        assertThat(map.containsKey(retired)).isFalse();
        assertThat(service.isFeatureEnabled(Feature.Science)).isTrue();

        // An older node that still knows the feature can write it directly to the shared map
        map.put(retired, true);
        assertThat(service.isFeatureEnabled(retired)).isFalse();
        assertThat(service.enabledFeatures()).doesNotContain(retired);
        map.put(retired, false);
        assertThat(service.disabledFeatures()).doesNotContain(retired);
    }

    @Test
    void unavailableStoreAndFailedBroadcastDoNotLeakExceptionsOrInventChanges() {
        var provider = mock(DistributedDataProvider.class);
        var websocket = mock(WebsocketMessagingService.class);
        var service = new FeatureToggleService(websocket, provider, mock(ProfileService.class), mock(RateLimitConfigurationService.class), false, false, false, false);
        service.enableFeature(Feature.Science);
        service.disableFeature(Feature.Science);
        service.updateFeatureToggles(Map.of(Feature.Science, true));
        assertThat(service.enabledFeatures()).isEmpty();
        verifyNoInteractions(websocket);
        var local = new LocalDataProviderService();
        DistributedMap<Feature, Boolean> map = local.getMap("features");
        when(provider.isInstanceRunning()).thenReturn(true);
        when(provider.<Feature, Boolean>getMap("features")).thenReturn(map);
        doThrow(new IllegalStateException("websocket unavailable")).when(websocket).sendMessage(any(), any(Object.class));
        service.enableFeature(Feature.Science);
        assertThat(service.isFeatureEnabled(Feature.Science)).isTrue();
    }
}

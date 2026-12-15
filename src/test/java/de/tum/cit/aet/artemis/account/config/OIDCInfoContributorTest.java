package de.tum.cit.aet.artemis.account.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import de.tum.cit.aet.artemis.core.config.Constants;

class OIDCInfoContributorTest {

    /**
     * Resolves the label the way the {@code @Value} placeholder of the contributor does, from an environment that holds only the given environment variables.
     */
    private static Map<String, Object> contributeWithEnvironmentVariables(Map<String, Object> envVars) {
        StandardEnvironment environment = new StandardEnvironment();
        MutablePropertySources sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.addFirst(new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, envVars));
        String buttonLabel = environment.resolvePlaceholders("${" + Constants.OIDC_BUTTON_LABEL_PROPERTY_NAME + ":TUM Login}");

        Info.Builder builder = new Info.Builder();
        new OIDCInfoContributor(buttonLabel).contribute(builder);
        return builder.build().getDetails();
    }

    @Test
    void shouldPublishTheLabelOfAnEnvironmentVariableWithACamelCaseKey() {
        Map<String, Object> details = contributeWithEnvironmentVariables(Map.of("INFO_OIDC_BUTTONLABEL", "Example Login"));

        assertThat(details).containsOnlyKeys(Constants.OIDC_INFO_KEY);
        assertThat(details.get(Constants.OIDC_INFO_KEY)).isEqualTo(Map.of("buttonLabel", "Example Login"));
    }

    @Test
    void shouldPublishTheDefaultLabelWhenNoneIsConfigured() {
        Map<String, Object> details = contributeWithEnvironmentVariables(Map.of());

        assertThat(details.get(Constants.OIDC_INFO_KEY)).isEqualTo(Map.of("buttonLabel", "TUM Login"));
    }
}

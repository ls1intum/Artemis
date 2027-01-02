package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

class CompatibleVersionsInfoConfigurationTest {

    @Test
    void testContribute() {
        final var info = getInfo();

        assertThat(info.getDetails()).containsKey("compatibleVersions");

        Object value = info.getDetails().get("compatibleVersions");
        assertThat(value).isInstanceOf(ArtemisCompatibleVersionsConfiguration.class);

        ArtemisCompatibleVersionsConfiguration resultConfig = (ArtemisCompatibleVersionsConfiguration) value;

        assertThat(resultConfig.getAndroid().getMin()).isEqualTo("1.2.0");
        assertThat(resultConfig.getAndroid().getRecommended()).isEqualTo("1.2.0");

        assertThat(resultConfig.getIos().getMin()).isEqualTo("1.6.1");
        assertThat(resultConfig.getIos().getRecommended()).isEqualTo("1.6.1");

        assertThat(resultConfig.getExamAttendance().getMin()).isEqualTo("3.2.1");
        assertThat(resultConfig.getExamAttendance().getRecommended()).isEqualTo("3.2.2");

        assertThat(resultConfig.getVscode().getMin()).isEqualTo("1.3.0");
        assertThat(resultConfig.getVscode().getRecommended()).isEqualTo("1.4.0");
    }

    @Test
    void testShippedDefaultsAreBound() throws Exception {
        // The kebab case key of the main application.yml (the test classpath has its own) has to reach the property, otherwise the server would send no range to the clients
        var environment = new StandardEnvironment();
        new YamlPropertySourceLoader().load("application", new FileSystemResource("src/main/resources/config/application.yml")).forEach(environment.getPropertySources()::addLast);

        var config = Binder.get(environment).bind("artemis.compatible-versions", ArtemisCompatibleVersionsConfiguration.class).get();

        assertThat(config.getExamAttendance()).isNotNull();
        assertThat(config.getExamAttendance().getMin()).isEqualTo("3.2.2");
        assertThat(config.getExamAttendance().getRecommended()).isEqualTo("3.2.2");
        assertThat(config.getVscode()).isNotNull();
        assertThat(config.getVscode().getMin()).isEqualTo("1.3.0");
        assertThat(config.getVscode().getRecommended()).isEqualTo("1.3.0");
        assertThat(config.getIos().getMin()).isNotBlank();
    }

    private static Info getInfo() {
        ArtemisCompatibleVersionsConfiguration config = new ArtemisCompatibleVersionsConfiguration();

        ArtemisCompatibleVersionsConfiguration.Platform android = new ArtemisCompatibleVersionsConfiguration.Platform();
        android.setMin("1.2.0");
        android.setRecommended("1.2.0");
        config.setAndroid(android);

        ArtemisCompatibleVersionsConfiguration.Platform ios = new ArtemisCompatibleVersionsConfiguration.Platform();
        ios.setMin("1.6.1");
        ios.setRecommended("1.6.1");
        config.setIos(ios);

        ArtemisCompatibleVersionsConfiguration.Platform examAttendance = new ArtemisCompatibleVersionsConfiguration.Platform();
        examAttendance.setMin("3.2.1");
        examAttendance.setRecommended("3.2.2");
        config.setExamAttendance(examAttendance);

        ArtemisCompatibleVersionsConfiguration.Platform vscode = new ArtemisCompatibleVersionsConfiguration.Platform();
        vscode.setMin("1.3.0");
        vscode.setRecommended("1.4.0");
        config.setVscode(vscode);

        CompatibleVersionsInfoContributor contributor = new CompatibleVersionsInfoContributor(config);

        Info.Builder builder = new Info.Builder();
        contributor.contribute(builder);
        return builder.build();
    }
}

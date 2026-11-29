package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringApplicationRunListener;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.context.WebApplicationContext;

import de.tum.cit.aet.artemis.ArtemisApp;

@Isolated("SpringApplication initializes JVM-wide state")
@EnabledIfSystemProperty(named = "artemis.architecture.roleClasses", matches = ".+")
class DedicatedRoleLauncherTest {

    @ParameterizedTest
    @CsvSource({ "CoreApp,prod,'prod,core',true", "buildagent.BuildAgentApplication,prod,'prod,buildagent',true",
            "aiworker.AiWorkerApplication,'prod,aiworker','prod,aiworker',false", "ArtemisApp,'prod,core,buildagent','prod,core,buildagent',true" })
    void preparesExpectedProfilesAndWebContext(String launcher, String profiles, String expectedProfiles, boolean web) {
        var prepared = catchThrowableOfType(SpringApplication.AbandonedRunException.class, () -> launch(launcher, profiles, "Redis"));
        assertThat(prepared).isNotNull();
        try (var context = prepared.getApplicationContext()) {
            assertThat(context.getEnvironment().getActiveProfiles()).containsExactlyInAnyOrder(expectedProfiles.split(","));
            assertThat(context instanceof WebApplicationContext).isEqualTo(web);
        }
    }

    @ParameterizedTest
    @CsvSource({ "CoreApp,buildagent,Redis,The core WAR cannot run", "CoreApp,aiworker,Redis,The core WAR cannot run",
            "buildagent.BuildAgentApplication,core,Redis,The dedicated build agent cannot run",
            "buildagent.BuildAgentApplication,aiworker,Redis,The dedicated build agent cannot run",
            "buildagent.BuildAgentApplication,prod,Local,A standalone build agent requires the Redis data provider",
            "aiworker.AiWorkerApplication,prod,Redis,The AI Worker executable requires the aiworker profile",
            "aiworker.AiWorkerApplication,'prod,aiworker',Local,An AI Worker-only node requires the Redis data provider" })
    void rejectsIncompatibleRolesAndProviders(String launcher, String profiles, String provider, String expectedMessage) {
        assertThatThrownBy(() -> launch(launcher, profiles, provider)).isInstanceOf(RuntimeException.class).hasMessageContaining(expectedMessage);
    }

    private static void launch(String launcher, String profiles, String provider) throws Exception {
        URL roleClasses = Path.of(System.getProperty("artemis.architecture.roleClasses")).toUri().toURL();
        URL mainClasses = ArtemisApp.class.getProtectionDomain().getCodeSource().getLocation();
        // CoreApp calls a package-private helper on ArtemisApp. Load the two together without putting
        // dedicated applications on the classpath scanned by universal Spring integration tests.
        try (var parent = new FilteredClassLoader(ArtemisApp.class); var loader = new URLClassLoader(new URL[] { roleClasses, mainClasses }, parent)) {
            var main = loader.loadClass(ArtemisApp.class.getPackageName() + "." + launcher).getMethod("main", String[].class);
            String[] args = { "--spring.profiles.active=" + profiles, "--artemis.distributed-data.provider=" + provider, "--spring.config.name=launcher-test",
                    "--spring.main.banner-mode=off" };
            SpringApplication.withHook(DedicatedRoleLauncherTest::stopBeforeRefresh, () -> ReflectionUtils.invokeMethod(main, null, (Object) args));
        }
    }

    private static SpringApplicationRunListener stopBeforeRefresh(SpringApplication app) {
        // Embedded launches share the suite's Logback context and its live appenders.
        app.setListeners(app.getListeners().stream().filter(listener -> !(listener instanceof LoggingApplicationListener)).toList());
        return new SpringApplicationRunListener() {

            @Override
            public void contextPrepared(ConfigurableApplicationContext context) {
                // Role validation has completed. Stop before building beans or connecting to a database or Redis.
                throw new SpringApplication.AbandonedRunException(context);
            }
        };
    }
}

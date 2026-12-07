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
import org.springframework.mock.web.MockServletContext;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.WebApplicationInitializer;
import org.springframework.web.context.WebApplicationContext;

import de.tum.cit.aet.artemis.ArtemisApp;

@Isolated("SpringApplication initializes JVM-wide state")
@EnabledIfSystemProperty(named = "artemis.architecture.roleClasses", matches = ".+")
class DedicatedRoleLauncherTest {

    private enum EntryPoint {
        MAIN, SERVLET
    }

    @ParameterizedTest
    @CsvSource({ "CoreApp,prod,'prod,core',true,MAIN", "CoreApp,prod,'prod,core',true,SERVLET", "buildagent.BuildAgentApplication,prod,'prod,buildagent',true,MAIN",
            "aiworker.AiWorkerApplication,'prod,aiworker','prod,aiworker',false,MAIN", "ArtemisApp,'prod,core,buildagent','prod,core,buildagent',true,MAIN",
            "core.ApplicationWebXml,'prod,core,buildagent','prod,core,buildagent',true,SERVLET" })
    void preparesExpectedProfilesAndWebContext(String launcher, String profiles, String expectedProfiles, boolean web, EntryPoint entryPoint) {
        var prepared = catchThrowableOfType(SpringApplication.AbandonedRunException.class, () -> launch(launcher, profiles, "Redis", entryPoint));
        assertThat(prepared).isNotNull();
        try (var context = prepared.getApplicationContext()) {
            assertThat(context.getEnvironment().getActiveProfiles()).containsExactlyInAnyOrder(expectedProfiles.split(","));
            assertThat(context instanceof WebApplicationContext).isEqualTo(web);
        }
    }

    @ParameterizedTest
    @CsvSource({ "CoreApp,buildagent,Redis,The core WAR cannot run,MAIN", "CoreApp,aiworker,Redis,The core WAR cannot run,MAIN",
            "CoreApp,buildagent,Redis,The core WAR cannot run,SERVLET", "CoreApp,aiworker,Redis,The core WAR cannot run,SERVLET",
            "buildagent.BuildAgentApplication,core,Redis,The dedicated build agent cannot run,MAIN",
            "buildagent.BuildAgentApplication,aiworker,Redis,The dedicated build agent cannot run,MAIN",
            "buildagent.BuildAgentApplication,prod,Local,A standalone build agent requires the Redis data provider,MAIN",
            "aiworker.AiWorkerApplication,prod,Redis,The AI Worker executable requires the aiworker profile,MAIN",
            "aiworker.AiWorkerApplication,'prod,aiworker',Local,An AI Worker-only node requires the Redis data provider,MAIN" })
    void rejectsIncompatibleRolesAndProviders(String launcher, String profiles, String provider, String expectedMessage, EntryPoint entryPoint) {
        assertThatThrownBy(() -> launch(launcher, profiles, provider, entryPoint)).isInstanceOf(RuntimeException.class).hasMessageContaining(expectedMessage);
    }

    private static void launch(String launcher, String profiles, String provider, EntryPoint entryPoint) throws Exception {
        URL roleClasses = Path.of(System.getProperty("artemis.architecture.roleClasses")).toUri().toURL();
        URL mainClasses = ArtemisApp.class.getProtectionDomain().getCodeSource().getLocation();
        // CoreApp calls a package-private helper on ArtemisApp. Load the two together without putting
        // dedicated applications on the classpath scanned by universal Spring integration tests.
        try (var parent = new FilteredClassLoader(ArtemisApp.class); var loader = new URLClassLoader(new URL[] { roleClasses, mainClasses }, parent)) {
            var launcherClass = loader.loadClass(ArtemisApp.class.getPackageName() + "." + launcher);
            if (entryPoint == EntryPoint.SERVLET) {
                var servletContext = new MockServletContext();
                servletContext.addInitParameter("spring.profiles.active", profiles);
                servletContext.addInitParameter("artemis.distributed-data.provider", provider);
                servletContext.addInitParameter("spring.config.name", "launcher-test");
                servletContext.addInitParameter("spring.main.banner-mode", "off");
                var initializer = launcherClass.asSubclass(WebApplicationInitializer.class).getConstructor().newInstance();
                SpringApplication.withHook(DedicatedRoleLauncherTest::stopBeforeRefresh, () -> {
                    initializer.onStartup(servletContext);
                    return null;
                });
                return;
            }
            var main = launcherClass.getMethod("main", String[].class);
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

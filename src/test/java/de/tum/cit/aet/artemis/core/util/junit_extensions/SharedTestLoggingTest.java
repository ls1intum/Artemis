package de.tum.cit.aet.artemis.core.util.junit_extensions;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class SharedTestLoggingTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class EmptyConfiguration {
    }

    /**
     * Many tests check log messages while other tests of the same JVM start and close Spring applications. The second start matters here: closing the first application
     * would make Spring Boot configure the logging again, which removes the appenders of all tests.
     */
    @Test
    void springApplicationsKeepTheAppendersOfOtherTests() {
        var logger = (Logger) LoggerFactory.getLogger(SharedTestLoggingTest.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            for (int i = 1; i <= 2; i++) {
                var application = new SpringApplicationBuilder(EmptyConfiguration.class).web(WebApplicationType.NONE);
                try (var context = application.run("--spring.profiles.active=test", "--spring.config.name=shared-test-logging", "--spring.main.banner-mode=off")) {
                    logger.warn("application {} active: {}", i, context.isActive());
                }
            }
        }
        finally {
            logger.detachAppender(appender);
        }
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly("application 1 active: true", "application 2 active: true");
    }
}

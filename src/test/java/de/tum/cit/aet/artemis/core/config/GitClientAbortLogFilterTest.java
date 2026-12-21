package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.apache.catalina.connector.ClientAbortException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class GitClientAbortLogFilterTest {

    private static final String SERVLET_CONTEXT_LOGGER = "org.apache.catalina.core.ContainerBase.[Tomcat].[localhost].[/]";

    private static final String UPLOAD_PACK_ERROR = "Internal error during upload-pack from /mnt/storage/localvc/PROJECT/project-student.git";

    private static final String RECEIVE_PACK_ERROR = "Internal error during receive-pack to /mnt/storage/localvc/PROJECT/project-student.git";

    private final LoggerContext context = new LoggerContext();

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void setUp() {
        var filter = new GitClientAbortLogFilter();
        filter.setContext(context);
        filter.start();
        context.addTurboFilter(filter);
        appender.setContext(context);
        appender.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
    }

    private Logger servletContextLogger() {
        return context.getLogger(SERVLET_CONTEXT_LOGGER);
    }

    @ParameterizedTest
    @ValueSource(strings = { UPLOAD_PACK_ERROR, RECEIVE_PACK_ERROR })
    void suppressesTheErrorOfATransferThatTheClientAborted(String message) {
        servletContextLogger().error(message, new ClientAbortException(new IOException("Broken pipe")));

        assertThat(appender.list).isEmpty();
    }

    @Test
    void suppressesAnAbortThatIsTheCauseOfTheError() {
        servletContextLogger().error(UPLOAD_PACK_ERROR, new IOException("Transfer failed", new ClientAbortException(new IOException("Broken pipe"))));

        assertThat(appender.list).isEmpty();
    }

    @Test
    void keepsTheErrorOfATransferThatFailedOnTheServer() {
        servletContextLogger().error(RECEIVE_PACK_ERROR, new MissingObjectException(ObjectId.zeroId(), "delta base"));

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getLevel()).isEqualTo(Level.ERROR);
    }

    @Test
    void keepsAnAbortThatTheServletContextDoesNotReportForATransfer() {
        servletContextLogger().error("Another error of the context", new ClientAbortException(new IOException("Broken pipe")));

        assertThat(appender.list).hasSize(1);
    }

    @Test
    void keepsTheSameErrorOfAnotherLogger() {
        context.getLogger("de.tum.cit.aet.artemis.SomeService").error(UPLOAD_PACK_ERROR, new ClientAbortException(new IOException("Broken pipe")));

        assertThat(appender.list).hasSize(1);
    }

    @Test
    void keepsAnErrorWithoutException() {
        servletContextLogger().error(UPLOAD_PACK_ERROR);

        assertThat(appender.list).hasSize(1);
    }

    @Test
    void isRegisteredInTheLogbackConfiguration() throws IOException {
        try (var configuration = getClass().getResourceAsStream("/logback-spring.xml")) {
            assertThat(configuration).isNotNull();
            assertThat(new String(configuration.readAllBytes(), StandardCharsets.UTF_8)).contains("<turboFilter class=\"" + GitClientAbortLogFilter.class.getName() + "\"");
        }
    }
}

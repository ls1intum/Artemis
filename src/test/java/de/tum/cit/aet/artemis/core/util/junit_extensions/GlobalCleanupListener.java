package de.tum.cit.aet.artemis.core.util.junit_extensions;

import java.nio.file.Path;
import java.util.List;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.slf4j.bridge.SLF4JBridgeHandler;
import org.springframework.boot.logging.LoggingSystem;

import de.tum.cit.aet.artemis.core.util.RepeatedQueryReport;
import de.tum.cit.aet.artemis.core.util.junit_parallel_logging.ParallelConsoleAppender;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;

/**
 * GlobalCleanupListener performs setup that has to happen exactly once before all server integration tests, and a single
 * cleanup operation of local server-integration-test directories after all server integration tests have completed.
 *
 * <p>
 * This listener registers with the JUnit Platform Launcher to receive callbacks in {@link #testPlanExecutionStarted(TestPlan)} and
 * in {@link #testPlanExecutionFinished(TestPlan)}, i.e. before and after the entire test plan has
 * executed. Unlike JUnit Jupiter {@link org.junit.jupiter.api.BeforeAll} / {@link org.junit.jupiter.api.AfterAll} methods and
 * {@link org.junit.jupiter.api.extension.AfterAllCallback} extensions, which are scoped
 * per test container and may run multiple times (once per class), this listener ensures
 * the logic is executed exactly once per test run, while the JVM is still single-threaded. Running it once per class caused issues with parallel test execution,
 * both for the cleanup and for the JGit {@link JGitSystemReaderInitializer configuration}.
 *
 * <p>
 * If you want to keep the directory for debugging purposes, comment out {@link #testPlanExecutionFinished(TestPlan)}. Do not remove the listener from
 * {@code src/test/resources/META-INF/services/org.junit.platform.launcher.TestExecutionListener}, because the logging and JGit setup would be lost as well.
 */
public class GlobalCleanupListener implements TestExecutionListener {

    @Override
    public void testPlanExecutionStarted(TestPlan testPlan) {
        // Spring Boot configures the logging of the whole JVM when an application starts, and again after one was closed. That drops log events and removes the appenders of
        // tests that run at the same time and check log messages. The tests therefore only use logback.xml, which Logback reads itself.
        System.setProperty(LoggingSystem.SYSTEM_PROPERTY, LoggingSystem.NONE);
        // Spring Boot would also do this: libraries that use java.util.logging, such as Liquibase and Tomcat, log to Logback as well instead of directly to the console.
        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();
        // Must happen here and not in a @BeforeAll: installing a JGit SystemReader resets JGit's static platform detection caches,
        // which makes git operations of already running test classes fail. See JGitSystemReaderInitializer.
        JGitSystemReaderInitializer.configureOnce();
        SharedTestResources.prepareInBackground(testPlan);
        CpuUsageMonitor.start();
    }

    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        TestBucketTiming.recordExecutionStarted(testIdentifier);
    }

    @Override
    public void executionFinished(TestIdentifier testIdentifier, TestExecutionResult testExecutionResult) {
        TestBucketTiming.recordExecutionFinished(testIdentifier);
    }

    @Override
    public void executionSkipped(TestIdentifier testIdentifier, String reason) {
        TestBucketTiming.recordExecutionSkipped(testIdentifier);
    }

    @Override
    public void testPlanExecutionFinished(TestPlan testPlan) {
        TestBucketTiming.printSummary();
        ParallelConsoleAppender.printToConsole(RepeatedQueryReport.RUN.finish());
        RepositoryExportTestUtil.safeDeleteDirectory(Path.of("local", "server-integration-test"));
        RepositoryExportTestUtil.safeDeleteDirectory(Path.of("local", "server-integration-test-independent-batch"));
        // The failed build logs of the remaining contexts. Their roots are not removed here, but this store has to be, because it is keyed by submission id and those restart
        // with every run: a file left behind by one run is what the next run reads for an unrelated submission that happens to get the same id.
        for (String root : List.of("server-integration-test-batch", "server-integration-test-template", "server-integration-test-localci",
                "server-integration-test-localci-batch")) {
            RepositoryExportTestUtil.safeDeleteDirectory(Path.of("local", root, "failed-build-logs"));
        }
    }
}

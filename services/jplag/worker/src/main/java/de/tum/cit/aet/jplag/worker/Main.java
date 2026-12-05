package de.tum.cit.aet.jplag.worker;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.jplag.JplagBroker;
import de.tum.cit.aet.jplag.WorkerWorkspace;

public final class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        var environment = System.getenv();
        var timeout = Duration.ofSeconds(Long.parseLong(environment.getOrDefault("JPLAG_TIMEOUT_SECONDS", "3600")));
        String configuredWorkspace = environment.get("JPLAG_WORK_DIR");
        try (var workspace = WorkerWorkspace.open(configuredWorkspace == null ? null : Path.of(configuredWorkspace));
                var broker = new JplagBroker(environment.getOrDefault("JPLAG_BROKER_URL", "tcp://localhost:61616"), environment.getOrDefault("JPLAG_BROKER_USERNAME", "guest"),
                environment.getOrDefault("JPLAG_BROKER_PASSWORD", "guest"), timeout, workspace.directory()); var analysis = new IsolatedAnalysis(System.getProperty("java.class.path"))) {
            var consumer = Thread.currentThread();
            var stopping = new AtomicBoolean();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                stopping.set(true);
                consumer.interrupt();
                analysis.close();
                broker.close();
                try {
                    // Give the consumer time to remove the extracted submissions after releasing the broker transaction.
                    consumer.join(Duration.ofSeconds(10));
                }
                catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }, "jplag-worker-shutdown"));

            while (!stopping.get() && !consumer.isInterrupted()) {
                try {
                    broker.consume(analysis::execute);
                }
                catch (IOException exception) {
                    if (stopping.get() || consumer.isInterrupted()) {
                        break;
                    }
                    log.warn("JPlag broker connection failed. Reconnecting in five seconds.", exception);
                    Thread.sleep(Duration.ofSeconds(5));
                }
            }
        }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}

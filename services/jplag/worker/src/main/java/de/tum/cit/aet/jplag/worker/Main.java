package de.tum.cit.aet.jplag.worker;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.jplag.EngineProcess;
import de.tum.cit.aet.jplag.JplagQueue;
import de.tum.cit.aet.jplag.WorkerWorkspace;

public final class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        var environment = System.getenv();
        var timeout = Duration.ofSeconds(Long.parseLong(environment.getOrDefault("JPLAG_TIMEOUT_SECONDS", "3600")));
        String configuredWorkspace = environment.get("JPLAG_WORK_DIR");
        // The child has a different working directory. Resolve paths relative to the launcher's working directory now.
        String classPath = Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator))).map(Path::of).map(Path::toAbsolutePath)
                .map(Path::toString).collect(Collectors.joining(File.pathSeparator));
        RedissonClient redis = Redisson.create(storeConfiguration(environment));
        // Leave room for this process and both JVMs' non-heap memory under the container memory limit.
        try (var workspace = WorkerWorkspace.open(configuredWorkspace == null ? null : Path.of(configuredWorkspace));
                var queue = new JplagQueue(redis, timeout, workspace.directory(), Duration.ofSeconds(30));
                var analysis = new EngineProcess(classPath, List.of("-Xms32m", "-XX:MaxRAMPercentage=55"))) {
            var consumer = Thread.currentThread();
            var stopping = new AtomicBoolean();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                stopping.set(true);
                queue.close();
                consumer.interrupt();
                analysis.close();
                try {
                    // Give the consumer time to remove the extracted submissions. The unfinished job stays claimable by another worker.
                    consumer.join(Duration.ofSeconds(10));
                }
                catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }, "jplag-worker-shutdown"));

            log.info("JPlag worker started");
            while (!stopping.get() && !consumer.isInterrupted()) {
                try {
                    queue.consume(analysis::execute);
                }
                catch (IOException exception) {
                    if (stopping.get() || consumer.isInterrupted()) {
                        break;
                    }
                    log.warn("JPlag job failed or the store is unavailable. Resuming in five seconds.", exception);
                    Thread.sleep(Duration.ofSeconds(5));
                }
            }
        }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        finally {
            redis.shutdown();
        }
    }

    /** A single Redis or Valkey endpoint from the environment, or any topology Redisson supports from a configuration file. */
    static Config storeConfiguration(Map<String, String> environment) throws IOException {
        String file = environment.get("JPLAG_REDISSON_CONFIG");
        if (file != null && !file.isBlank()) {
            return Config.fromYAML(new File(file));
        }
        var config = new Config();
        // Artemis counts connections whose name starts with "artemis" as cores and build agents. A worker is neither.
        config.useSingleServer().setAddress(environment.getOrDefault("JPLAG_REDIS_URL", "redis://localhost:6379")).setClientName("jplag-worker")
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(4).setSubscriptionConnectionMinimumIdleSize(0).setSubscriptionConnectionPoolSize(1);
        String username = environment.get("JPLAG_REDIS_USERNAME");
        String password = environment.get("JPLAG_REDIS_PASSWORD");
        if (username != null && !username.isBlank()) {
            config.setUsername(username);
        }
        if (password != null && !password.isBlank()) {
            config.setPassword(password);
        }
        return config;
    }
}

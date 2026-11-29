package de.tum.cit.aet.artemis.plagiarism;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Primary;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.JobOptions;
import de.tum.cit.aet.jplag.JplagBroker;

/** Integration tests run the actual analysis in a separate JVM without starting a queue for each Spring test context. */
@TestConfiguration(proxyBeanMethods = false)
@Conditional(PlagiarismEnabled.class)
public class ForkedJPlagTestConfiguration {

    @Bean
    @Primary
    JplagBroker forkedTestBroker(JsonMapper mapper) throws IOException {
        JplagBroker broker = mock();
        doAnswer(invocation -> {
            JobOptions options = invocation.getArgument(0);
            Path sources = invocation.<Path>getArgument(1).toAbsolutePath();
            Path output = invocation.<Path>getArgument(2).toAbsolutePath();
            Path optionsFile = sources.resolveSibling("options.json");
            mapper.writeValue(optionsFile.toFile(), options);
            Path log = sources.resolveSibling("worker.log");
            var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx256m", "-Djava.io.tmpdir=" + sources.getParent(), "-cp",
                    System.getProperty("jplag.worker.test.classpath"), "de.tum.cit.aet.jplag.worker.WorkerAnalysis", optionsFile.toString(), sources.toString(), output.toString())
                    .directory(sources.getParent().toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                if (!process.waitFor(90, TimeUnit.SECONDS)) {
                    throw new IOException("Timed out waiting for the test worker");
                }
                if (process.exitValue() == 2) {
                    throw new AnalysisRejectedException(Files.readString(sources.resolveSibling("rejection.txt")));
                }
                if (process.exitValue() != 0) {
                    throw new IOException("JPlag worker failed: " + Files.readString(log));
                }
            }
            finally {
                if (process.isAlive()) {
                    process.destroyForcibly().onExit().join();
                }
            }
            return null;
        }).when(broker).submit(any(), any(), any());
        return broker;
    }
}

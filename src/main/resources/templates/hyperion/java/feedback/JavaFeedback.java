import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathRoots;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.tools.ToolProvider;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamWriter;

import org.aspectj.bridge.MessageHandler;
import org.aspectj.tools.ajc.Main;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

// Java 25 source launched inside the sandbox, once per assignment. Only the worker's advisory checks use it.
class JavaFeedback {

    private static final Path WORKSPACE = Path.of("/workspace");
    private static final Path TEST_ROOT = WORKSPACE.resolve("tests/test");
    private static final Path MAIN = Path.of("build/classes/java/main");
    private static final Path TEST = Path.of("build/classes/java/test");

    public static void main(String[] args) throws Exception {
        var requests = new BufferedReader(new InputStreamReader(System.in));
        System.setIn(InputStream.nullInputStream());
        var compiler = ToolProvider.getSystemJavaCompiler();
        var report = Path.of("results.xml");
        // Start javac and AspectJ while the agent is writing the specification. No tests run here.
        var warmup = Files.createTempDirectory("compiler");
        var sample = Files.writeString(warmup.resolve("Warmup.java"), "class Warmup {}");
        compile(compiler, warmup, MAIN);
        Files.delete(sample);
        Files.delete(warmup);
        LauncherFactory.create();
        String change;
        while ((change = requests.readLine()) != null) {
            int result = 2;
            try {
                boolean compiled = change.equals("tests") || compile(compiler, WORKSPACE.resolve(args[0]).resolve("src"), MAIN);
                if (compiled && compile(compiler, TEST_ROOT, TEST)) {
                    // Match the source isolation of the behavioral Gradle lane. The worker restores its captured inputs.
                    try (var files = Files.walk(WORKSPACE)) {
                        for (var file : files.filter(JavaFeedback::javaSource).toList()) {
                            Files.delete(file);
                        }
                    }
                    result = test(report);
                }
            }
            catch (Exception | LinkageError failure) {
                failure.printStackTrace();
            }
            Files.writeString(Path.of("responses"), result + "\n", StandardOpenOption.WRITE);
        }
    }

    private static boolean javaSource(Path path) {
        return path.toString().endsWith(".java") && Files.isRegularFile(path);
    }

    private static boolean compile(javax.tools.JavaCompiler compiler, Path source, Path output) throws Exception {
        var raw = Path.of("raw");
        for (var directory : List.of(raw, output)) {
            Files.createDirectories(directory);
            try (var files = Files.walk(directory)) {
                for (var file : files.sorted(Comparator.reverseOrder()).filter(p -> !p.equals(directory)).toList()) {
                    Files.delete(file);
                }
            }
        }
        if (!Files.isDirectory(source)) {
            return output.equals(MAIN);
        }
        String path = output.equals(MAIN) ? System.getProperty("main.path") : System.getProperty("test.path") + ":" + MAIN;
        try (var files = compiler.getStandardFileManager(null, Locale.ROOT, null); var tree = Files.walk(source)) {
            var sources = tree.filter(JavaFeedback::javaSource).toList();
            if (sources.isEmpty()) {
                return output.equals(MAIN);
            }
            var options = List.of("-proc:none", "-cp", path, "-d", raw.toString());
            if (!compiler.getTask(null, files, null, options, null, files.getJavaFileObjectsFromPaths(sources)).call()) {
                return false;
            }
        }
        var messages = new MessageHandler();
        new Main().run(new String[] { "-inpath", raw.toString(), "-d", output.toString(), "-classpath", path, "-aspectpath", System.getProperty("aspect"),
                "-Xlint:ignore", "-25" }, messages);
        for (var error : messages.getErrors()) {
            System.err.println(error);
        }
        return messages.getErrors().length == 0;
    }

    private static int test(Path report) throws Exception {
        var thread = Thread.currentThread();
        var parent = thread.getContextClassLoader();
        // Keep the compiler, weaver and JUnit hot. Each run loads its own classes, including nested types and static fields.
        try (var loader = new URLClassLoader(new URL[] { MAIN.toUri().toURL(), TEST.toUri().toURL(), TEST_ROOT.toUri().toURL() }, parent);
                var stream = Files.newOutputStream(report)) {
            thread.setContextClassLoader(loader);
            var request = LauncherDiscoveryRequestBuilder.request().selectors(selectClasspathRoots(Set.of(TEST.toAbsolutePath()))).build();
            var xml = XMLOutputFactory.newFactory().createXMLStreamWriter(stream);
            xml.writeStartElement("testsuite");
            var listener = new Report(xml);
            LauncherFactory.create().execute(request, listener);
            xml.writeEndElement();
            xml.close();
            return listener.status;
        }
        finally {
            thread.setContextClassLoader(parent);
        }
    }

    private static final class Report implements TestExecutionListener {

        private final XMLStreamWriter xml;
        private int status;

        Report(XMLStreamWriter xml) {
            this.xml = xml;
        }

        @Override
        public void executionFinished(TestIdentifier id, TestExecutionResult result) {
            if (!id.isTest()) {
                if (result.getStatus() == TestExecutionResult.Status.FAILED) {
                    result.getThrowable().ifPresent(Throwable::printStackTrace);
                    status = 2;
                }
                return;
            }
            if (result.getStatus() == TestExecutionResult.Status.ABORTED) {
                return;
            }
            try {
                xml.writeStartElement("testcase");
                xml.writeAttribute("name", id.getDisplayName());
                if (result.getStatus() == TestExecutionResult.Status.FAILED) {
                    status = Math.max(status, 1);
                    xml.writeEmptyElement("failure");
                    xml.writeAttribute("message", result.getThrowable().map(Throwable::toString).orElse("Test failed"));
                }
                xml.writeEndElement();
            }
            catch (javax.xml.stream.XMLStreamException failure) {
                status = 2;
            }
        }
    }
}

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathRoots;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;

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
        // A blocked test must release the sandbox's CPU and memory before the next build.
        var watchdog = new Timer("feedback-deadline", true);
        String change;
        while ((change = requests.readLine()) != null) {
            var deadline = new TimerTask() {
                @Override
                public void run() {
                    Runtime.getRuntime().halt(3);
                }
            };
            watchdog.schedule(deadline, 90_000);
            int result = 2;
            try {
                boolean compiled = change.equals("tests") || compile(compiler, WORKSPACE.resolve(args[0]).resolve("src"), MAIN);
                var tests = Files.isDirectory(Path.of("lane")) ? Path.of("lane/test") : TEST_ROOT;
                var roots = compiled && change.startsWith("batch-") ? compileProbes(compiler, tests, Integer.parseInt(change.substring(6))) : List.of(TEST);
                if (compiled && !roots.isEmpty() && compile(compiler, tests, TEST)) {
                    if (tests.startsWith("lane")) {
                        try (var files = Files.walk(tests)) {
                            for (var file : files.filter(JavaFeedback::javaSource).toList()) {
                                Files.delete(file);
                            }
                        }
                    }
                    // Match the source isolation of the behavioral Gradle lane. The worker restores its captured inputs.
                    try (var files = Files.walk(WORKSPACE)) {
                        for (var file : files.filter(JavaFeedback::javaSource).toList()) {
                            Files.delete(file);
                        }
                    }
                    result = test(report, roots, tests);
                }
            }
            catch (Exception | LinkageError failure) {
                failure.printStackTrace();
            }
            finally {
                deadline.cancel();
            }
            Files.writeString(Path.of("responses"), result + "\n", StandardOpenOption.WRITE);
        }
    }

    // Compile the assignment and original suite once. Each proposed test still gets its own imports, bytecode and static state.
    private static List<Path> compileProbes(javax.tools.JavaCompiler compiler, Path tests, int count) throws Exception {
        Path first;
        try (var files = Files.walk(tests)) {
            first = files.filter(p -> p.endsWith("HyperionContractWitnessProbeTest.java")).findFirst().orElseThrow();
        }
        List<Path> roots = new ArrayList<>();
        Path source = Files.createTempDirectory("witness");
        Path file = source.resolve(first.getFileName());
        for (int i = 0; i < count; i++) {
            Path input = i == 0 ? first : Path.of(first + "." + i);
            Files.move(input, file);
            Path output = Path.of("build/classes/java/witness-" + i);
            if (compile(compiler, source, output)) {
                roots.add(output);
            }
            Files.delete(file);
        }
        Files.delete(source);
        return roots;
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

    private static int test(Path report, List<Path> roots, Path resources) throws Exception {
        var thread = Thread.currentThread();
        var parent = thread.getContextClassLoader();
        try (var stream = Files.newOutputStream(report)) {
            var xml = XMLOutputFactory.newFactory().createXMLStreamWriter(stream);
            xml.writeStartElement("testsuite");
            var listener = new Report(xml);
            for (var root : roots) {
                List<Path> installed = new ArrayList<>();
                try (var loader = testLoader(parent, resources.toUri().toURL())) {
                    thread.setContextClassLoader(loader);
                    var request = LauncherDiscoveryRequestBuilder.request();
                    if (root.equals(TEST)) {
                        request.selectors(selectClasspathRoots(Set.of(TEST.toAbsolutePath())));
                    }
                    else {
                        // Ares verifies class files in Gradle's test output. Expose one proposal there at a time.
                        try (var files = Files.walk(root)) {
                            for (var file : files.filter(Files::isRegularFile).toList()) {
                                Path destination = TEST.resolve(root.relativize(file));
                                Files.createDirectories(destination.getParent());
                                installed.add(Files.move(file, destination));
                            }
                        }
                        var probe = installed.stream().filter(file -> file.endsWith("HyperionContractWitnessProbeTest.class")).findFirst().orElseThrow();
                        request.selectors(selectClass(TEST.relativize(probe).toString().replace('/', '.').replace(".class", "")));
                    }
                    LauncherFactory.create().execute(request.build(), listener);
                }
                finally {
                    thread.setContextClassLoader(parent);
                    for (var file : installed) {
                        Files.delete(file);
                    }
                }
            }
            xml.writeEndElement();
            xml.close();
            return listener.status;
        }
        finally {
            thread.setContextClassLoader(parent);
        }
    }

    private static URLClassLoader testLoader(ClassLoader parent, URL resources) throws Exception {
        URL main = MAIN.toUri().toURL();
        URL tests = TEST.toUri().toURL();
        // These Ares helpers use Class.forName with their defining loader, including in ordinary behavioral tests.
        // Load them alongside the assignment while keeping the JUnit extensions and policy enforcement shared.
        URL ares = de.tum.cit.ase.ares.api.structural.StructuralTestProvider.class.getProtectionDomain().getCodeSource().getLocation();
        return new URLClassLoader(new URL[] { ares, main, tests, resources }, parent) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                // ReflectionTestUtils and its package-private accessor must belong to the same runtime package.
                boolean loadsAssignment = name.startsWith("de.tum.cit.ase.ares.api.structural.")
                        || name.equals("de.tum.cit.ase.ares.api.util.ReflectionTestUtils") || name.equals("de.tum.cit.ase.ares.api.util.ClassMemberAccessor");
                if (loadsAssignment && findLoadedClass(name) == null) {
                    return findClass(name);
                }
                return super.loadClass(name, resolve);
            }
        };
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

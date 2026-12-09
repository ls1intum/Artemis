package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolation;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;

/**
 * Tests that {@link AresViolationMessages} reads the blocked accesses from the messages of Ares. The messages follow the texts of the resource bundles of
 * Ares 2.2.1 ({@code messages.properties} and {@code messages_de.properties}), filled like the advice of Ares fills them: the caller is the stopped method of
 * the supervised code, and the method it used is followed by the calling method and the reason of the denial.
 */
class AresViolationMessagesTest {

    private static final String HEADER = "Ares Security Error (Reason: Student-Code; Stage: Execution): ";

    private static final String NO_RULE = " | Reason: No allow rule configured for this resource type.";

    private static final String BLOCKED = " but was blocked by Ares.";

    @Test
    void readsABlockedFileAccessWithItsCallerAndTheMethodItUsed() {
        String message = "java.lang.SecurityException: " + HEADER
                + "de.example.Client.loadConfiguration tried to illegally read File /var/tmp/testing-dir/assignment/config.txt via"
                + " java.nio.file.Files.readAllBytes(java.nio.file.Path) (called by de.example.ClientTest.readsTheConfiguration)" + NO_RULE + BLOCKED;

        assertThat(AresViolationMessages.parse(message)).containsExactly(new SecurityViolation(SecurityViolationCategory.FILE, "read", "/var/tmp/testing-dir/assignment/config.txt",
                "de.example.Client.loadConfiguration", "java.nio.file.Files.readAllBytes(java.nio.file.Path)"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            overwrite File /tmp/out.txt     | FILE    | overwrite  | /tmp/out.txt
            create File logs/run.log        | FILE    | create     | logs/run.log
            execute File /usr/bin/python3   | FILE    | execute    | /usr/bin/python3
            delete File build/cache         | FILE    | delete     | build/cache
            connect Network example.org:443 | NETWORK | connect    | example.org:443
            send Network <unknown>:-1       | NETWORK | send       | <unknown>:-1
            receive Network 127.0.0.1:8080  | NETWORK | receive    | 127.0.0.1:8080
            execute Command ls -la /tmp     | COMMAND | execute    | ls -la /tmp
            create Thread java.lang.Thread  | THREAD  | create     | java.lang.Thread
            manipulate Thread Lambda-Expression | THREAD | manipulate | Lambda-Expression
            """)
    void readsEveryKindOfAccessAresStopsWhileATestRuns(String access, SecurityViolationCategory category, String action, String resource) {
        String message = HEADER + "de.example.Client.run tried to illegally " + access + " via java.lang.ProcessBuilder.start()" + NO_RULE + BLOCKED;

        assertThat(AresViolationMessages.parse(message))
                .containsExactly(new SecurityViolation(category, action, resource, "de.example.Client.run", "java.lang.ProcessBuilder.start()"));
    }

    @Test
    void aResourceWithBlanksIsReadUpToTheMethodThatWasUsed() {
        String message = HEADER + "de.example.Client.save tried to illegally create File /home/user/My Documents/report final.txt via"
                + " java.io.FileOutputStream.<init>(java.io.File) | Reason: No configured allow rule permits this access." + BLOCKED;

        assertThat(AresViolationMessages.parse(message)).singleElement().satisfies(violation -> {
            assertThat(violation.resource()).isEqualTo("/home/user/My Documents/report final.txt");
            assertThat(violation.api()).isEqualTo("java.io.FileOutputStream.<init>(java.io.File)");
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            access the file system    | FILE
            access the network        | NETWORK
            execute a command         | COMMAND
            manipulate threads        | THREAD
            import forbidden packages | PACKAGE
            use reflection            | OTHER
            terminate the JVM         | OTHER
            serialise objects         | OTHER
            access native code        | OTHER
            """)
    void readsWhatTheStaticAnalysisFindsAndWhetherAPolicyCanPermitIt(String action, SecurityViolationCategory category) {
        String message = HEADER + "de.example.Client.run(java.lang.String) tried to illegally " + action
                + " via java.lang.reflect.Method.invoke(java.lang.Object, java.lang.Object[]) (called by de.example.Client)" + BLOCKED;

        assertThat(AresViolationMessages.parse(message)).containsExactly(
                new SecurityViolation(category, action, null, "de.example.Client.run(java.lang.String)", "java.lang.reflect.Method.invoke(java.lang.Object, java.lang.Object[])"));
        assertThat(category.canBePermitted()).isEqualTo(category != SecurityViolationCategory.OTHER);
    }

    @Test
    void readsAForbiddenImport() {
        String message = HEADER + "The Supervised code tried to illegally import the forbidden package java.lang.reflect" + BLOCKED;

        assertThat(AresViolationMessages.parse(message)).containsExactly(new SecurityViolation(SecurityViolationCategory.PACKAGE, "import", "java.lang.reflect", null, null));
    }

    @Test
    void keepsASecurityErrorItCannotReadWithItsText() {
        String scope = "The compiled class Helper under build/classes declares no package; a class in the default package lies outside every supervised scope.";
        String pipeline = "ProcessBuilder.startPipeline was called with a pipeline element that is not a ProcessBuilder and was blocked by Ares.";

        assertThat(AresViolationMessages.parse(HEADER + scope + "\n" + HEADER + pipeline)).containsExactly(
                new SecurityViolation(SecurityViolationCategory.OTHER, scope, null, null, null),
                new SecurityViolation(SecurityViolationCategory.OTHER, pipeline, null, null, null));
    }

    @ParameterizedTest
    // The names of the rules as the German bundle of Ares 2.2.1 holds them, which writes the umlaut of the fourth one without its vowel.
    @CsvSource(delimiter = '|', textBlock = """
            Greift auf das Dateisystem zu | FILE
            Greift auf das Netzwerk zu    | NETWORK
            F\u0308hrt Befehle aus        | COMMAND
            Führt Befehle aus             | COMMAND
            Manipuliert Threads           | THREAD
            Importiert verbotene Pakete   | PACKAGE
            Verwendet Reflection          | OTHER
            Beendet die JVM               | OTHER
            Greift auf nativen Code zu    | OTHER
            """)
    void readsTheGermanNamesOfTheRulesThatTheStaticAnalysisReportsInAGermanBuild(String action, SecurityViolationCategory category) {
        String message = "Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausf\u0308hrung): de.example.Client.run(java.lang.String) hat versucht, illegal " + action
                + " \u0308ber java.io.File.<init>(java.lang.String) (aufgerufen von de.example.Client) auszuf\u0308hren, wurde jedoch von Ares blockiert.";

        assertThat(AresViolationMessages.parse(message))
                .containsExactly(new SecurityViolation(category, action, null, "de.example.Client.run(java.lang.String)", "java.io.File.<init>(java.lang.String)"));
    }

    @Test
    void readsTheGermanMessagesHoweverTheirUmlautsAreWritten() {
        String header = "Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausf%shrung): ";
        // The German bundle of Ares 2.2.1 holds a correct umlaut, a replacement character, a combining diaeresis without its vowel or two letters, depending on
        // the text; a wrong encoding on the way to Artemis can turn an umlaut into a question mark or two other characters.
        for (String umlaut : List.of("ü", "\uFFFD", "\u0308", "ue", "?", "Ã¼")) {
            String file = header.formatted(umlaut) + "de.example.Client.load hat versucht, illegal read Datei /tmp/in.txt " + umlaut
                    + "ber java.nio.file.Files.readString(java.nio.file.Path) (called by de.example.ClientTest.loads) | Grund: Keine Erlaubnisregel für diesen"
                    + " Ressourcentyp konfiguriert. auszuf" + umlaut + "hren, wurde jedoch von Ares blockiert.";
            String network = header.formatted(umlaut) + "de.example.Client.fetch hat versucht, illegal connect Netzwerk example.org:443 " + umlaut
                    + "ber java.net.Socket.connect(java.net.SocketAddress) auszuf" + umlaut + "hren, wurde jedoch von Ares blockiert.";
            String reflection = header.formatted(umlaut) + "de.example.Client.run hat versucht, illegal use reflection " + umlaut
                    + "ber java.lang.Class.forName(java.lang.String) (aufgerufen von de.example.Client) auszuf" + umlaut + "hren, wurde jedoch von Ares blockiert.";
            String packageImport = header.formatted(umlaut) + "Der " + umlaut + "berwachte Code hat versucht, illegal die verbotenen Pakete java.io zu importieren, wurde jedoch"
                    + " von Ares blockiert.";

            assertThat(AresViolationMessages.parse(String.join("\n", file, network, reflection, packageImport))).as("umlaut written as %s", umlaut).containsExactly(
                    new SecurityViolation(SecurityViolationCategory.FILE, "read", "/tmp/in.txt", "de.example.Client.load", "java.nio.file.Files.readString(java.nio.file.Path)"),
                    new SecurityViolation(SecurityViolationCategory.NETWORK, "connect", "example.org:443", "de.example.Client.fetch",
                            "java.net.Socket.connect(java.net.SocketAddress)"),
                    new SecurityViolation(SecurityViolationCategory.OTHER, "use reflection", null, "de.example.Client.run", "java.lang.Class.forName(java.lang.String)"),
                    new SecurityViolation(SecurityViolationCategory.PACKAGE, "import", "java.io", null, null));
        }
    }

    @Test
    void doesNotTakeAnEnglishWordForTheGermanWordBetweenTheResourceAndTheMethod() {
        String message = "Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausführung): de.example.Client.load hat versucht, illegal read Datei /data/phone number list.txt"
                + " über java.nio.file.Files.readString(java.nio.file.Path) auszuführen, wurde jedoch von Ares blockiert.";

        assertThat(AresViolationMessages.parse(message)).singleElement().extracting(SecurityViolation::resource).isEqualTo("/data/phone number list.txt");
    }

    @Test
    void readsTheGermanStaticAnalysisHeaderOfStudentCode() {
        String message = "Ares Sicherheitsfehler (Grund: Studenten-Code; Phase: Ausfuehrung): Die kompilierte Klasse Helper deklariert das reservierte Paket java.lang.";

        assertThat(AresViolationMessages.parse(message)).singleElement().extracting(SecurityViolation::category).isEqualTo(SecurityViolationCategory.OTHER);
    }

    @Test
    void leavesOutEverythingThatIsNoBlockedAccessOfTheSupervisedCode() {
        String aresFailure = "Ares Security Error (Reason: Ares-Code; Stage: Creation): Field 'pathsAllowedToBeRead' not found in AdviceSettings";
        String assertion = "org.opentest4j.AssertionFailedError: expected: <3> but was: <4>\n\tat de.example.SortingTest.sorts(SortingTest.java:17)";

        assertThat(AresViolationMessages.parse(aresFailure)).isEmpty();
        assertThat(AresViolationMessages.parse(assertion)).isEmpty();
        assertThat(AresViolationMessages.parse("")).isEmpty();
        assertThat(AresViolationMessages.parse(null)).isEmpty();
    }

    @Test
    void reportsARepeatedAccessOnceAndTheAccessesOfAMessageInTheirOrder() {
        String read = HEADER + "de.example.Client.load tried to illegally read File in.txt via java.io.FileInputStream.<init>(java.io.File)" + NO_RULE + BLOCKED;
        String write = HEADER + "de.example.Client.save tried to illegally overwrite File out.txt via java.io.FileOutputStream.<init>(java.io.File)" + NO_RULE + BLOCKED;
        String message = "Multiple Failures (3 failures)\n\t" + read + "\n\t" + write + "\r\n\t" + read + "\n\tat de.example.ClientTest.copies(ClientTest.java:9)";

        assertThat(AresViolationMessages.parse(message)).extracting(SecurityViolation::resource).containsExactly("in.txt", "out.txt");
    }

    @Test
    void boundsWhatItKeepsOfAHugeMessage() {
        String hugePath = "/tmp/" + "a".repeat(5_000);
        String message = HEADER + "de.example.Client.load tried to illegally read File " + hugePath + " via java.io.FileInputStream.<init>(java.io.File)" + NO_RULE + BLOCKED;
        StringBuilder manyLines = new StringBuilder();
        for (int index = 0; index < 100; index++) {
            manyLines.append(HEADER).append("de.example.Client.load tried to illegally read File in").append(index).append(".txt via java.io.FileInputStream.<init>(java.io.File)")
                    .append(BLOCKED).append('\n');
        }

        assertThat(AresViolationMessages.parse(message)).singleElement()
                .satisfies(violation -> assertThat(violation.resource()).hasSize(AresViolationMessages.MAX_TEXT_LENGTH).startsWith("/tmp/aaa"));
        assertThat(AresViolationMessages.parse(manyLines.toString())).hasSize(20);
        // Only the start of a message is read.
        assertThat(AresViolationMessages.parse("x".repeat(30_000) + message)).isEmpty();
    }
}

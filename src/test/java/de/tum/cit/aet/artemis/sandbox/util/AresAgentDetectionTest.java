package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;

class AresAgentDetectionTest {

    private static final Path TEMPLATES = Path.of("src", "main", "resources", "templates", "java");

    private static final String MAVEN_TEMPLATE = "test/maven/projectTemplate/pom.xml";

    private static BuildFiles gradle(String content) {
        return new BuildFiles(content, null);
    }

    private static BuildFiles mavenBuild(String content) {
        return new BuildFiles(null, content);
    }

    /** Adds the setting to the configuration of Surefire only, not to the properties of the POM or the configuration of another plugin. */
    private static String inSurefireConfiguration(String pom, String setting) {
        String changed = pom.replaceFirst("(<artifactId>maven-surefire-plugin</artifactId>\\s*+<version>[^<]*+</version>\\s*+<configuration>)",
                "$1" + Matcher.quoteReplacement(setting));
        assertThat(changed).isNotEqualTo(pom);
        return changed;
    }

    /** Adds the XML to the declaration of Surefire, after its configuration, e.g. its executions. */
    private static String inSurefirePlugin(String pom, String xml) {
        int surefire = pom.indexOf("<artifactId>maven-surefire-plugin</artifactId>");
        int end = pom.indexOf("</plugin>", surefire);
        assertThat(surefire).isNotNegative();
        return pom.substring(0, end) + xml + pom.substring(end);
    }

    /** Inserts the XML at the end of the last declaration of Surefire, which is the one the build uses if a managed one comes before it. */
    private static String inAppliedSurefirePlugin(String pom, String xml) {
        int surefire = pom.lastIndexOf("<artifactId>maven-surefire-plugin</artifactId>");
        int end = pom.indexOf("</plugin>", surefire);
        assertThat(surefire).isNotNegative();
        return pom.substring(0, end) + xml + pom.substring(end);
    }

    /** Inserts the XML before the first declaration of Surefire, in the same section. */
    private static String beforeSurefirePlugin(String pom, String xml) {
        int plugin = pom.lastIndexOf("<plugin>", pom.indexOf("<artifactId>maven-surefire-plugin</artifactId>"));
        assertThat(plugin).isNotNegative();
        return pom.substring(0, plugin) + xml + pom.substring(plugin);
    }

    private static String mavenTemplate() throws IOException {
        return Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
    }

    @Test
    void recognizesTheAresAgentOfTheTemplates() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String maven = Files.readString(TEMPLATES.resolve("test/maven/projectTemplate/pom.xml"), StandardCharsets.UTF_8);

        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(null, maven))).isTrue();
    }

    @Test
    void anAgentDependencyThatIsNeverDeclaredDoesNotCount() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String declaration = "    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"";
        assertThat(gradle).contains(declaration);

        // Under a condition that does not hold, in a string, or in a closure that is never called, the declaration leaves the configuration empty.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(declaration, "    if (false) {\n" + declaration + "\n    }")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(declaration, "    def unused = '''\n" + declaration + "\n    '''")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(declaration, "    def later = {\n" + declaration + "\n    }")))).isFalse();
        // Declared with add on the top level of the build file, it counts.
        assertThat(
                AresAgentDetection.attachesAresAgent(gradle(gradle.replace(declaration, "") + "\ndependencies.add('aresAgent', \"de.tum.cit.ase:ares:${aresVersion}:agent\")\n")))
                .isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "<forkCount>0</forkCount>", "<forkCount> 0C </forkCount>" })
    void theAgentOfTheArgLineDoesNotCountIfSurefireRunsTheTestsInTheMavenJvm(String forkCount) throws IOException {
        String maven = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);

        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, forkCount)))).isFalse();
        // A forked test JVM gets the argLine, and a forkCount in a comment has no effect.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<forkCount>1</forkCount>")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<!-- " + forkCount + " -->")))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "<forkCount>&#48;</forkCount>", "<forkCount>&#x30;C</forkCount>", "<forkCount>${zero}</forkCount>", "<forkCount>&unknown;</forkCount>",
            "<forkCount>+0</forkCount>", "<forkCount>0.0C</forkCount>", "<forkCount>-1</forkCount>", "<forkCount>1.5</forkCount>", "<forkCount>0.5C</forkCount>" })
    void readsTheForkCountAsMavenDecodesIt(String forkCount) throws IOException {
        String maven = mavenTemplate().replaceFirst("<properties>", "<properties><zero>&#48;</zero>");

        // Maven decodes the character references, also those of a property, so Surefire runs the tests in its own JVM; an entity Artemis does not know may be 0.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, forkCount)))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<forkCount>&#49;</forkCount>")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<forkCount>+2</forkCount>")))).isTrue();
        // Like Surefire, a multiple of the cores is a floating-point number, also with a space or an exponent before the C.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<forkCount>1.5C</forkCount>")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<forkCount>1 C</forkCount>")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<forkCount>1e0C</forkCount>")))).isTrue();
    }

    @Test
    void anEmptyArgLineOfAnExecutionClearsTheAgentOfThePlugin() throws IOException {
        String maven = mavenTemplate();
        String execution = "<executions><execution><id>default-test</id><configuration>%s</configuration></execution></executions>";

        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, execution.formatted("<argLine combine.self=\"override\"/>"))))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, execution.formatted("<argLine></argLine>"))))).isFalse();
        // An execution without an argLine of its own keeps the one of the plugin.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, execution.formatted("<skipTests>false</skipTests>"))))).isTrue();
    }

    @Test
    void propertiesThatRepeatEachOtherAreNotExpandedWithoutBound() throws IOException {
        String maven = mavenTemplate();
        String agent = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        assertThat(maven).contains(agent);
        String repeated = "${p}".repeat(100);

        // Each replacement would make the argLine a hundred times longer; Artemis gives up before it builds a text longer than its limit.
        String growing = maven.replaceFirst("<properties>", "<properties><p>" + Matcher.quoteReplacement(repeated) + "</p>").replace(agent, agent + " ${p}");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(growing))).isFalse();
        // Properties that refer to each other cannot be told either, also as the forkCount.
        String cycle = maven.replaceFirst("<properties>", Matcher.quoteReplacement("<properties><a>${b}</a><b>${a}</b>")).replace(agent, agent + " ${a}");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(cycle))).isFalse();
        String forkCycle = maven.replaceFirst("<properties>", Matcher.quoteReplacement("<properties><a>${b}</a><b>${a}</b>"));
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(forkCycle, "<forkCount>${a}</forkCount>")))).isFalse();
        // A property that refers to one the POM does not declare keeps the reference, which Maven leaves for Surefire.
        String unknown = maven.replace(agent, agent + " ${unknown.property}");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(unknown))).isTrue();
    }

    @Test
    void splitsAnArgLineLikeSurefire() {
        // The value as written in the POM is decoded once, as Maven reads it, and then split.
        assertThat(argumentsOfXml("  @{argLine} -Dx=1\n \"-Dy=a b\" 'single quoted' &quot;-Dz=c d&quot; &apos;e f&apos; \"\"")).containsExactly("@{argLine}", "-Dx=1", "-Dy=a b",
                "single quoted", "-Dz=c d", "e f", "");
        assertThat(argumentsOfXml("   ")).isEmpty();
        // A space written as a character reference separates arguments like a literal one, but stays in a quoted argument.
        assertThat(argumentsOfXml("-Dfile.encoding=UTF-8&#32;\"-javaagent:ares-agent.jar\"")).containsExactly("-Dfile.encoding=UTF-8", "-javaagent:ares-agent.jar");
        assertThat(argumentsOfXml("-Dfile.encoding=UTF-8 \"-javaagent:ares-agent.jar\"")).containsExactly("-Dfile.encoding=UTF-8", "-javaagent:ares-agent.jar");
        assertThat(argumentsOfXml("&#x22;-Dy=a&#32;b&#34; -Dz=&lt;&amp;&#1114112;")).containsExactly("-Dy=a b", "-Dz=<&&#1114112;");
        // Leading zeros do not change the character a reference stands for.
        assertThat(argumentsOfXml("-Dfile.encoding=UTF-8&#00000032;-javaagent:ares-agent.jar")).containsExactly("-Dfile.encoding=UTF-8", "-javaagent:ares-agent.jar");
        assertThat(argumentsOfXml("-Da&#x0000020;-Db")).containsExactly("-Da", "-Db");
    }

    private static List<String> argumentsOfXml(String xmlText) {
        return BuildFileSyntax.argLineArguments(BuildFileSyntax.decodeXmlReferences(xmlText));
    }

    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void largeBuildFilesAreCheckedInLinearTime() throws IOException {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String call = "test {\n    jvmArgs '-javaagent:ares-agent.jar'\n}\n";
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String maven = mavenTemplate();
        int size = 900_000;

        // Many declarations of the agent dependency on one line, each of which a check of its statement and conditions restarting at the line would scan
        // again, also under a condition without a separator between them and after a long line.
        String agentDependency = "aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"";
        assertThat(gradle).contains(agentDependency);
        String declarations = "aresAgent 'de.tum.cit.ase:ares:2.2.1:agent';".repeat(10_000);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(agentDependency, declarations)))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(agentDependency, "x ? " + declarations.replace(";", " : 0, x ? ") + " : 0")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(agentDependency, "a".repeat(size / 3) + "else\n" + declarations)))).isFalse();
        // The certain declaration counts although many others of its configuration come after it.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "x ? " + declarations.replace(";", " : 0, x ? ") + " : 0\n" + call))).isTrue();

        // A long identifier or string before the dependency, which a search restarting within it would scan again and again.
        assertThat(AresAgentDetection.attachesAresAgent(gradle("def text = '" + "a".repeat(size) + "'\n" + dependency + call))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle("a".repeat(size) + "\n" + dependency + call))).isTrue();
        // Many class headers without a brace, and many calls or statements that continue over many lines.
        assertThat(AresAgentDetection.attachesAresAgent(gradle("class A ".repeat(size / 8) + "\n" + dependency + call))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n" + "    jvmArgs(\n".repeat(size / 12) + "}\n"))).isFalse();
        // With more assignments than the detection reads, the variable that holds the provider of the template cannot be told.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\n" + "x =\n".repeat(size / 4)))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\n" + "x =\n".repeat(1000)))).isTrue();
        // A managed and a declared execution with thousands of settings each are merged in linear time.
        String manySettings = "<x/>".repeat(size / 8);
        String managedMany = maven.replaceFirst("<build>", Matcher.quoteReplacement("<build><pluginManagement><plugins><plugin><artifactId>maven-surefire-plugin</artifactId>"
                + "<executions><execution><id>default-test</id>" + manySettings + "</execution></executions></plugin></plugins></pluginManagement>"));
        assertThat(AresAgentDetection.attachesAresAgent(
                mavenBuild(inAppliedSurefirePlugin(managedMany, "<executions><execution><id>default-test</id>" + manySettings.replace("x", "y") + "</execution></executions>"))))
                .isTrue();
        // Thousands of declarations of Surefire in the plugins of the build are refused before their settings are merged.
        String declaration = "<plugin><artifactId>maven-surefire-plugin</artifactId><configuration><argLine/></configuration></plugin>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(beforeSurefirePlugin(maven, declaration.repeat(9_000))))).isFalse();
        // Thousands of executions with the same id are refused before any of them is merged.
        String sameId = "<execution><id>x</id><goals><goal>test</goal></goals></execution>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, "<executions>" + sameId.repeat(size / sameId.length()) + "</executions>")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n" + "{".repeat(size / 2) + "\n    jvmArgs '-javaagent:ares-agent.jar'\n}\n"))).isTrue();
        // Many closures or brackets around a call, and many registered test tasks.
        String everyTask = "tasks.withType(Test) {\n" + "{ task -> ".repeat(size / 10) + "\n    task.jvmArgs '-javaagent:ares-agent.jar'\n}\n";
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + everyTask))).isTrue();
        assertThat(AresAgentDetection
                .attachesAresAgent(gradle(dependency + "test {\n    jvmArgs(" + "[".repeat(size / 4) + "'-javaagent:ares-agent.jar'" + "]".repeat(size / 4) + ")\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + call + "tasks.register('a', Test)\n".repeat(size / 26)))).isFalse();
        // Many start tags without an end tag in a POM.
        String unclosed = maven.replace("</project>", "<profiles>" + "<profile>".repeat(size / 10) + "</profiles></project>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(unclosed))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", "<plugin>".repeat(size / 8) + "</project>")))).isTrue();
        // Many profiles with properties, whose scope in the POM is read in one pass, not once for each of them.
        StringBuilder profiles = new StringBuilder("<profiles>");
        for (int profile = 0; profile < 12_000; profile++) {
            profiles.append("<profile><id>p").append(profile).append("</id><properties><x/></properties></profile>");
        }
        String manyProperties = maven.replace("</project>", profiles + "</profiles></project>");
        assertThat(manyProperties.length()).isLessThan(1 << 20);
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(manyProperties))).isTrue();
        // Many malformed configuration starts in an execution of Surefire.
        String configurations = inSurefirePlugin(maven,
                "<executions><execution><id>more</id><goals><goal>test</goal></goals>" + "<configuration ".repeat(size / 16) + "</execution></executions>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(configurations))).isTrue();
        // A build file with more calls than the detection follows has no agent it can tell.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n" + "    jvmArgs '-Dx=y'\n".repeat(100) + "    jvmArgs '-javaagent:ares-agent.jar'\n}\n")))
                .isFalse();
    }

    @Test
    void anAgentArgumentWhoseStatementRunsOnBeyondTheReadLengthIsUnknown() {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        // Many spaces hide a call after the literal that passes another agent, which a statement clipped at the read length would not show.
        String spaces = " ".repeat(AresAgentDetection.MAX_STATEMENT_LENGTH + 100);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:ares-agent.jar'" + spaces + ".replace('ares', 'jacoco')\n}\n")))
                .isFalse();
        // The same call within the read length is read and passes Ares.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:ares-agent.jar'" + " ".repeat(100) + "\n}\n"))).isTrue();
    }

    @Test
    void theForkCountPropertyAlsoRunsTheTestsInTheMavenJvm() throws IOException {
        String maven = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
        String inProcess = maven.replaceFirst("<properties>", "<properties><forkCount>0</forkCount>");

        assertThat(inProcess).isNotEqualTo(maven);
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inProcess))).isFalse();
    }

    @Test
    void aForkCountInAProfileCountsOnlyIfTheProfileCanApplyOnItsOwn() throws IOException {
        String maven = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
        String optIn = "<profiles><profile><id>inProcess</id><properties><forkCount>0</forkCount></properties></profile></profiles></project>";
        String byDefault = "<profiles><profile><id>inProcess</id><activation><activeByDefault>true</activeByDefault></activation>"
                + "<properties><forkCount>0</forkCount></properties></profile></profiles></project>";

        // The build of the templates names no profile, so a profile without an activation does not apply to it.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", optIn)))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", byDefault)))).isFalse();
        // The same holds for a profile whose Surefire configuration replaces the one that passes the agent, without setting an argLine itself.
        String overriding = "<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-surefire-plugin</artifactId><executions><execution>"
                + "<id>default-test</id><configuration combine.self=\"override\"><systemPropertyVariables><example>true</example></systemPropertyVariables>"
                + "</configuration></execution></executions></plugin></plugins></build>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", optIn.replace("<properties><forkCount>0</forkCount></properties>", overriding)))))
                .isTrue();
        assertThat(
                AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", byDefault.replace("<properties><forkCount>0</forkCount></properties>", overriding)))))
                .isFalse();
    }

    @Test
    void anExecutionWhoseIdRefersToAPropertyMayRunTheTestsWithoutTheAgent() throws IOException {
        String maven = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
        // Maven expands the id to default-test, which runs the tests in the Maven JVM without the argLine of the plugin.
        String withProperty = maven.replaceFirst("<properties>", "<properties><run.id>default-test</run.id>");
        assertThat(withProperty).isNotEqualTo(maven);
        String interpolated = inSurefirePlugin(withProperty,
                "<executions><execution><id>${run.id}</id><configuration><forkCount>0</forkCount></configuration></execution></executions>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(interpolated))).isFalse();
        // The same execution with the id written out is read as the default one.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(interpolated.replace("${run.id}", "default-test")))).isFalse();
    }

    @Test
    void aProfileThatCanApplyOnItsOwnAndEnablesASkippedExecutionMayRunTheTestsWithoutTheAgent() throws IOException {
        String maven = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
        // An execution that runs the tests in the Maven JVM, which the build skips, so the agent of the plugin still reaches every execution that runs.
        String skipped = inSurefirePlugin(maven, "<executions><execution><id>plain</id><goals><goal>test</goal></goals>"
                + "<configuration><skipTests>true</skipTests><forkCount>0</forkCount></configuration></execution></executions>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(skipped))).isTrue();
        // A profile that applies by default sets only skipTests false for that execution; Maven merges it by its id and keeps the fork count of 0.
        String enabling = "<profiles><profile><id>plain</id><activation><activeByDefault>true</activeByDefault></activation><build><plugins><plugin>"
                + "<groupId>org.apache.maven.plugins</groupId><artifactId>maven-surefire-plugin</artifactId><executions><execution><id>plain</id>"
                + "<configuration><skipTests>false</skipTests></configuration></execution></executions></plugin></plugins></build></profile></profiles></project>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(skipped.replace("</project>", enabling)))).isFalse();
        // The same profile without an activation only applies if the build names it, which the build of the templates does not do.
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(skipped.replace("</project>", enabling.replace("<activation><activeByDefault>true</activeByDefault></activation>", ""))))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "add('aresAgent', \"de.tum.cit.ase:ares:${aresVersion}:agent\")", "dependencies.add(\"aresAgent\", \"de.tum.cit.ase:ares:${aresVersion}:agent\")" })
    void recognizesTheAgentOfTheTemplatesDeclaredWithAdd(String declaration) throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String added = gradle.replace("aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"", declaration);
        assertThat(added).isNotEqualTo(gradle);

        // add of the dependency handler adds the same dependency to the same configuration, which the test JVM takes its agent from.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(added))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(added.replace("configurations.aresAgent", "configurations.otherAgent")))).isFalse();
    }

    @Test
    void aChangeOfAVariableBeyondWhatTheDetectionReadsLeavesItsValueUnknown() {
        String dependency = "dependencies {\n    agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String call = "\ntest {\n    jvmArgs \"-javaagent:${agentJar.singleFile}\"\n}\n";
        String spaces = " ".repeat(AresAgentDetection.MAX_STATEMENT_LENGTH + 100);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def agentJar = configurations.agent" + call))).isTrue();

        // A -= after many spaces empties the collection again, and a .filter after many spaces gives another value.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def agentJar = configurations.agent\nagentJar" + spaces + "-= configurations.agent" + call)))
                .isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def agentJar = configurations.agent" + spaces + ".filter { false }" + call))).isFalse();
        // A call after the dot whose name lies beyond what the detection reads, e.g. a setFrom that empties the collection.
        assertThat(AresAgentDetection
                .attachesAresAgent(gradle(dependency + "def agentJar = files()\nagentJar.from(configurations.agent)\nagentJar." + spaces + "setFrom(files())" + call))).isFalse();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void expandsAForkCountThatManyRunsShareOnce() throws IOException {
        // 5,000 runs with their own argLine share a forkCount that refers to a property of 64,000 spaces; the count is expanded once for all of them.
        String maven = mavenTemplate().replaceFirst("<properties>", Matcher.quoteReplacement("<properties><padding>" + " ".repeat(64_000) + "</padding>"));
        StringBuilder executions = new StringBuilder("<executions>");
        for (int run = 0; run < 5_000; run++) {
            executions.append("<execution><id>run").append(run).append("</id><goals><goal>test</goal></goals><configuration><forkCount>${padding}1</forkCount>")
                    .append("<argLine>-javaagent:ares-agent.jar -Dcase=").append(run).append("</argLine></configuration></execution>");
        }
        String pom = inSurefirePlugin(maven, executions.append("</executions>").toString());
        assertThat((long) pom.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(pom))).isTrue();
    }

    @Test
    @Timeout(value = 3, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsTheStatementsOfEachVariableOnceForAllConfigurations() {
        // 16 configurations of only the agent and 12 variables passed as agents, each of whose names occurs 4,000 times on one line of an unused string. The
        // statements of a variable are read once for all configurations, and an occurrence that gives no value is not read at all.
        StringBuilder gradle = new StringBuilder("dependencies {\n");
        for (int configuration = 0; configuration < AresAgentDetection.MAX_GRADLE_DECLARATIONS; configuration++) {
            gradle.append("    agent").append(configuration).append(" \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n");
        }
        gradle.append("}\n");
        List<String> agents = new ArrayList<>();
        StringBuilder unused = new StringBuilder("def unused = \'\'\'\n");
        for (int alias = 0; alias < 12; alias++) {
            gradle.append("def ghost").append(alias).append(" = files()\n");
            agents.add("\"-javaagent:${ghost" + alias + ".singleFile}\"");
            unused.append(("ghost" + alias + " ").repeat(4_000)).append('\n');
        }
        String build = gradle + unused.toString() + "\'\'\'\ntest {\n    jvmArgs " + String.join(", ", agents) + "\n}\n";
        assertThat(build.length()).isLessThan(400_000);

        // No variable gets a file of a configuration, unless one is given it on the top level.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(build))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(build.replace("test {", "ghost11.from(configurations.agent15)\ntest {")))).isTrue();
    }

    @Test
    @Timeout(value = 6, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsTheConditionOfEachStatementThatGivesAVariableItsValueOnce() {
        // Thousands of statements that give the variable its file, on one line after a long run of spaces: each condition is read from its own statement,
        // not from the start of the line, and once the file is certain, the conditions of the others need no reading.
        String header = "dependencies {\n    agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\ndef agentJar = files()\n" + " ".repeat(800_000);
        String call = "\ntest {\n    jvmArgs \"-javaagent:${agentJar.singleFile}\"\n}\n";
        String build = header + "agentJar.from(configurations.agent);".repeat(4_090) + call;
        assertThat((long) build.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(AresAgentDetection.attachesAresAgent(gradle(build))).isTrue();
        // An empty collection before each of them empties the variable again, so each condition is read, still each from its own statement. A statement
        // longer than the detection reads counts as one with a condition, which would leave the emptying open, so the spaces end with a semicolon here.
        String emptied = header + ";" + "agentJar = files();agentJar.from(configurations.agent);".repeat(2_000) + call;
        assertThat(AresAgentDetection.attachesAresAgent(gradle(emptied))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(emptied.replaceFirst(";agentJar = files\\(\\);", "agentJar = files();")))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // The configuration or file collection is interpolated without its file, so the string shows its display name, e.g. "file collection".
            "test { jvmArgs \"-javaagent:${configurations.aresAgent}\" }", //
            "test { jvmArgs \"-javaagent:${configurations.aresAgent.path}\" }", //
            "def agentJar = configurations.aresAgent\ntest { jvmArgs \"-javaagent:${agentJar}\" }", //
            "def agentJar = configurations.aresAgent\ntest { jvmArgs \"-javaagent:$agentJar\" }", //
            "def agentJar = files()\nagentJar.from(configurations.aresAgent.singleFile)\ntest { jvmArgs \"-javaagent:${agentJar}\" }", //
            "def agentJar = objects.fileProperty()\nagentJar.set(configurations.aresAgent.singleFile)\ntest { jvmArgs \"-javaagent:${agentJar}\" }" })
    void anInterpolationWithoutTheFileOfTheConfigurationIsNoAgent(String use) {
        assertThat(AresAgentDetection.attachesAresAgent(gradle("dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n" + use + "\n"))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "test { jvmArgs \"-javaagent:${configurations.aresAgent.asPath}\" }", //
            "test { jvmArgs \"-javaagent:${configurations.aresAgent.getSingleFile().path}\" }", //
            "def agentJar = configurations.aresAgent\ntest { jvmArgs \"-javaagent:${agentJar.singleFile}\" }", //
            "def agentJar = configurations.aresAgent.singleFile\ntest { jvmArgs \"-javaagent:${agentJar}\" }", //
            "def agentJar = configurations.aresAgent.singleFile\ntest { jvmArgs \"-javaagent:$agentJar\" }", //
            "def agentJar = configurations.aresAgent.singleFile\ntest { jvmArgs \"-javaagent:${agentJar.absolutePath}\" }" })
    void anInterpolationOfTheFileOfTheConfigurationIsTheAgent(String use) {
        assertThat(AresAgentDetection.attachesAresAgent(gradle("dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n" + use + "\n"))).isTrue();
    }

    @Test
    void recognizesAnAgentTakenFromTheConfigurationOfTheAresAgent() {
        String direct = "dependencies {\n    agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\ntest {\n    jvmArgs \"-javaagent:${configurations.agent.singleFile}\"\n}\n";
        String variable = "dependencies {\n    agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\ndef agentJar = configurations.agent\ntest {\n    jvmArgs \"-javaagent:${agentJar.singleFile}\"\n}\n";

        String continued = variable.replace("def agentJar = configurations.agent", "def agentJar =\n        configurations.agent");
        String chained = variable.replace("def agentJar = configurations.agent", "def agentJar = files()\nagentJar\n    .from(configurations.agent)");

        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct.replace("${configurations.agent.singleFile}", "${ configurations.agent.singleFile }")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(variable))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(continued))).isTrue();
        // A value given in a closure that may never be called, or under a condition, leaves the file collection empty.
        String inClosure = variable.replace("def agentJar = configurations.agent", "def agentJar = files()\ndef unusedSetup = {\n    agentJar.from(configurations.agent)\n}");
        assertThat(AresAgentDetection.attachesAresAgent(gradle(inClosure))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(inClosure.replace("def unusedSetup = {", "if (false) {")))).isFalse();
        // Setup text in a string sets nothing either.
        String inString = variable.replace("def agentJar = configurations.agent", "def agentJar = files()\ndef example = '''\nagentJar.from(configurations.agent)\n'''");
        assertThat(AresAgentDetection.attachesAresAgent(gradle(inString))).isFalse();
        // An empty collection assigned after the setup empties the alias again, also under a condition, which may or may not run.
        String reset = variable.replace("def agentJar = configurations.agent", "def agentJar = configurations.agent\nagentJar = files()");
        assertThat(AresAgentDetection.attachesAresAgent(gradle(reset))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(reset.replace("agentJar = files()", "if (false) {\n    agentJar = files()\n}")))).isFalse();
        // The interpolation has to be the whole path of the JAR; options after = may follow.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct.replace("${configurations.agent.singleFile}", "${configurations.agent.singleFile}.bak")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct.replace("${configurations.agent.singleFile}", "/opt/${configurations.agent.singleFile}")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct.replace("${configurations.agent.singleFile}", "${configurations.agent.singleFile}=verbose")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(variable.replace("${agentJar.singleFile}", "${agentJar.singleFile}.bak")))).isFalse();
        // A compound assignment may remove the file again.
        assertThat(AresAgentDetection
                .attachesAresAgent(gradle(variable.replace("def agentJar = configurations.agent", "def agentJar = configurations.agent\nagentJar -= configurations.agent"))))
                .isFalse();
        assertThat(
                AresAgentDetection.attachesAresAgent(gradle(variable.replace("def agentJar = configurations.agent", "def agentJar = configurations.agent\nagentJar ?= files()"))))
                .isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(
                gradle(direct.replace("agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"", "agent(\n        \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n    )")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(chained))).isTrue();
        // The declaration may follow the brace that opens the block of dependencies on the same line.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct.replace("dependencies {\n    agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}",
                "dependencies { agent(\"de.tum.cit.ase:ares:${aresVersion}:agent\") }")))).isTrue();
    }

    @Test
    void aValueThatOnlyMentionsTheConfigurationOfTheAgentLeavesTheAgentOpen() {
        String declaration = "dependencies {\n    agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String exact = declaration + "def agentJar = configurations.agent\ntest {\n    jvmArgs \"-javaagent:${agentJar.singleFile.absolutePath}\"\n}\n";
        String conditional = exact.replace("def agentJar = configurations.agent",
                "def agentJar = project.hasProperty('useAres') ? configurations.agent : files('jacocoagent.jar')");
        String transformed = exact.replace("def agentJar = configurations.agent", "def agentJar = configurations.agent.filter { it.name.contains('jacoco') }");
        String conditionalInterpolation = declaration + "test {\n    jvmArgs \"-javaagent:${useAres ? configurations.agent.singleFile : jacocoJar}\"\n}\n";
        String conditionalUse = exact.replace("${agentJar.singleFile.absolutePath}", "${useAres ? agentJar.singleFile : jacocoJar}");

        assertThat(AresAgentDetection.attachesAresAgent(gradle(exact))).isTrue();
        // Without the property useAres, Gradle passes JaCoCo instead, so the file of the agent is open.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(conditional))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(transformed))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(conditionalInterpolation))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(conditionalUse))).isFalse();
    }

    @Test
    void onlyThePropertiesOfTheProjectOrAProfileArePropertiesOfTheBuild() throws IOException {
        String maven = mavenTemplate();
        String agent = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        String withoutAgent = maven.replace(agent, "");
        String unboundPlugin = "<plugin><artifactId>maven-antrun-plugin</artifactId><configuration><properties><argLine>" + agent
                + "</argLine></properties></configuration></plugin>";
        String pluginProperty = withoutAgent.replaceFirst("<plugins>", Matcher.quoteReplacement("<plugins>" + unboundPlugin));
        assertThat(pluginProperty).isNotEqualTo(withoutAgent);

        // A properties parameter in the configuration of a plugin sets no property of the build, so Surefire receives the empty argLine of the project.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(pluginProperty))).isFalse();
        // The same property of the project passes the agent.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(withoutAgent.replace("<argLine></argLine>", "<argLine>" + agent + "</argLine>")))).isTrue();
    }

    @Test
    void anArgLineInCdataReadsLikeTheSameArgLineWithoutIt() throws IOException {
        String maven = mavenTemplate();
        String argLine = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        assertThat(maven).contains(argLine);

        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(argLine, "<![CDATA[" + argLine + "]]>")))).isTrue();
        // Markup in CDATA is text, so it neither ends the argLine nor adds an element.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(argLine, "<![CDATA[-Dmarkup=</argLine> " + argLine + "]]>")))).isTrue();
        // A comment still passes nothing.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(argLine, "<!--" + argLine + "-->")))).isFalse();
    }

    @Test
    void aSurefireExecutionBoundAfterTheTestPhaseDoesNotRunInTheBuild() throws IOException {
        String maven = mavenTemplate();
        String withoutAgent = "<configuration><argLine>-Dfile.encoding=UTF-8</argLine></configuration>";
        String execution = "<executions><execution><id>integration</id><phase>%s</phase><goals><goal>test</goal></goals>" + withoutAgent + "</execution></executions>";

        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, execution.formatted("integration-test"))))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, execution.formatted("test"))))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, execution.formatted("${tests.phase}"))))).isFalse();
    }

    @Test
    void aJavaAgentInAPropertyCountsOnlyIfTheArgLineOfSurefireReadsIt() throws IOException {
        String maven = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
        String agent = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        String withoutAgent = maven.replace(agent, "");
        assertThat(withoutAgent).isNotEqualTo(maven);
        String unusedProperty = withoutAgent.replaceFirst("<properties>", "<properties><aresAgentArgument>" + Matcher.quoteReplacement(agent) + "</aresAgentArgument>");
        String readProperty = unusedProperty.replace("@{argLine}", "@{argLine} ${aresAgentArgument}");

        // A property that no argLine reads does not reach the test JVM.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(unusedProperty))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(readProperty))).isTrue();
        // The argLine property reaches the test JVM through @{argLine} in the configuration, and not without it.
        String argLineProperty = withoutAgent.replace("<argLine></argLine>", "<argLine>" + agent + "</argLine>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(argLineProperty))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(argLineProperty.replace("@{argLine}", "")))).isFalse();
        // The argLine of another plugin, e.g. Failsafe, does not reach the tests Surefire runs.
        String failsafe = "<artifactId>maven-failsafe-plugin</artifactId><configuration><argLine>" + agent + "</argLine></configuration></plugin><plugin>";
        String failsafeAgent = withoutAgent.replace("<artifactId>maven-surefire-plugin</artifactId>", failsafe + "<artifactId>maven-surefire-plugin</artifactId>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(failsafeAgent))).isFalse();
    }

    @Test
    void anArgLineOutsideSurefireOrThatAProfileMayReplaceDoesNotCount() throws IOException {
        String maven = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
        String argLine = "<argLine>-javaagent:ares-agent.jar</argLine>";
        String withoutAgent = maven.replace("\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"", "");
        String optIn = "<profiles><profile><id>other</id><build><plugins><plugin><artifactId>maven-surefire-plugin</artifactId><configuration>" + argLine
                + "</configuration></plugin></plugins></build></profile></profiles></project>";
        String byDefault = optIn.replace("<id>other</id>", "<id>other</id><activation><activeByDefault>true</activeByDefault></activation>");

        // An argLine that is neither the configuration of Surefire nor its property reaches no test JVM.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(withoutAgent.replace("</project>", "<reporting>" + argLine + "</reporting></project>")))).isFalse();
        // The same holds for Surefire as a reporting plugin: the build runs its default execution without the configuration of the report.
        int surefire = maven.indexOf("<artifactId>maven-surefire-plugin</artifactId>");
        String withoutSurefire = maven.substring(0, maven.lastIndexOf("<plugin>", surefire)) + maven.substring(maven.indexOf("</plugin>", surefire) + "</plugin>".length());
        String reported = "<reporting><plugins><plugin><artifactId>maven-surefire-plugin</artifactId><configuration>" + argLine
                + "</configuration></plugin></plugins></reporting></project>";
        assertThat(surefire).isNotNegative();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(withoutSurefire.replace("</project>", reported)))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", reported)))).isTrue();
        // A profile the build does not name changes nothing, but one that can apply on its own may replace the argLine of the POM.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", optIn)))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", byDefault)))).isFalse();
        // An empty argLine of such a profile replaces the one of the POM as well.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", byDefault.replace(argLine, "<argLine/>"))))).isFalse();
    }

    @Test
    void aPropertyOfTheArgLineThatAProfileMayReplaceDoesNotCount() throws IOException {
        String template = Files.readString(TEMPLATES.resolve(MAVEN_TEMPLATE), StandardCharsets.UTF_8);
        String agent = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        // The argLine of Surefire takes the agent from a property, which a profile may set to another agent.
        String maven = template.replace(agent, "${aresAgent}").replaceFirst("<properties>", "<properties>\n<aresAgent>" + Matcher.quoteReplacement(agent) + "</aresAgent>");
        String optIn = "<profiles><profile><id>other</id><properties><aresAgent>-javaagent:other-agent.jar</aresAgent></properties></profile></profiles></project>";
        String byDefault = optIn.replace("<id>other</id>", "<id>other</id><activation><activeByDefault>true</activeByDefault></activation>");

        assertThat(maven).isNotEqualTo(template).contains("<aresAgent>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", optIn)))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", byDefault)))).isFalse();
        // A property that the argLine does not read changes nothing.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", byDefault.replace("aresAgent>", "otherAgent>"))))).isTrue();
        // Maven reads an empty element as an empty value, which replaces the agent as well, also with attributes like combine.self.
        String emptied = byDefault.replace("<aresAgent>-javaagent:other-agent.jar</aresAgent>", "<aresAgent/>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", emptied)))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("</project>", byDefault.replace("<aresAgent>", "<aresAgent combine.self=\"override\">")))))
                .isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("<aresAgent>" + agent + "</aresAgent>", "<aresAgent/>")))).isFalse();
    }

    @Test
    void aGradleAgentCountsOnlyIfATaskReceivesIt() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String notRegistered = gradle.replace("jvmArgumentProviders.add(aresJvmArguments)", "");
        String direct = "dependencies {\n    agent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String listed = direct + "test {\n    jvmArgs += [\n        '--enable-preview',\n        \"-javaagent:${configurations.agent.singleFile}\"\n    ]\n}\n";

        assertThat(notRegistered).isNotEqualTo(gradle);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(notRegistered))).isFalse();
        // The registration may put its argument on the next line.
        assertThat(AresAgentDetection
                .attachesAresAgent(gradle(gradle.replace("jvmArgumentProviders.add(aresJvmArguments)", "jvmArgumentProviders.add(\n        aresJvmArguments\n    )")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct + "def agentArgument = \"-javaagent:${configurations.agent.singleFile}\"\n"))).isFalse();
        // The arguments of jvmArgs may continue on the following lines.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(listed))).isTrue();
        // A scalar addition passes its literal as one argument, but not as part of a larger expression.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct + "test {\n    jvmArgs += \"-javaagent:${configurations.agent.singleFile}\"\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(direct + "test {\n    jvmArgs += '-Da=' + \"-javaagent:${configurations.agent.singleFile}\"\n}\n"))).isFalse();
    }

    @Test
    void readsTheArgLineAsMavenDoesOnceAndIgnoresComments() throws IOException {
        String maven = mavenTemplate();
        String agent = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        assertThat(maven).contains(agent);

        // A comment inside the option adds nothing to its value.
        String commented = "\"-javaagent:<!-- the agent -->${project.build.directory}/ares/ares-agent.jar\"";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, commented)))).isTrue();
        // Maven decodes a reference once: &amp;#32; leaves the text &#32;, no space, so the agent stays inside the system property.
        String escaped = "-Dexample=x&amp;#32;-javaagent:${project.build.directory}/ares/ares-agent.jar";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, escaped)))).isFalse();
        // A literal entity in CDATA is text as well.
        String cdata = "<![CDATA[-Dexample=x&#32;-javaagent:]]>${project.build.directory}/ares/ares-agent.jar";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, cdata)))).isFalse();
        // Surefire splits at spaces only: another space character, e.g. U+2003, stays inside the system property.
        String emSpace = "-Dexample=x&#x2003;-javaagent:${project.build.directory}/ares/ares-agent.jar";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, emSpace)))).isFalse();
        // Surefire turns ASCII whitespace, e.g. a tab, into spaces first.
        String tabbed = "-Dexample=x&#9;-javaagent:${project.build.directory}/ares/ares-agent.jar";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, tabbed)))).isTrue();
        // Surefire refuses an argLine with an unclosed quote.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, "\"-javaagent:${project.build.directory}/ares/ares-agent.jar")))).isFalse();
        // A space written as a reference separates the arguments.
        String spaced = "-Dexample=x&#32;-javaagent:${project.build.directory}/ares/ares-agent.jar";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, spaced)))).isTrue();
    }

    @Test
    void aPluginWhoseArtifactAPropertyNamesMayReplaceTheAgentOfSurefire() throws IOException {
        String maven = mavenTemplate();
        int start = maven.lastIndexOf("<plugin>", maven.indexOf("<artifactId>maven-surefire-plugin</artifactId>"));
        String surefire = maven.substring(start, maven.indexOf("</plugin>", start) + "</plugin>".length());
        // The build manages the Surefire that attaches the agent and applies it by a property with a configuration that drops the managed one.
        String applied = "<plugin><artifactId>${surefire.artifact}</artifactId><configuration combine.self=\"override\"><includes/></configuration></plugin>";
        String byProperty = maven.replace(surefire, applied).replaceFirst("<build>",
                Matcher.quoteReplacement("<build><pluginManagement><plugins>" + surefire + "</plugins></pluginManagement>"));

        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(byProperty.replaceFirst("<properties>", "<properties><surefire.artifact>maven-surefire-plugin</surefire.artifact>")))).isFalse();
        // Another plugin with a name of its own does not matter.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(surefire, surefire + "<plugin><artifactId>maven-jar-plugin</artifactId></plugin>")))).isTrue();
    }

    @Test
    void surefireSkipsAndPhasesOfThePluginApplyToItsExecutions() throws IOException {
        String maven = mavenTemplate();

        // A skip setting of the plugin applies to the default execution, unless an execution sets it to false itself.
        String skipped = inSurefireConfiguration(maven, "<skipTests>true</skipTests>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(skipped))).isFalse();
        String execution = "<executions><execution><id>default-test</id><configuration>%s</configuration></execution></executions>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(skipped, execution.formatted("<skipTests>false</skipTests>"))))).isTrue();
        // An execution that overrides the configuration inherits no skip setting, but no argLine of the plugin either, so its tests run without the agent.
        String overriding = "<executions><execution><id>default-test</id><configuration><skipTests>false</skipTests></configuration></execution>"
                + "<execution><id>policy-tests</id><phase>test</phase><goals><goal>test</goal></goals><configuration combine.self=\"override\"><includes/></configuration>"
                + "</execution></executions>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(skipped, overriding)))).isFalse();
        // Maven decodes the fields of an execution, so an uninstrumented execution bound to te&#115;t runs in test.
        String encoded = "<executions><execution><id>plain</id><phase>te&#115;t</phase><goals><goal>te&#115;t</goal></goals><configuration combine.self=\"override\">"
                + "<includes/></configuration></execution></executions>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, encoded)))).isFalse();
        // The direct declaration sets skipTests false over a managed true.
        int start = maven.lastIndexOf("<plugin>", maven.indexOf("<artifactId>maven-surefire-plugin</artifactId>"));
        String managedSkip = maven.replaceFirst("<build>", Matcher.quoteReplacement(
                "<build><pluginManagement><plugins><plugin><artifactId>maven-surefire-plugin</artifactId><configuration><skipTests>true</skipTests></configuration></plugin></plugins></pluginManagement>"));
        assertThat(start).isNotNegative();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(managedSkip))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(managedSkip, "<skipTests>false</skipTests>")))).isTrue();
        // An empty setting sets nothing, so the managed true stays.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(managedSkip, "<skipTests/>")))).isFalse();
        // A default execution bound after test does not run in mvn clean test, so only the execution bound to test counts.
        String laterDefault = "<executions><execution><id>default-test</id><phase>integration-test</phase><configuration><argLine/></configuration></execution>"
                + "<execution><id>instrumented</id><phase>test</phase><goals><goal>test</goal></goals></execution></executions>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, laterDefault)))).isTrue();
        // A managed execution and one the build declares with the same id are one execution: its skipTests false replaces the managed true, but the managed
        // forkCount 0 stays, so the tests run in the Maven JVM without the agent.
        String managedInProcess = maven.replaceFirst("<build>",
                Matcher.quoteReplacement("<build><pluginManagement><plugins><plugin><artifactId>maven-surefire-plugin</artifactId><executions><execution><id>default-test</id>"
                        + "<configuration><skipTests>true</skipTests><forkCount>0</forkCount></configuration></execution></executions></plugin></plugins></pluginManagement>"));
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inAppliedSurefirePlugin(managedInProcess, execution.formatted("<skipTests>false</skipTests>"))))).isFalse();
        // A fork count that the declared execution sets itself replaces the managed one.
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inAppliedSurefirePlugin(managedInProcess, execution.formatted("<skipTests>false</skipTests><forkCount>1</forkCount>"))))).isTrue();
        // Maven tells plugins apart by their group too: an agent of another plugin with the artifact id of Surefire does not reach the tests.
        int surefireStart = maven.lastIndexOf("<plugin>", maven.indexOf("<artifactId>maven-surefire-plugin</artifactId>"));
        int surefireEnd = maven.indexOf("</plugin>", surefireStart) + "</plugin>".length();
        String surefireDeclaration = maven.substring(surefireStart, surefireEnd);
        String withoutArgLine = surefireDeclaration.replaceAll("(?s)<argLine>.*?</argLine>", "");
        String otherGroup = maven.substring(0, surefireStart) + withoutArgLine + maven.substring(surefireEnd);
        String managedOther = Matcher.quoteReplacement("<build><pluginManagement><plugins>"
                + surefireDeclaration.replace("<plugin>", "<plugin><groupId>com.example</groupId>").replace("<groupId>org.apache.maven.plugins</groupId>", "")
                + "</plugins></pluginManagement>");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(otherGroup.replaceFirst("<build>", managedOther)))).isFalse();
        // The same declaration with the group of Surefire, or with none, which Maven takes for it, passes the agent.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(otherGroup.replaceFirst("<build>", managedOther.replace("com.example", "org.apache.maven.plugins"))))).isTrue();
        // A group that a property names may be another plugin.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(otherGroup.replaceFirst("<build>", managedOther.replace("com.example", "\\${plugin.group}"))))).isFalse();
        // Maven decodes the artifact id, so an encoded one still names Surefire.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inAppliedSurefirePlugin(
                managedInProcess.replace("<artifactId>maven-surefire-plugin</artifactId><executions>", "<artifactId>maven-surefire&#45;plugin</artifactId><executions>"),
                execution.formatted("<skipTests>false</skipTests>"))))).isFalse();
        // Maven decodes combine.self, so an encoded override still keeps the execution from inheriting the agent of the plugin.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven,
                "<executions><execution><id>default-test</id><configuration combine.self=\"overr&#105;de\"><includes/></configuration></execution></executions>")))).isFalse();
        // A managed configuration that overrides the one of the plugin keeps doing so after the merge, so the execution has no argLine with the agent.
        String managedOverride = maven.replaceFirst("<build>",
                Matcher.quoteReplacement("<build><pluginManagement><plugins><plugin><artifactId>maven-surefire-plugin</artifactId><executions><execution><id>default-test</id>"
                        + "<configuration combine.self=\"override\"><includes/></configuration></execution></executions></plugin></plugins></pluginManagement>"));
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inAppliedSurefirePlugin(managedOverride, execution.formatted("<skipTests>false</skipTests>"))))).isFalse();
        // Maven refuses a POM that declares an execution twice in one section.
        String twice = "<executions><execution><id>x</id><goals><goal>test</goal></goals></execution><execution><id>x</id><goals><goal>test</goal></goals></execution>"
                + "</executions>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, twice)))).isFalse();
    }

    @Test
    void onlyTheBuildFileOfTheBuildToolThatPinsAresCounts() throws IOException {
        String gradleWithoutAgent = "ext { aresVersion = '2.2.1' }\n";
        // The version of a POM is a property of the project, so the properties stand in its project element, as in every POM Maven reads.
        String mavenWithAgent = "<project><properties><ares.version>2.2.1</ares.version></properties><artifactId>ares</artifactId><classifier>agent</classifier>"
                + "<build><plugins><plugin><artifactId>maven-surefire-plugin</artifactId><configuration>"
                + "<argLine>-javaagent:${settings.localRepository}/de/tum/cit/ase/ares/${ares.version}/ares-${ares.version}-agent.jar</argLine>"
                + "</configuration></plugin></plugins></build></project>";
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(null, mavenWithAgent))).isTrue();

        // The Gradle build pins the Ares version, so it is the build that runs; the pom.xml next to it does not attach the agent to the tests.
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithoutAgent, mavenWithAgent))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles("repositories { mavenCentral() }\n", mavenWithAgent))).isTrue();
        // Pins of different versions leave the version unknown, but the Gradle build that sets them still runs instead of the pom.xml.
        String conflictingPins = "project.ext.aresVersion = '2.3.0'\nproject.ext.aresVersion = '2.2.1'\n";
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(conflictingPins, mavenWithAgent))).isFalse();
        // If both build files pin Ares, the project type of the exercise decides which one runs, so both have to attach the agent.
        String gradleWithAgent = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String mavenWithoutAgent = mavenWithAgent.replaceAll("<argLine>.*?</argLine>", "");
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithAgent, mavenWithoutAgent))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithAgent, mavenWithAgent))).isTrue();
        // The project type of the exercise tells which one runs; an exercise without one is a Maven exercise created before Artemis had project types.
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithAgent, mavenWithoutAgent).ranBy(null))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithoutAgent, mavenWithAgent).ranBy(null))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithAgent, mavenWithoutAgent).ranBy(ProjectType.GRADLE_GRADLE))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithAgent, mavenWithoutAgent).ranBy(ProjectType.MAVEN_MAVEN))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(gradleWithAgent, mavenWithAgent).ranBy(ProjectType.MAVEN_MAVEN))).isTrue();
    }

    @Test
    void checksEveryConfigurationThatDeclaresTheAresAgent() {
        String twoConfigurations = "dependencies {\n    smokeAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n    testAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n"
                + "test {\n    jvmArgs \"-javaagent:${configurations.testAgent.singleFile}\"\n}\n";

        // The test JVM takes the agent from testAgent, the second configuration that declares the Ares agent.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(twoConfigurations))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(twoConfigurations.replace("configurations.testAgent", "configurations.otherAgent")))).isFalse();
    }

    @Test
    void anotherAgentOrACommentIsNoAresAgent() {
        String jacoco = "dependencies {\n    aresAgent 'org.jacoco:org.jacoco.agent:0.8.16:runtime'\n}\ntest {\n    jvmArgs \"-javaagent:${jacocoJar}\"\n}\n";
        String commented = "dependencies {\n    // aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\ntest {\n    // jvmArgs '-javaagent:ares.jar'\n}\n";

        String declaredButNotAttached = "dependencies {\n    testRuntimeOnly \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\ntest {\n    jvmArgs '-javaagent:jacocoagent.jar'\n}\n";
        String otherInterpolatedAgent = "dependencies {\n    testRuntimeOnly \"de.tum.cit.ase:ares:1.0:agent\"\n}\ndef runtimeFiles = configurations.testRuntimeOnly\n"
                + "def jacocoJar = file('jacocoagent.jar')\ntest {\n    jvmArgs \"-javaagent:${jacocoJar}\"\n}\n";
        String sameLine = otherInterpolatedAgent.replace("def runtimeFiles = configurations.testRuntimeOnly\ndef jacocoJar = file('jacocoagent.jar')",
                "def jacocoJar = file('jacocoagent.jar'); def runtimeFiles = configurations.testRuntimeOnly");
        String mentionedOnly = otherInterpolatedAgent.replace("def runtimeFiles = configurations.testRuntimeOnly", "println jacocoJar.name + configurations.testRuntimeOnly.name");
        String sharedConfiguration = "dependencies {\n    testRuntimeOnly \"de.tum.cit.ase:ares:1.0:agent\"\n    testRuntimeOnly \"org.jacoco:org.jacoco.agent:0.8.16:runtime\"\n}\n"
                + "test {\n    jvmArgs \"-javaagent:${configurations.testRuntimeOnly.find { it.name.startsWith('org.jacoco.agent') }}\"\n}\n";
        String reassigned = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:1.0:agent\"\n}\ndef agentJar = configurations.aresAgent\nagentJar = files('jacocoagent.jar')\n"
                + "test {\n    jvmArgs \"-javaagent:${agentJar.singleFile}\"\n}\n";
        String sameLineDependencies = "dependencies {\n    agentFiles \"de.tum.cit.ase:ares:1.0:agent\"; agentFiles \"org.jacoco:org.jacoco.agent:0.8.16:runtime\"\n}\n"
                + "test {\n    jvmArgs \"-javaagent:${configurations.agentFiles.find { it.name.startsWith('org.jacoco.agent') }}\"\n}\n";
        String aresNamedVariable = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:1.0:agent\"\n}\ndef aresAgentJar = files('jacocoagent.jar')\n"
                + "test {\n    jvmArgs \"-javaagent:${aresAgentJar.singleFile}\"\n}\n";

        assertThat(AresAgentDetection.attachesAresAgent(gradle(jacoco))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(declaredButNotAttached))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(otherInterpolatedAgent))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(sameLine))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(sharedConfiguration))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(reassigned))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(sameLineDependencies))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(aresNamedVariable))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(aresNamedVariable.replace("${aresAgentJar.singleFile}", "${ aresAgentJar.singleFile }")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(mentionedOnly))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(commented))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(null, null))).isFalse();
    }

    @Test
    void anotherMavenAgentOrACommentedAgentArtifactIsNoAresAgent() throws IOException {
        String maven = mavenTemplate();
        String jacocoOnly = maven.replace("${project.build.directory}/ares/ares-agent.jar", "${project.build.directory}/jacoco/jacocoagent.jar");
        String agentArtifact = "<artifactItem>\n                                    <groupId>de.tum.cit.ase</groupId>";
        int agentStart = maven.indexOf(agentArtifact);
        int agentEnd = maven.indexOf("</artifactItem>", agentStart) + "</artifactItem>".length();
        String commentedArtifact = maven.substring(0, agentStart) + "<!-- " + maven.substring(agentStart, agentEnd) + " -->" + maven.substring(agentEnd);

        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven))).isTrue();
        // Only the agent of the argLine of Surefire differs from the template.
        assertThat(jacocoOnly).isNotEqualTo(maven);
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(jacocoOnly))).isFalse();
        // Only the Ares agent artifact is commented out; the argLine of Surefire still names the agent.
        assertThat(agentStart).isNotNegative();
        assertThat(commentedArtifact).contains("\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(commentedArtifact))).isFalse();
    }

    @Test
    void onlyTheFileNameOfTheAgentJarNamesAres() throws IOException {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";

        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:/opt/ares/ares-2.2.1-agent.jar'\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:/opt/agents/ares-agent.jar=mode=strict'\n}\n"))).isTrue();
        // Gradle passes a string as one argument, so the path of the agent keeps its spaces, also in a triple-quoted string.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:/opt/test agents/ares-agent.jar'\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '''-javaagent:/opt/test agents/ares-agent.jar'''\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:/opt/ares agents/jacocoagent.jar'\n}\n"))).isFalse();
        // Groovy interpolates nothing in a single-quoted string, also after a space, so the JVM looks for a file whose name contains the placeholder.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:/opt/test agents/${libsDir}/ares-agent.jar'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs \"-javaagent:/opt/test agents/${libsDir}/ares-agent.jar\"\n}\n"))).isTrue();
        // A -javaagent within a system property is still no option.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dexample=some -javaagent:/opt/ares-agent.jar'\n}\n"))).isFalse();
        // The options after = and the directories of the JAR do not name the agent.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:jacocoagent.jar=destfile=ares.exec'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:/shares/jacocoagent.jar'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:/opt/shares-agent.jar'\n}\n"))).isFalse();
        String maven = mavenTemplate();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("/ares/ares-agent.jar", "/ares/jacocoagent.jar=destfile=ares.exec")))).isFalse();
    }

    @Test
    void onlyAnArgumentThatStartsWithTheAgentOptionPassesAnAgent() throws IOException {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";

        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Xmx1g', \"-javaagent:ares-agent.jar\"\n}\n"))).isTrue();
        // An option within the value of another one only sets a system property and loads no agent.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dagent.example=-javaagent:ares-agent.jar'\n}\n"))).isFalse();
        // Gradle passes each string as one argument, so an option after whitespace within it is part of that argument, here a system property.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dexample=some -javaagent:ares-agent.jar'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Xmx1g -javaagent:ares-agent.jar'\n}\n"))).isFalse();
        // The same holds for an option after a quote within the string; a triple-quoted string starts with the option.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dexample=\"-javaagent:ares-agent.jar\"'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '''-javaagent:ares-agent.jar'''\n}\n"))).isTrue();
        // A literal concatenated with another one, or transformed, is no argument Artemis can tell; a whole one in a list or in parentheses is.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dexample=' + '-javaagent:ares-agent.jar'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs('-Dexample=' + ('-javaagent:ares-agent.jar'))\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs(['-Xmx1g', '-javaagent:ares-agent.jar'])\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:ares-agent.jar' + '=debug'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-javaagent:ares-agent.jar'.replace('ares', 'jacoco')\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs('-Xmx1g', \"-javaagent:ares-agent.jar\".toString())\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs = [\n        '-Xmx1g',\n        '-javaagent:ares-agent.jar'\n    ]\n}\n")))
                .isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs((['-javaagent:ares-agent.jar']))\n}\n"))).isTrue();
        // A list whose value is transformed, also on the next line, passes other arguments.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs(['-javaagent:ares-agent.jar'].collect { '-Dexample=' + it })\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs = ['-javaagent:ares-agent.jar']\n        .collect { '-Dexample=' + it }\n}\n")))
                .isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs(['-javaagent:ares-agent.jar'] - ['-javaagent:ares-agent.jar'])\n}\n"))).isFalse();
        // A list in a list or next to other arguments passes its text, and a list right after the name reads an element of the arguments.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs([['-javaagent:ares-agent.jar']])\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs(['-javaagent:ares-agent.jar'], '-Xmx1g')\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs((['-javaagent:ares-agent.jar']), '-Xmx1g')\n}\n"))).isFalse();
        // Parentheses around a later argument group it like those around the first.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs('-Xmx1g', ('-javaagent:ares-agent.jar'))\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs('-Xmx1g', ['-javaagent:ares-agent.jar'])\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs('-Xmx1g', (['-javaagent:ares-agent.jar']))\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs(((['-javaagent:ares-agent.jar'])))\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs ['-javaagent:ares-agent.jar']\n}\n"))).isFalse();
        String maven = mavenTemplate();
        String inValue = maven.replace("\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"",
                "\"-Dagent.example=-javaagent:${project.build.directory}/ares/ares-agent.jar\"");
        assertThat(inValue).isNotEqualTo(maven);
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inValue))).isFalse();
        // Surefire splits the argLine at whitespace outside quotes, so a quoted value with an option after whitespace is a single system property.
        String quotedValue = maven.replace("\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"",
                "\"-Dexample=some -javaagent:${project.build.directory}/ares/ares-agent.jar\"");
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(quotedValue))).isFalse();
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(quotedValue.replace("\"-Dexample=some", "&quot;-Dexample=some").replace("ares-agent.jar\"", "ares-agent.jar&quot;")))).isFalse();
        // Quotes around the option itself, also as entities or single quotes, keep it an option.
        String agent = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, "&quot;-javaagent:${project.build.directory}/ares/ares-agent.jar&quot;")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, "'-javaagent:${project.build.directory}/ares/ares-agent.jar'")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace(agent, "-javaagent:${project.build.directory}/ares/ares-agent.jar")))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "'-javaagent:${agentJar.singleFile.absolutePath}'", "'''-javaagent:${agentJar.singleFile.absolutePath}'''",
            "\"-javaagent:\\${agentJar.singleFile.absolutePath}\"", "\"-javaagent:\\\\\\${agentJar.singleFile.absolutePath}\"" })
    void anAgentWhosePlaceholderGroovyDoesNotInterpolateIsNoAresAgent(String agent) throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String interpolated = "\"-javaagent:${agentJar.singleFile.absolutePath}\"";
        assertThat(gradle).contains(interpolated);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle))).isTrue();

        // A single-quoted string interpolates nothing, and an escaped dollar sign stays as it is, so the JVM looks for a file named like the placeholder.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(interpolated, agent)))).isFalse();
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String named = "test {\n    jvmArgs \"-javaagent:${libsDir}/ares-agent.jar\"\n}\n";
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + named))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + named.replace("\"-javaagent:${libsDir}/ares-agent.jar\"", "'-javaagent:${libsDir}/ares-agent.jar'"))))
                .isFalse();
    }

    @Test
    void anArgumentProviderPassesOnlyTheArgumentsItsAsArgumentsReturns() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String arguments = "Iterable<String> asArguments() {\n        [\n                \"-javaagent:${agentJar.singleFile.absolutePath}\".toString(),";
        assertThat(gradle).contains(arguments);

        assertThat(
                AresAgentDetection.attachesAresAgent(gradle(gradle.replace("Iterable<String> asArguments() {\n        [", "Iterable<String> asArguments() {\n        return ["))))
                .isTrue();
        // The agent in another method of the provider is not passed to the tests.
        String otherMethod = gradle.replace(arguments,
                "String example() {\n        \"-javaagent:${agentJar.singleFile.absolutePath}\".toString()\n    }\n\n    Iterable<String> asArguments() {\n        [");
        assertThat(AresAgentDetection.attachesAresAgent(gradle(otherMethod))).isFalse();
        // Artemis cannot tell which value asArguments returns when it computes it in several statements, or when the provider inherits it.
        String severalStatements = gradle.replace("Iterable<String> asArguments() {\n        [", "Iterable<String> asArguments() {\n        def unused = []\n        [");
        assertThat(AresAgentDetection.attachesAresAgent(gradle(severalStatements))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace("Iterable<String> asArguments()", "Iterable<String> otherArguments()")))).isFalse();
        // Brackets in a string of the arguments are text, so the agent after them is still found.
        String bracketsInString = gradle.replace("Iterable<String> asArguments() {\n        [", "Iterable<String> asArguments() {\n        [\n                '-Dlabel=))}',");
        assertThat(AresAgentDetection.attachesAresAgent(gradle(bracketsInString))).isTrue();
    }

    @Test
    void aGradleAgentCountsOnlyInTheConfigurationOfTheTestTasks() throws IOException {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String call = "jvmArgs '-javaagent:ares-agent.jar'";

        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "tasks.named('test') {\n    " + call + "\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "tasks.withType(Test)\n    .configureEach {\n    " + call + "\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test." + call + "\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    try {\n        " + call + "\n    } finally {\n    }\n}\n"))).isTrue();
        // The parameter of a closure stands for the task the closure configures.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "tasks.withType(Test).configureEach { Test task ->\n    task." + call + "\n}\n"))).isTrue();
        // A method or a closure in a variable may never run, and another task does not run the tests.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def configureUnusedAgent() {\n    " + call + "\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def configureAgent() {\n    test {\n        " + call + "\n    }\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def configureAgent = {\n    " + call + "\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def configureAgent()\n{\n    test {\n        " + call + "\n    }\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "tasks.register('run', JavaExec) {\n    " + call + "\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + call + "\n"))).isFalse();
        // The same holds for the registration of the argument provider of the template.
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String registration = "tasks.withType(Test).configureEach {\n    jvmArgumentProviders.add(aresJvmArguments)\n}";
        assertThat(gradle).contains(registration);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "def registerAres() {\n    " + registration + "\n}")))).isFalse();
    }

    @Test
    void aCallThatMayNotRunAttachesNoAgent() throws IOException {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String call = "jvmArgs '-javaagent:ares-agent.jar'";

        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (false) {\n        " + call + "\n    }\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (project.hasProperty('ares')) {\n    } else {\n        " + call + "\n    }\n}\n")))
                .isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    [].each {\n        " + call + "\n    }\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    for (flag in []) {\n        " + call + "\n    }\n}\n"))).isFalse();
        // The brace may stand on a line of its own.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (false)\n    {\n        " + call + "\n    }\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    useJUnitPlatform()\n    if (false)\n\n    {\n        " + call + "\n    }\n}\n")))
                .isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test\n{\n    " + call + "\n}\n"))).isTrue();
        // A parenthesis in a string does not change where the header of a block starts.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    useJUnitPlatform()\n    if (')' == 'x') {\n        " + call + "\n    }\n}\n"))).isFalse();
        // A condition may also span several lines.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (\n        false\n    ) {\n        " + call + "\n    }\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (project.hasProperty(\n        'ares')) {\n        " + call + "\n    }\n}\n")))
                .isFalse();
        // A condition whose parentheses span several lines applies to the statement after it as well, unlike a call over several lines.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (\n        false\n    )\n        " + call + "\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    systemProperty(\n        'a', 'b'\n    )\n    " + call + "\n}\n"))).isTrue();
        // Without braces, the condition may stand before the call or on the line before it, or the call may be an operand of a condition.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (project.hasProperty('ares')) " + call + "\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    if (project.hasProperty('ares'))\n        " + call + "\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    project.hasProperty('ares') && " + call + "\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs project.hasProperty('ares') ? '-javaagent:ares-agent.jar' : '-Dx=y'\n}\n")))
                .isFalse();
        // A question mark or an operator within a string is no condition.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dquery=a?b&&c', '-javaagent:ares-agent.jar'\n}\n"))).isTrue();
        // The same holds for the registration of the argument provider of the template, and for the value its asArguments returns.
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String registration = "jvmArgumentProviders.add(aresJvmArguments)";
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "if (project.hasProperty('ares')) {\n        " + registration + "\n    }")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "if (\n        false\n    )\n        " + registration)))).isFalse();
        String arguments = "Iterable<String> asArguments() {\n        [";
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(arguments, "Iterable<String> asArguments() {\n        System.getenv('ARES') == null ? [] : ["))))
                .isFalse();
    }

    @Test
    void removingTheArgumentProvidersRemovesTheAgent() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String registration = "jvmArgumentProviders.add(aresJvmArguments)";
        assertThat(gradle).contains(registration);

        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, registration + "\n    jvmArgumentProviders.clear()")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntest {\n    jvmArgumentProviders.removeIf { true }\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntest {\n    getJvmArgumentProviders().clear()\n}\n"))).isFalse();
        // A variable that another assignment gives a different provider may hold that one when it is registered.
        String registrationBlock = "tasks.withType(Test).configureEach {";
        assertThat(gradle).contains(registrationBlock);
        assertThat(AresAgentDetection
                .attachesAresAgent(gradle(gradle.replace(registrationBlock, "aresJvmArguments = { -> [] } as CommandLineArgumentProvider\n" + registrationBlock)))).isFalse();
        // Even a removal that may not run may remove the agent.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntest {\n    if (project.hasProperty('plain')) {\n        jvmArgumentProviders.clear()\n    }\n}\n")))
                .isFalse();
        // An action of the task runs when the task executes, too late for the JVM of the tests.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "doLast {\n        " + registration + "\n    }")))).isFalse();
        // A registration after the removal attaches the agent again.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "jvmArgumentProviders.clear()\n    " + registration)))).isTrue();
    }

    @Test
    void onlyARegistrationOfAProviderInstancePassesItsArguments() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String registration = "jvmArgumentProviders.add(aresJvmArguments)";
        String instance = "def aresJvmArguments = objects.newInstance(AresJvmArguments)";
        assertThat(gradle).contains(registration, instance);

        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "jvmArgumentProviders.addAll([\n        aresJvmArguments\n    ])")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "jvmArgumentProviders << aresJvmArguments")))).isTrue();
        // Only the instance that the build file configures receives the agent file; a new instance of the same class, or another variable that holds one,
        // passes an empty file.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "jvmArgumentProviders.add(objects.newInstance(AresJvmArguments))")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(instance, instance + "\ndef freshJvmArguments = objects.newInstance(AresJvmArguments)")
                .replace(registration, "jvmArgumentProviders.add(freshJvmArguments)")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(instance, instance + "\ndef freshJvmArguments = objects.newInstance(AresJvmArguments)")
                .replace("aresJvmArguments.agentJar.from", "freshJvmArguments.agentJar.from").replace(registration, "jvmArgumentProviders.add(freshJvmArguments)")))).isTrue();
        // A variable that is given a new instance again after the setup of the file holds an instance whose file nobody set up.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "aresJvmArguments = objects.newInstance(AresJvmArguments)\n    " + registration))))
                .isFalse();
        // A provider whose argument changes the path of the file passes another file.
        assertThat(gradle).contains("${agentJar.singleFile.absolutePath}");
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace("${agentJar.singleFile.absolutePath}", "${agentJar.singleFile.absolutePath}.bak")))).isFalse();
        // The setup of the file has to run: under a condition, or in a method that may never be called, it leaves the file of the instance empty.
        String setup = "aresJvmArguments.agentJar.from(configurations.aresAgent)";
        assertThat(gradle).contains(setup);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(setup, "if (false) {\n    " + setup + "\n}")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(setup, "if (false)\n    " + setup)))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(setup, "def setUpAgent() {\n    " + setup + "\n}")))).isFalse();
        // A filtered or transformed value may hold no provider, and add takes a list as a single element.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "jvmArgumentProviders.addAll([aresJvmArguments].findAll { false })")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "jvmArgumentProviders.add([aresJvmArguments].find { false })")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "jvmArgumentProviders.add([aresJvmArguments])")))).isFalse();
        // The same holds for the value of the variable.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(instance, "def aresJvmArguments = [objects.newInstance(AresJvmArguments)].findAll { false }[0]"))))
                .isFalse();
    }

    @Test
    void aLaterReplacementOfTheJvmArgumentsRemovesTheAgent() throws IOException {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String call = "jvmArgs '-javaagent:ares-agent.jar'";

        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n    setJvmArgs([])\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n    jvmArgs = ['-Dfile.encoding=UTF-8']\n}\n"))).isFalse();
        // Arguments set after the replacement, or added to the arguments, keep the agent.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    setJvmArgs([])\n    " + call + "\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs = ['-javaagent:ares-agent.jar']\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n    jvmArgs += ['-Dfile.encoding=UTF-8']\n}\n"))).isTrue();
        // Another program in place of the JVM may start the tests without the agent, but a process the build runs itself, or another task, does not count.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n    executable = '/opt/wrapper.sh'\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\nexec {\n    executable 'git'\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\ntasks.register('lint', Exec) {\n    executable 'lint'\n}\n"))).isTrue();
        // A compound assignment other than += may remove arguments.
        assertThat(
                AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs = ['-javaagent:ares-agent.jar']\n    jvmArgs -= ['-javaagent:ares-agent.jar']\n}\n")))
                .isFalse();
        // A method called on the arguments may change them.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n    jvmArgs.clear()\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n    getJvmArgs().clear()\n}\n"))).isFalse();
        // A variable of the same name is no call.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "def jvmArgs = []\ntest {\n    " + call + "\n}\n"))).isTrue();
        // setJvmArgs keeps the argument providers of the template, but setAllJvmArgs replaces them as well.
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String testBlock = "test {\n    defaultCharacterEncoding = 'UTF-8'";
        assertThat(gradle).contains(testBlock);
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(testBlock, testBlock + "\n    setJvmArgs([])")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(testBlock, testBlock + "\n    setAllJvmArgs([])")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(testBlock, testBlock + "\n    allJvmArgs = []")))).isFalse();
    }

    @Test
    void everyTestTaskNeedsTheAgent() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);
        String structuralTests = "tasks.register('structuralTests', Test) {";
        assertThat(gradle).contains(structuralTests);
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";
        String call = "jvmArgs '-javaagent:ares-agent.jar'";

        // Artemis runs the tasks of sequential test runs instead of test; Gradle configures them after every test task, wherever their block stands.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(structuralTests, structuralTests + "\n    jvmArgumentProviders.clear()")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\nbehaviorTests {\n    jvmArgumentProviders.clear()\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntasks.named('behaviorTests') {\n    jvmArgumentProviders.clear()\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntasks.named('behaviorTests').get().jvmArgumentProviders.clear()\n"))).isFalse();
        String registration = "tasks.withType(Test).configureEach {";
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle.replace(registration, "task early(type: Test) {\n    jvmArgumentProviders.clear()\n}\n\n" + registration))))
                .isFalse();
        // Each test task needs its own agent if not every one receives it.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\ntasks.register('structuralTests', Test)\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\ntasks.register('structuralTests', Test) {\n    " + call + "\n}\n")))
                .isTrue();
        // A quoted name may contain characters a Groovy name cannot, both where the task is registered and where it is referenced.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\ntasks.register('integration-test', Test) {\n    " + call + "\n}\n")))
                .isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(
                gradle(dependency + "test {\n    " + call + "\n}\ntasks.register('integration-test', Test)\ntasks.named('integration-test') {\n    " + call + "\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\ntasks.register('integration-test', Test)\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "tasks.withType(Test) {\n    " + call + "\n}\ntask structuralTests(type: Test) {\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\ntasks.create(name: 'structuralTests', type: Test)\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\ntask(name: 'structuralTests', type: Test)\n"))).isFalse();
        // A test task whose name Artemis cannot tell, or whose type extends Test, needs the agent as well.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    " + call + "\n}\n['slow'].each { name -> tasks.register(name, Test) }\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "tasks.withType(Test) {\n    " + call + "\n}\n['slow'].each { name -> tasks.register(name, Test) }\n")))
                .isTrue();
        assertThat(AresAgentDetection
                .attachesAresAgent(gradle(gradle + "\nclass SlowTest extends Test {\n}\n\ntasks.register('slow', SlowTest) {\n    jvmArgumentProviders.clear()\n}\n"))).isFalse();
    }

    @Test
    void aRemovalFromTasksArtemisCannotTellRemovesTheAgent() throws IOException {
        String gradle = Files.readString(TEMPLATES.resolve("test/gradle/projectTemplate/build.gradle"), StandardCharsets.UTF_8);

        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ndef plain(task) {\n    task.jvmArgumentProviders.clear()\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntasks.configureEach {\n    jvmArgumentProviders.clear()\n}\n"))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntasks.matching { it.name.endsWith('Tests') }.configureEach {\n    jvmArgumentProviders.clear()\n}\n")))
                .isFalse();
        assertThat(
                AresAgentDetection.attachesAresAgent(gradle(gradle + "\ngradle.taskGraph.whenReady { graph ->\n    graph.allTasks.each { it.jvmArgumentProviders.clear() }\n}\n")))
                .isFalse();
        // The arguments of a task that runs no tests do not count.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ncompileJava {\n    options.forkOptions.jvmArgs = ['-Xmx1g']\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntasks.register('run', JavaExec) {\n    jvmArgs = []\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(gradle + "\ntasks.named('run') {\n    setJvmArgs([])\n}\n"))).isTrue();
    }

    @Test
    void aSemicolonInAStringDoesNotEndTheArguments() {
        String dependency = "dependencies {\n    aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"\n}\n";

        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dseparator=;', '-javaagent:ares-agent.jar'\n}\n"))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs \"-Dseparator=\\\";\", '-javaagent:ares-agent.jar'\n}\n"))).isTrue();
        // A semicolon outside a string still ends the statement, so the agent after it is no argument of jvmArgs.
        assertThat(AresAgentDetection.attachesAresAgent(gradle(dependency + "test {\n    jvmArgs '-Dseparator=x'; def unused = '-javaagent:ares-agent.jar'\n}\n"))).isFalse();
    }

    @Test
    void everySurefireExecutionThatRunsTestsNeedsTheAgent() throws IOException {
        String maven = mavenTemplate();
        String withoutAgent = "<configuration><argLine>-Dfile.encoding=UTF-8</argLine></configuration>";

        // A second execution with its own argLine runs its tests without Ares.
        assertThat(AresAgentDetection.attachesAresAgent(
                mavenBuild(inSurefirePlugin(maven, "<executions><execution><id>policy-tests</id><goals><goal>test</goal></goals>" + withoutAgent + "</execution></executions>"))))
                .isFalse();
        // An execution that binds no goal of Surefire, e.g. one without goals, runs no tests, so only the default execution counts.
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inSurefirePlugin(maven, "<executions><execution><id>policy-tests</id>" + withoutAgent + "</execution></executions>")))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(
                mavenBuild(inSurefirePlugin(maven, "<executions><execution><id>policy-tests</id><goals><goal>help</goal></goals>" + withoutAgent + "</execution></executions>"))))
                .isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(
                inSurefirePlugin(maven, "<executions><execution><id>policy-tests</id><goals><goal>${surefire.goal}</goal></goals>" + withoutAgent + "</execution></executions>"))))
                .isFalse();
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inSurefirePlugin(maven, "<executions><execution><id>default-test</id>" + withoutAgent + "</execution></executions>")))).isFalse();
        // An execution without an argLine of its own takes the one of the plugin, and one that runs no tests does not count.
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inSurefirePlugin(maven, "<executions><execution><id>policy-tests</id><goals><goal>test</goal></goals></execution></executions>"))))
                .isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(
                inSurefirePlugin(maven, "<executions><execution><id>unused</id><goals><goal>test</goal></goals><phase>none</phase>" + withoutAgent + "</execution></executions>"))))
                .isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, "<executions><execution><id>unused</id><goals><goal>test</goal></goals>"
                + withoutAgent.replace("<argLine>", "<skip>true</skip><argLine>") + "</execution></executions>")))).isTrue();
        // Only a setting of Surefire itself skips the tests or names the execution, not a system property of the same name.
        String skipProperty = "<systemPropertyVariables><skipTests>true</skipTests><id>default-test</id></systemPropertyVariables>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven,
                "<executions><execution><id>default-test</id>" + withoutAgent.replace("</configuration>", skipProperty + "</configuration>") + "</execution></executions>"))))
                .isFalse();
        String agent = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        String withoutPluginAgent = maven.replace(agent, "");
        assertThat(withoutPluginAgent).isNotEqualTo(maven);
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inSurefirePlugin(withoutPluginAgent, "<executions><execution><id>more</id><goals><goal>test</goal></goals><configuration><argLine>"
                        + agent + "</argLine>" + skipProperty + "</configuration></execution></executions>"))))
                .isFalse();
        // The same holds for an argLine: one in the system properties passes nothing to the test JVM.
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inSurefirePlugin(withoutPluginAgent, "<executions><execution><id>default-test</id><configuration><systemPropertyVariables><argLine>"
                        + agent + "</argLine></systemPropertyVariables></configuration></execution></executions>"))))
                .isFalse();
        // Another program in place of the JVM may start the tests without the agent.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefireConfiguration(maven, "<jvm>/opt/wrapper.sh</jvm>")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replace("<properties>", "<properties><jvm>/opt/wrapper.sh</jvm>")))).isFalse();
        // A build whose executions all skip the tests runs none with the agent.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven,
                "<executions><execution><id>default-test</id>" + withoutAgent.replace("<argLine>", "<skipTests>true</skipTests><argLine>") + "</execution></executions>"))))
                .isFalse();
    }

    @Test
    void aConfigurationThatOverridesTheManagedOneDropsItsAgent() throws IOException {
        String maven = mavenTemplate();
        int surefire = maven.indexOf("<artifactId>maven-surefire-plugin</artifactId>");
        int start = maven.lastIndexOf("<plugin>", surefire);
        int end = maven.indexOf("</plugin>", surefire) + "</plugin>".length();
        String managed = maven.substring(0, start) + maven.substring(end);
        managed = managed.replaceFirst("<build>", Matcher.quoteReplacement("<build><pluginManagement><plugins>" + maven.substring(start, end) + "</plugins></pluginManagement>"));
        assertThat(surefire).isNotNegative();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(managed))).isTrue();

        String applied = "<plugin><artifactId>maven-surefire-plugin</artifactId><configuration%s><includes><include>**/*Test.java</include></includes></configuration></plugin>";
        int plugins = managed.indexOf("<plugins>", managed.indexOf("</pluginManagement>"));
        String merged = managed.substring(0, plugins + "<plugins>".length()) + applied.formatted("") + managed.substring(plugins + "<plugins>".length());
        String overriding = managed.substring(0, plugins + "<plugins>".length()) + applied.formatted(" combine.self=\"override\"")
                + managed.substring(plugins + "<plugins>".length());
        // A declaration the build uses is merged into the managed one, unless its configuration overrides it.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(merged))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(overriding))).isFalse();
    }

    @Test
    void anExecutionThatOverridesTheConfigurationOfThePluginNeedsItsOwnAgent() throws IOException {
        String maven = mavenTemplate();
        int start = maven.indexOf("<argLine>\n");
        String argLine = maven.substring(start, maven.indexOf("</argLine>", start) + "</argLine>".length());
        assertThat(argLine).contains("ares-agent.jar");

        // With combine.self="override", the execution does not inherit the argLine of the plugin but only the argLine property, which is empty in the template.
        String overriding = "<executions><execution><id>%s</id><goals><goal>test</goal></goals><configuration combine.self=\"override\"><includes><include>**/*Test.java</include></includes></configuration>"
                + "</execution></executions>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, overriding.formatted("policy-tests"))))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven, overriding.formatted("default-test"))))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(
                mavenBuild(inSurefirePlugin(maven, "<executions><execution><id>policy-tests</id><goals><goal>test</goal></goals><configuration combine.self=\"override\">" + argLine
                        + "</configuration></execution></executions>"))))
                .isTrue();
        // An argLine property with the agent still reaches an execution that overrides the configuration of the plugin.
        String agentInProperty = maven.replace("<argLine></argLine>", "<argLine>-javaagent:${project.build.directory}/ares/ares-agent.jar</argLine>");
        assertThat(agentInProperty).isNotEqualTo(maven);
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(agentInProperty,
                "<executions><execution><id>policy-tests</id><goals><goal>test</goal></goals><configuration combine.self=\"override\"/></execution></executions>")))).isTrue();
    }

    @Test
    void aForkCountCountsWithTheValueOfItsPropertyAndOnlyForSurefire() throws IOException {
        String maven = mavenTemplate();
        String referenced = inSurefireConfiguration(maven, "<forkCount>${test.forks}</forkCount>");

        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(referenced.replaceFirst("<properties>", "<properties><test.forks>0</test.forks>")))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(referenced.replaceFirst("<properties>", "<properties><test.forks>1</test.forks>")))).isTrue();
        // Without a value, Artemis cannot tell whether Surefire forks.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(referenced))).isFalse();
        // The forkCount of an execution of Surefire counts as well.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inSurefirePlugin(maven,
                "<executions><execution><id>policy-tests</id><goals><goal>test</goal></goals><configuration><forkCount>0</forkCount></configuration></execution></executions>"))))
                .isFalse();
        // A forkCount of 1 in another execution does not change the forkCount property of 0, with which the default execution runs the tests in Maven's JVM.
        String inProcessByProperty = maven.replaceFirst("<properties>", "<properties><forkCount>0</forkCount>");
        String forkingExecution = "<execution><id>%s</id><goals><goal>test</goal></goals><configuration><forkCount>1</forkCount></configuration></execution>";
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(inProcessByProperty))).isFalse();
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inSurefirePlugin(inProcessByProperty, "<executions>" + forkingExecution.formatted("policy-tests") + "</executions>")))).isFalse();
        assertThat(AresAgentDetection
                .attachesAresAgent(mavenBuild(inSurefirePlugin(inProcessByProperty, "<executions>" + forkingExecution.formatted("default-test") + "</executions>")))).isTrue();
        // The forkCount of Failsafe does not change how Surefire runs the tests.
        String failsafe = "<artifactId>maven-failsafe-plugin</artifactId><configuration><forkCount>0</forkCount></configuration></plugin><plugin>";
        String failsafeInProcess = maven.replace("<artifactId>maven-surefire-plugin</artifactId>", failsafe + "<artifactId>maven-surefire-plugin</artifactId>");
        assertThat(failsafeInProcess).isNotEqualTo(maven);
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(failsafeInProcess))).isTrue();
    }

    @Test
    void doesNotTellTheAgentOfSurefireDeclaredTwiceInTheSameSection() throws IOException {
        String maven = mavenTemplate();
        String agentDeclaration = maven.substring(maven.lastIndexOf("<plugin>", maven.indexOf("<artifactId>maven-surefire-plugin</artifactId>")),
                maven.indexOf("</plugin>", maven.indexOf("<artifactId>maven-surefire-plugin</artifactId>")) + "</plugin>".length());
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven))).isTrue();

        // Even a second copy of the declaration that passes the agent leaves open which one Maven applies.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(beforeSurefirePlugin(maven, agentDeclaration)))).isFalse();
        // The argLine of the applied declaration, which attaches the agent, replaces a managed argLine that does not, like Maven merges them.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replaceFirst("<build>",
                Matcher.quoteReplacement(
                        "<build><pluginManagement><plugins><plugin><artifactId>maven-surefire-plugin</artifactId><configuration><argLine>-Dfile.encoding=UTF-8</argLine>"
                                + "</configuration></plugin></plugins></pluginManagement>")))))
                .isTrue();
        // A managed declaration besides the applied one is no duplicate.
        assertThat(AresAgentDetection.attachesAresAgent(mavenBuild(maven.replaceFirst("<build>",
                Matcher.quoteReplacement("<build><pluginManagement><plugins><plugin><artifactId>maven-surefire-plugin</artifactId></plugin></plugins></pluginManagement>")))))
                .isTrue();
    }
}

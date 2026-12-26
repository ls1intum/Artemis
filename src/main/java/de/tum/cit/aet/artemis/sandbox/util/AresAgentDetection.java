package de.tum.cit.aet.artemis.sandbox.util;

import java.util.regex.Pattern;

import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;

/**
 * Detects whether the build of a tests repository attaches the Ares agent to the JVM of its tests, which Ares needs to enforce a policy whose language
 * configuration uses {@code INSTRUMENTATION}, e.g. to scan the libraries students use.
 */
public final class AresAgentDetection {

    /** The Ares agent as a Gradle dependency, e.g. {@code "de.tum.cit.ase:ares:${aresVersion}:agent"}, or as the file the Maven templates copy it to. */
    private static final Pattern ARES_AGENT = Pattern.compile("de\\.tum\\.cit\\.ase:ares:[^'\"\\s]++(?<=:agent)|ares-agent\\.jar");

    private AresAgentDetection() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Whether the build file names a {@code -javaagent} option and the Ares agent outside comments, like the build files of the Artemis templates. This does
     * not evaluate the build: if it wrongly finds the agent, Ares refuses to run the tests and names the missing agent in the build result.
     *
     * @param buildFiles the build files that the exercise runs, see {@link BuildFiles#ranBy}
     * @return whether the build file of the build tool attaches the Ares agent
     */
    public static boolean attachesAresAgent(BuildFiles buildFiles) {
        String gradleBuild = buildFiles.gradleBuild();
        String mavenPom = buildFiles.mavenPom();
        boolean maven = TestRepositoryFiles.detectBuildTool(buildFiles).map(BuildTool.MAVEN::equals).orElse(gradleBuild == null);
        String buildFile = maven ? mavenPom : gradleBuild;
        if (buildFile == null) {
            return false;
        }
        String code = BuildFileSyntax.withoutMarked(buildFile, maven ? BuildFileSyntax.mavenCommentsAndCdata(buildFile) : GradleStringSyntax.comments(buildFile));
        return code.contains("-javaagent:") && ARES_AGENT.matcher(code).find();
    }
}

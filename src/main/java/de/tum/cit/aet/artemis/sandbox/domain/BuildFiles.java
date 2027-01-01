package de.tum.cit.aet.artemis.sandbox.domain;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.programming.domain.ProjectType;

/**
 * The build files at the root of the tests repository, as far as they exist.
 *
 * @param gradleBuild content of {@code build.gradle}
 * @param mavenPom    content of {@code pom.xml}
 */
public record BuildFiles(@Nullable String gradleBuild, @Nullable String mavenPom) {

    /**
     * The build file that the exercise runs, which its project type decides, e.g. only the {@code pom.xml} of a Maven exercise, although the repository
     * keeps a {@code build.gradle} as well.
     *
     * @param projectType the project type of the exercise; null for an exercise created before Artemis had project types, which is a Maven project, see
     *                        {@link ProjectType#isMavenProject(ProjectType)}
     * @return the build files of the build tool of the project type; all of them for another project type
     */
    public BuildFiles ranBy(@Nullable ProjectType projectType) {
        if (ProjectType.isMavenProject(projectType)) {
            return new BuildFiles(null, mavenPom);
        }
        if (projectType != null && projectType.isGradle()) {
            return new BuildFiles(gradleBuild, null);
        }
        return this;
    }
}

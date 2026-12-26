package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.buildagent.dto.DownloadGroupDTO;

/**
 * The paths are the ones a build of the Artemis Java image added to its container, see the real runs in the pull request: a Gradle wrapper of a version that the image does not
 * cache, pip, npm and apt installs.
 */
class DownloadedDependencyClassifierTest {

    @Test
    void namesTheGradleDistributionAndTheLibrariesOfAnUncachedWrapper() {
        var groups = DownloadedDependencyClassifier
                .classify(List.of("/root/.gradle/wrapper/dists/gradle-9.8.1-bin", "/root/.gradle/wrapper/dists/gradle-9.8.1-bin/a2l6ltp3k1vth6lwipzm5p2jp",
                        "/root/.gradle/wrapper/dists/gradle-9.8.1-bin/a2l6ltp3k1vth6lwipzm5p2jp/gradle-9.8.1/lib/gradle-core.jar", "/root/.gradle/caches/9.8.1",
                        "/root/.gradle/caches/9.8.1/fileContent", "/root/.gradle/caches/modules-2/files-2.1/de.tum.cit.ase/ares/2.2.2",
                        "/root/.gradle/caches/modules-2/files-2.1/de.tum.cit.ase/ares/2.2.2/3f46257f/ares-2.2.2.pom",
                        "/root/.gradle/caches/modules-2/files-2.1/org.jctools/jctools-core/4.0.7", "/root/.gradle/caches/modules-2/files-2.1/ch.qos.logback/logback-classic/1.6.8",
                        "/root/.m2/settings-docker.xml"));

        assertThat(groups).containsExactly(new DownloadGroupDTO("GRADLE_DISTRIBUTION", 1, List.of("Gradle 9.8.1")),
                new DownloadGroupDTO("GRADLE_DEPENDENCY", 3, List.of("de.tum.cit.ase:ares:2.2.2", "ch.qos.logback:logback-classic:1.6.8", "org.jctools:jctools-core:4.0.7")));
    }

    @Test
    void findsNothingInABuildThatDownloadedNothing() {
        var groups = DownloadedDependencyClassifier.classify(List.of("/tmp/hsperfdata_root/264", "/root/.gradle/daemon/9.8.0", "/root/.gradle/caches/journal-1/file-access.bin",
                "/root/.gradle/caches/modules-2/metadata-2.107/module-metadata.bin", "/var/tmp/testing-dir/assignment/build/classes/java/main/Main.class"));

        assertThat(groups).isEmpty();
    }

    @Test
    void namesMavenLibrariesWithTheirNestedGroup() {
        var groups = DownloadedDependencyClassifier.classify(List.of("/root/.m2/repository/de/tum/cit/ase/ares/2.2.2",
                "/root/.m2/repository/de/tum/cit/ase/ares/2.2.2/ares-2.2.2.jar", "/root/.m2/repository/de/tum/cit/ase/ares/2.2.2/ares-2.2.2.pom",
                "/root/.m2/repository/org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar", "/root/.m2/copy_reference_file.log"));

        assertThat(groups).containsExactly(new DownloadGroupDTO("MAVEN_DEPENDENCY", 2, List.of("de.tum.cit.ase:ares:2.2.2", "org.apache.commons:commons-lang3:3.18.0")));
    }

    @Test
    void namesPipPackagesWithTheirVersion() {
        var groups = DownloadedDependencyClassifier.classify(List.of("/usr/local/lib/python3.12/site-packages/requests-2.34.2.dist-info",
                "/usr/local/lib/python3.12/site-packages/requests", "/usr/local/lib/python3.12/site-packages/charset_normalizer-3.5.3.dist-info"));

        assertThat(groups).containsExactly(new DownloadGroupDTO("PIP_PACKAGE", 2, List.of("charset_normalizer 3.5.3", "requests 2.34.2")));
    }

    @Test
    void countsTheNpmPackagesThatWereFetchedIntoTheCache() {
        var groups = DownloadedDependencyClassifier.classify(List.of("/root/.npm/_cacache", "/root/.npm/_cacache/content-v2", "/root/.npm/_cacache/content-v2/sha512/3a",
                "/root/.npm/_cacache/content-v2/sha512/3a/15", "/root/.npm/_cacache/content-v2/sha512/3a/15/6cfd58", "/root/.npm/_cacache/content-v2/sha512/b0/7e/91c2d4",
                "/root/.npm/_cacache/index-v5/aa/bb/cc", "/var/tmp/x/node_modules", "/var/tmp/x/node_modules/left-pad"));

        assertThat(groups).containsExactly(new DownloadGroupDTO("NPM_PACKAGE", 2, List.of()));
    }

    @Test
    void doesNotNameNpmPackagesWhenOnlySomeWereFetched() {
        // node_modules holds the packages of the image and the fetched ones alike, so it cannot name what was downloaded
        var groups = DownloadedDependencyClassifier.classify(List.of("/var/tmp/x/node_modules/from-image", "/var/tmp/x/node_modules/fetched", "/var/tmp/x/node_modules/@types/node",
                "/root/.npm/_cacache/content-v2/sha512/3a/15/6cfd58"));

        assertThat(groups).containsExactly(new DownloadGroupDTO("NPM_PACKAGE", 1, List.of()));
    }

    @Test
    void doesNotCountNpmPackagesThatWereInstalledFromTheCacheOfTheImage() {
        var groups = DownloadedDependencyClassifier.classify(List.of("/var/tmp/x/node_modules", "/var/tmp/x/node_modules/left-pad", "/var/tmp/x/node_modules/@types/node"));

        assertThat(groups).isEmpty();
    }

    @Test
    void recognizesFilesThatWereAddedBelowADirectoryTheImageAlreadyHolds() {
        // Docker reports a directory of the image as changed, which is left out, and only names what was added below it.
        var groups = DownloadedDependencyClassifier.classify(List.of("/root/.gradle/caches/modules-2/files-2.1/com.google.guava/guava/33.4.0/ab12cd/guava-33.4.0.jar",
                "/root/.gradle/wrapper/dists/gradle-9.8.1-bin/a2l6ltp3k1vth6lwipzm5p2jp/gradle-9.8.1"));

        assertThat(groups).containsExactly(new DownloadGroupDTO("GRADLE_DISTRIBUTION", 1, List.of("Gradle 9.8.1")),
                new DownloadGroupDTO("GRADLE_DEPENDENCY", 1, List.of("com.google.guava:guava:33.4.0")));
    }

    @Test
    void namesAptPackagesWithoutTheArchitectureSuffix() {
        var groups = DownloadedDependencyClassifier.classify(
                List.of("/var/lib/dpkg/info/cowsay.list", "/var/lib/dpkg/info/libperl5.38t64:arm64.list", "/var/lib/dpkg/info/perl.list", "/var/lib/dpkg/info/perl.md5sums"));

        assertThat(groups).containsExactly(new DownloadGroupDTO("APT_PACKAGE", 3, List.of("cowsay", "libperl5.38t64", "perl")));
    }

    @Test
    void listsAtMostFiveExamplesAndKeepsTheCount() {
        var paths = List.of("a", "b", "c", "d", "e", "f", "g").stream().map(name -> "/root/.gradle/caches/modules-2/files-2.1/org.example/" + name + "/1.0").toList();

        var group = DownloadedDependencyClassifier.classify(paths).getFirst();

        assertThat(group.count()).isEqualTo(7);
        assertThat(group.examples()).hasSize(5);
    }

    @Test
    void reportsSeveralKindsInTheOrderOfTheKinds() {
        var groups = DownloadedDependencyClassifier.classify(List.of("/var/lib/dpkg/info/cowsay.list", "/root/.gradle/wrapper/dists/gradle-8.14-all"));

        assertThat(groups).extracting(DownloadGroupDTO::kind).containsExactly("GRADLE_DISTRIBUTION", "APT_PACKAGE");
        assertThat(groups.getFirst().examples()).containsExactly("Gradle 8.14");
    }
}

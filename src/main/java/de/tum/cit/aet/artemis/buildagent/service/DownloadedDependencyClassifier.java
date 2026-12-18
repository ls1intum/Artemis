package de.tum.cit.aet.artemis.buildagent.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.tum.cit.aet.artemis.buildagent.dto.DownloadGroupDTO;
import de.tum.cit.aet.artemis.buildagent.dto.DownloadKind;

/**
 * Tells which dependencies a build downloaded, from the files that the build added to its container.
 * <p>
 * A build container starts from the Docker image, so every file that the build adds in the place where a package manager keeps what it downloads was not in the image.
 * That holds whatever the build script prints, and it names the remedy: a Gradle distribution is fixed in the Gradle wrapper, libraries in the build file, and so on.
 */
public final class DownloadedDependencyClassifier {

    private static final int MAX_EXAMPLES = 5;

    /**
     * The wrapper keeps one directory per distribution, named after it. What the image already holds is reported as changed, not as added, and is left out, so the files
     * that a build adds below it also show a download.
     */
    private static final Pattern GRADLE_DISTRIBUTION = Pattern.compile(".*/wrapper/dists/gradle-(\\d[^/]*?)-(?:bin|all)(?:/.*)?");

    /** The module cache of Gradle has a directory per group, artifact and version. */
    private static final Pattern GRADLE_DEPENDENCY = Pattern.compile(".*/modules-2/files-2\\.1/([^/]+)/([^/]+)/([^/]+)(?:/.*)?");

    /** The local repository of Maven has the group as nested directories, followed by the artifact and the version. */
    private static final Pattern MAVEN_DEPENDENCY = Pattern.compile(".*/\\.m2/repository/(.+)/([^/]+)/([^/]+)/[^/]+\\.(?:jar|pom)");

    private static final Pattern PIP_PACKAGE = Pattern.compile(".*/(?:site|dist)-packages/([^/]+?)-(\\d[^/]*)\\.dist-info");

    /**
     * What npm fetched. {@code node_modules} alone does not show a download, because {@code npm ci --prefer-offline} fills it from the npm cache of the image, so the packages
     * that were installed from the image and the ones that were fetched cannot be told apart there. The npm cache stores every fetched file as one content file below
     * {@code content-v2/<algorithm>/<two characters>/<two characters>/}, named by its hash. The directories above it are not fetched content.
     */
    private static final Pattern NPM_CACHE_CONTENT_FILE = Pattern.compile(".*/\\.npm/_cacache/content-v2/[^/]+/[^/]+/[^/]+/[^/]+");

    private static final Pattern APT_PACKAGE = Pattern.compile("/var/lib/dpkg/info/([^/:]+)(?::[^/]+)?\\.list");

    private DownloadedDependencyClassifier() {
        // utility class
    }

    /**
     * Groups the downloaded dependencies by kind.
     *
     * @param addedPaths the paths of the files and directories that the build added to its container
     * @return one group for every kind that the paths show, in the order of the kinds, empty if they show none
     */
    public static List<DownloadGroupDTO> classify(List<String> addedPaths) {
        Map<DownloadKind, Set<String>> found = new LinkedHashMap<>();
        for (DownloadKind kind : DownloadKind.values()) {
            found.put(kind, new TreeSet<>(Comparator.comparing((String name) -> !name.startsWith("de.tum.")).thenComparing(Comparator.naturalOrder())));
        }
        int npmFetched = 0;
        for (String path : addedPaths) {
            Matcher matcher;
            if ((matcher = GRADLE_DISTRIBUTION.matcher(path)).matches()) {
                found.get(DownloadKind.GRADLE_DISTRIBUTION).add("Gradle " + matcher.group(1));
            }
            else if ((matcher = GRADLE_DEPENDENCY.matcher(path)).matches()) {
                found.get(DownloadKind.GRADLE_DEPENDENCY).add(matcher.group(1) + ":" + matcher.group(2) + ":" + matcher.group(3));
            }
            else if ((matcher = MAVEN_DEPENDENCY.matcher(path)).matches()) {
                found.get(DownloadKind.MAVEN_DEPENDENCY).add(matcher.group(1).replace('/', '.') + ":" + matcher.group(2) + ":" + matcher.group(3));
            }
            else if ((matcher = PIP_PACKAGE.matcher(path)).matches()) {
                found.get(DownloadKind.PIP_PACKAGE).add(matcher.group(1) + " " + matcher.group(2));
            }
            else if (NPM_CACHE_CONTENT_FILE.matcher(path).matches()) {
                npmFetched++;
            }
            else if ((matcher = APT_PACKAGE.matcher(path)).matches()) {
                found.get(DownloadKind.APT_PACKAGE).add(matcher.group(1));
            }
        }
        List<DownloadGroupDTO> groups = new ArrayList<>();
        for (var entry : found.entrySet()) {
            DownloadKind kind = entry.getKey();
            Set<String> names = entry.getValue();
            if (kind == DownloadKind.NPM_PACKAGE) {
                // The npm cache stores content by its hash, so the fetched packages can be counted but not named
                if (npmFetched > 0) {
                    groups.add(new DownloadGroupDTO(kind.name(), npmFetched, List.of()));
                }
            }
            else if (!names.isEmpty()) {
                groups.add(new DownloadGroupDTO(kind.name(), names.size(), names.stream().limit(MAX_EXAMPLES).toList()));
            }
        }
        return groups;
    }
}

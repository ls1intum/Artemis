package runner

import (
	"cmp"
	"context"
	"encoding/json"
	"log/slog"
	"regexp"
	"slices"
	"strings"
	"time"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// This file finds out what a build has downloaded because the image does not contain it. The
// core warns the instructors about it.

// The limits are the ones of the Java agent.
const (
	downloadTimeout     = 5 * time.Second
	minBytesToClassify  = 1_000_000 // the kinds of a smaller download are not determined
	maxDownloadExamples = 5
)

// measureDownloads reads the received bytes of a running container and what it has added to
// its image. Only template and solution builds are measured, so that student builds do not
// wait for it. The result is nil without a measurement, which never fails the build.
//
// The agent clones the repositories and pulls the image itself. So the container only receives
// what its build script downloads.
func (runner *Runner) measureDownloads(ctx context.Context, id string, repositoryType model.RepositoryType) *model.Downloads {
	if repositoryType != "TEMPLATE" && repositoryType != "SOLUTION" {
		return nil
	}
	ctx, cancel := context.WithTimeout(ctx, downloadTimeout)
	defer cancel()
	stats, err := runner.docker.ContainerStats(ctx, id, client.ContainerStatsOptions{})
	if err != nil {
		slog.Debug("no network statistics", "error", err)
		return nil
	}
	defer stats.Body.Close()
	var usage container.StatsResponse
	if err = json.NewDecoder(stats.Body).Decode(&usage); err != nil || usage.Networks == nil {
		slog.Debug("no network statistics", "error", err)
		return nil
	}
	downloads := &model.Downloads{Groups: []model.DownloadGroup{}}
	for _, network := range usage.Networks {
		downloads.ReceivedBytes += int64(network.RxBytes)
	}
	if downloads.ReceivedBytes < minBytesToClassify {
		return downloads
	}
	diff, err := runner.docker.ContainerDiff(ctx, id, client.ContainerDiffOptions{})
	if err != nil {
		slog.Debug("no list of the added files", "error", err)
		return downloads
	}
	var added []string
	for _, change := range diff.Changes {
		if change.Kind == container.ChangeAdd {
			added = append(added, change.Path)
		}
	}
	downloads.Groups = classifyDownloads(added)
	return downloads
}

// downloadKinds lists where the package managers keep what they download, in the order of the
// Java enum DownloadKind. The name of a dependency consists of the groups of the pattern with
// the separator between them. See DownloadedDependencyClassifier for the reasons behind the
// patterns.
//
// npm stores files by their hash, so its packages can only be counted.
var downloadKinds = []struct {
	kind, prefix, separator string
	path                    *regexp.Regexp
}{
	{"GRADLE_DISTRIBUTION", "Gradle ", "", regexp.MustCompile(`^.*/wrapper/dists/gradle-(\d[^/]*?)-(?:bin|all)(?:/.*)?$`)},
	{"GRADLE_DEPENDENCY", "", ":", regexp.MustCompile(`^.*/modules-2/files-2\.1/([^/]+)/([^/]+)/([^/]+)(?:/.*)?$`)},
	{"MAVEN_DEPENDENCY", "", ":", regexp.MustCompile(`^.*/\.m2/repository/(.+)/([^/]+)/([^/]+)/[^/]+\.(?:jar|pom)$`)},
	{"PIP_PACKAGE", "", " ", regexp.MustCompile(`^.*/(?:site|dist)-packages/([^/]+?)-(\d[^/]*)\.dist-info$`)},
	{"NPM_PACKAGE", "", "", regexp.MustCompile(`^.*/\.npm/_cacache/content-v2/[^/]+/[^/]+/[^/]+/[^/]+$`)},
	{"APT_PACKAGE", "", "", regexp.MustCompile(`^/var/lib/dpkg/info/([^/:]+)(?::[^/]+)?\.list$`)},
}

// classifyDownloads groups the added files by the kind of the dependency that they belong to.
// A path only counts for the first kind that matches.
func classifyDownloads(added []string) []model.DownloadGroup {
	names := make([][]string, len(downloadKinds))
	for _, path := range added {
		for i, kind := range downloadKinds {
			match := kind.path.FindStringSubmatch(path)
			if match == nil {
				continue
			}
			parts := match[1:]
			if kind.kind == "MAVEN_DEPENDENCY" {
				parts[0] = strings.ReplaceAll(parts[0], "/", ".")
			}
			names[i] = append(names[i], kind.prefix+strings.Join(parts, kind.separator))
			break
		}
	}
	groups := []model.DownloadGroup{}
	for i, kind := range downloadKinds {
		found := names[i]
		if len(found) == 0 {
			continue
		}
		group := model.DownloadGroup{Kind: kind.kind, Count: len(found), Examples: []string{}}
		if kind.kind != "NPM_PACKAGE" {
			// The libraries of the university come first, because Ares is the usual reason.
			slices.SortFunc(found, func(first, second string) int {
				foreign := func(name string) int {
					if strings.HasPrefix(name, "de.tum.") {
						return 0
					}
					return 1
				}
				return cmp.Or(foreign(first)-foreign(second), strings.Compare(first, second))
			})
			found = slices.Compact(found)
			group.Count, group.Examples = len(found), found[:min(len(found), maxDownloadExamples)]
		}
		groups = append(groups, group)
	}
	return groups
}

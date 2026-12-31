package runner

import (
	"net/http"
	"os"
	"reflect"
	"strings"
	"testing"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// expectedDownloads is what both agents have to find in testdata/downloads.txt.
var expectedDownloads = []model.DownloadGroup{
	{Kind: "GRADLE_DISTRIBUTION", Count: 2, Examples: []string{"Gradle 8.14", "Gradle 9.8.1"}},
	{Kind: "GRADLE_DEPENDENCY", Count: 6, Examples: []string{"de.tum.cit.ase:ares:2.2.2", "ch.qos.logback:logback-classic:1.6.8", "com.google.guava:guava:33.4.0", "org.example:a:1.0", "org.example:b:1.0"}},
	{Kind: "MAVEN_DEPENDENCY", Count: 2, Examples: []string{"de.tum.cit.ase:ares:2.2.2", "org.apache.commons:commons-lang3:3.18.0"}},
	{Kind: "PIP_PACKAGE", Count: 2, Examples: []string{"charset_normalizer 3.5.3", "requests 2.34.2"}},
	{Kind: "NPM_PACKAGE", Count: 2, Examples: []string{}},
	{Kind: "APT_PACKAGE", Count: 2, Examples: []string{"cowsay", "libperl5.38t64"}},
}

// The files that the image already had, and files outside of the package managers, do not count.
func TestClassifyDownloads(t *testing.T) {
	data, err := os.ReadFile("testdata/downloads.txt")
	if err != nil {
		t.Fatal(err)
	}
	if groups := classifyDownloads(strings.Split(strings.TrimSpace(string(data)), "\n")); !reflect.DeepEqual(groups, expectedDownloads) {
		t.Fatalf("got %+v", groups)
	}
	if groups := classifyDownloads(nil); groups == nil || len(groups) != 0 {
		t.Fatalf("got %+v instead of an empty list", groups)
	}
}

// A missing or failed measurement gives no downloads, and a small one no kinds.
func TestMeasureDownloads(t *testing.T) {
	const statsRequest, changesRequest = "GET /containers/created/stats", "GET /containers/created/changes"
	changes := reply(http.StatusOK, `[{"Kind":0,"Path":"/var/lib/dpkg/info/changed.list"},{"Kind":1,"Path":"/var/lib/dpkg/info/added.list"},{"Kind":2,"Path":"/var/lib/dpkg/info/deleted.list"}]`)
	large := reply(http.StatusOK, `{"networks":{"eth0":{"rx_bytes":900000},"eth1":{"rx_bytes":100000}}}`)
	for _, test := range []struct {
		name           string
		repository     model.RepositoryType
		stats, changes http.HandlerFunc
		want           *model.Downloads
	}{
		{"template", "TEMPLATE", large, changes, &model.Downloads{ReceivedBytes: 1000000, Groups: []model.DownloadGroup{{Kind: "APT_PACKAGE", Count: 1, Examples: []string{"added"}}}}},
		{"solution without a list", "SOLUTION", large, reply(http.StatusInternalServerError, `{}`), &model.Downloads{ReceivedBytes: 1000000, Groups: []model.DownloadGroup{}}},
		{"small", "SOLUTION", reply(http.StatusOK, `{"networks":{"eth0":{"rx_bytes":999999}}}`), changes, &model.Downloads{ReceivedBytes: 999999, Groups: []model.DownloadGroup{}}},
		{"no network", "TEMPLATE", reply(http.StatusOK, `{}`), changes, nil},
		{"failed", "TEMPLATE", reply(http.StatusInternalServerError, `{}`), changes, nil},
		{"student", "USER", large, changes, nil},
	} {
		t.Run(test.name, func(t *testing.T) {
			daemon, runner, _ := startDaemon(t, map[string]http.HandlerFunc{statsRequest: test.stats, changesRequest: test.changes})
			if got := runner.measureDownloads(t.Context(), "created", test.repository); !reflect.DeepEqual(got, test.want) {
				t.Fatalf("got %+v, want %+v", got, test.want)
			}
			if test.repository == "USER" && daemon.count(statsRequest) != 0 {
				t.Fatal("measured a student build")
			}
		})
	}
}

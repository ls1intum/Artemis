//go:build integration

package runner

// These tests compare the Go parsers with the ones of the Java agent.

import (
	"archive/tar"
	"bytes"
	"encoding/json"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"slices"
	"strings"
	"testing"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// ReportOracle.java parses the same report files with the Java classes and prints the
// result as JSON. Both have to find the same tests and issues.
func TestJavaReports(t *testing.T) {
	classpath := os.Getenv("ARTEMIS_TEST_CLASSPATH")
	if classpath == "" {
		t.Fatal("missing classpath of extracted Java build agent")
	}
	root := filepath.Join("..", "..", "..", "..", "test", "resources", "test-data")
	var files []string
	for name := range tools {
		if name != "gcc.xml" {
			files = append(files, filepath.Join(root, "static-code-analysis", "reports", name))
		}
	}
	for _, suite := range []string{"all-succeed", "all-fail", "partly-successful"} {
		names, err := filepath.Glob(filepath.Join(root, "test-results", "java-gradle", suite, "*.xml"))
		if err != nil || len(names) == 0 {
			t.Fatalf("missing suite %s", suite)
		}
		files = append(files, names...)
	}
	slices.Sort(files)
	args := append([]string{"-cp", classpath, "testdata/ReportOracle.java"}, files...)
	command := exec.Command("java", args...)
	command.Stderr = os.Stderr
	output, err := command.Output()
	if err != nil {
		t.Fatal(err)
	}
	var rows []string
	groups := map[string]string{}
	var limitsMatch bool
	var downloads []model.DownloadGroup
	for line := range strings.Lines(string(output)) {
		if strings.TrimSpace(line) == fmt.Sprintf("limits %d %d", maxFileSize, maxTotalSize) {
			limitsMatch = true
		}
		if row, ok := strings.CutPrefix(line, "oracle "); ok {
			rows = append(rows, row)
		}
		if row, ok := strings.CutPrefix(line, "downloads "); ok {
			if err = json.Unmarshal([]byte(row), &downloads); err != nil {
				t.Fatal(err)
			}
		}
		if row, ok := strings.CutPrefix(line, "category "); ok {
			rule, kind, _ := strings.Cut(strings.TrimSpace(row), " ")
			groups[rule] = kind
		}
	}
	if !limitsMatch {
		t.Fatal("report size limits differ from BuildJobExecutionService")
	}
	for i := range downloads {
		// The JSON of Java leaves out an empty list.
		if downloads[i].Examples == nil {
			downloads[i].Examples = []string{}
		}
	}
	if !reflect.DeepEqual(downloads, expectedDownloads) {
		t.Fatalf("the kinds of downloads differ from Java: %+v", downloads)
	}
	if !reflect.DeepEqual(groups, categories) {
		t.Fatal("lint-categories.txt differs from the Java SwiftLint or Clippy rule groups")
	}
	if len(rows) != len(files) {
		t.Fatalf("expected %d reports, got %d", len(files), len(rows))
	}
	for i, file := range files {
		t.Run(filepath.Base(file), func(t *testing.T) {
			data, err := os.ReadFile(file)
			if err != nil {
				t.Fatal(err)
			}
			if strings.Contains(file, "test-results") {
				var actual, reference model.Tests
				if err = json.Unmarshal([]byte(rows[i]), &reference); err != nil {
					t.Fatal(err)
				}
				if err = parseJUnit(bytes.ReplaceAll(data, []byte("\n\t"), nil), &actual, 20000, new(maxTotalSize)); err != nil {
					t.Fatal(err)
				}
				if len(reference.FailedTests) == 0 {
					reference.FailedTests = nil
				}
				if len(reference.SuccessfulTests) == 0 {
					reference.SuccessfulTests = nil
				}
				if !reflect.DeepEqual(actual, reference) {
					t.Errorf("JUnit mismatch, Java %s, Go %+v", rows[i], actual)
				}
			} else {
				var reference model.Report
				if err = json.Unmarshal([]byte(rows[i]), &reference); err != nil {
					t.Fatal(err)
				}
				actual, err := analysisReport(tools[filepath.Base(file)], data)
				if err != nil {
					t.Fatal(err)
				}
				if reference.Tool != actual.Tool || len(reference.Issues) != len(actual.Issues) {
					t.Fatalf("issue count differs: Java %d, Go %d", len(reference.Issues), len(actual.Issues))
				}
				for i, want := range reference.Issues {
					if !reflect.DeepEqual(want, actual.Issues[i]) {
						expectedJSON, _ := json.Marshal(want)
						actualJSON, _ := json.Marshal(actual.Issues[i])
						t.Fatalf("issue %d: Java %s, Go %s", i, expectedJSON, actualJSON)
					}
				}
			}
		})
	}
}

// A verbose JUnit suite (for example with Git debug output) can cross the
// per-file boundary. Only that suite should disappear from the result.
func TestJUnitFileSizeBoundary(t *testing.T) {
	var archive bytes.Buffer
	data := bytes.Repeat([]byte(" "), maxFileSize+1)
	copy(data, "<testsuite><testcase name='history'><failure message='missing'/></testcase></testsuite>")
	writer := tar.NewWriter(&archive)
	for _, size := range []int{maxFileSize + 1, maxFileSize} {
		if err := writer.WriteHeader(&tar.Header{Name: fmt.Sprintf("report-%d.xml", size), Size: int64(size)}); err != nil {
			t.Fatal(err)
		}
		if _, err := writer.Write(data[:size]); err != nil {
			t.Fatal(err)
		}
	}
	if err := writer.Close(); err != nil {
		t.Fatal(err)
	}
	result := model.BuildResult{Jobs: []model.Tests{{}}}
	logs := &buildLogs{limit: 10, width: 1024}
	if err := readReports(&archive, &result, logs, 20000); err != nil {
		t.Fatal(err)
	}
	if failures := result.Jobs[0].FailedTests; len(failures) != 1 || failures[0].Name != "history" ||
		len(logs.entries) != 1 || !strings.Contains(logs.entries[0].Log, fmt.Sprintf("report-%d.xml", maxFileSize+1)) {
		t.Fatal("expected only the oversized suite to be skipped")
	}
}

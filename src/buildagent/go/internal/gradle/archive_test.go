package gradle

import (
	"archive/tar"
	"bytes"
	"io"
	"slices"
	"strings"
	"testing"
	"time"
)

const (
	configurationEntry = projectCache + "key/entry.bin"
	keystoreMarker     = gradleCaches + "9.9.4/cc-keystore/cc-keystore.lock"
)

// stateArchive builds what Docker returns for the staging directory of a seed container.
func stateArchive(t *testing.T, headers ...tar.Header) []byte {
	t.Helper()
	var content bytes.Buffer
	archive := tar.NewWriter(&content)
	for _, header := range headers {
		header.Name = "artemis-gradle-state/" + header.Name
		if err := archive.WriteHeader(&header); err != nil {
			t.Fatal(err)
		}
		if _, err := io.CopyN(archive, strings.NewReader(strings.Repeat("x", int(header.Size))), header.Size); err != nil {
			t.Fatal(err)
		}
	}
	if err := archive.Close(); err != nil {
		t.Fatal(err)
	}
	return content.Bytes()
}

// validState is the smallest state that the agent accepts for a version of Gradle.
func validState(t *testing.T, version string) []byte {
	return stateArchive(t, tar.Header{Typeflag: tar.TypeDir, Name: ""},
		tar.Header{Name: configurationEntry, Size: 3, Mode: 0777, Uid: 1000, Uname: "student",
			ModTime:    time.Unix(100, 5),
			PAXRecords: map[string]string{"SCHILY.xattr.user.test": "value"}},
		tar.Header{Name: gradleCaches + version + "/cc-keystore/cc-keystore.lock"})
}

// readArchive returns the headers and the contents of an archive.
func readArchive(t *testing.T, content []byte) (headers []*tar.Header, contents []string) {
	t.Helper()
	archive := tar.NewReader(bytes.NewReader(content))
	for {
		header, err := archive.Next()
		if err == io.EOF {
			return headers, contents
		}
		if err != nil {
			t.Fatal(err)
		}
		data, err := io.ReadAll(archive)
		if err != nil {
			t.Fatal(err)
		}
		headers, contents = append(headers, header), append(contents, string(data))
	}
}

// examplePlan is a plan with two build files and the given phases.
func examplePlan(phases ...string) *exercisePlan {
	return &exercisePlan{version: "9.9.4", script: launcher{phases: phases}, sourceDirectory: "assignment/src",
		files: []buildFile{{"build.gradle", []byte("build")}, {"gradlew", []byte("wrapper")}}}
}

// Only the name, the size, the time and the content of a file survive.
func TestCopyStateRewritesHeaders(t *testing.T) {
	t.Parallel()
	var output bytes.Buffer
	if err := copyState(&output, bytes.NewReader(validState(t, "9.9.4")), examplePlan("one", "two")); err != nil {
		t.Fatal(err)
	}
	headers, contents := readArchive(t, output.Bytes())
	if len(headers) != 2 || headers[0].Name != configurationEntry || headers[1].Name != keystoreMarker || contents[0] != "xxx" {
		t.Fatalf("unexpected entries %v", headers)
	}
	header := headers[0]
	if header.Mode != 0600 || header.Uid != 0 || header.Uname != "" || len(header.PAXRecords) != 0 || !header.ModTime.Equal(time.Unix(100, 0)) {
		t.Errorf("the header of the container was not replaced: %+v", header)
	}
}

// One file outside the caches, one link or one duplicate makes the whole state unusable.
func TestCopyStateRefusesUnexpectedEntries(t *testing.T) {
	t.Parallel()
	entry := tar.Header{Name: configurationEntry}
	for name, extra := range map[string]tar.Header{
		"init script":            {Name: "root/.gradle/init.d/malicious.gradle"},
		"path that leaves":       {Name: "root/.gradle/caches/9.9.4/../../x"},
		"path that returns":      {Name: "root/.gradle/caches/9.9.4/../9.9.4/x"},
		"lock":                   {Name: "root/.gradle/caches/modules-2/modules-2.lock"},
		"other version":          {Name: "root/.gradle/caches/8.1/cc-keystore/cc-keystore.lock"},
		"execution history":      {Name: "var/tmp/testing-dir/.gradle/9.9.4/executionHistory/data"},
		"test result":            {Name: "var/tmp/testing-dir/build/test-results/test/report.xml"},
		"source":                 {Name: "var/tmp/testing-dir/assignment/src/Main.java"},
		"backslash":              {Name: "root/.gradle/caches/modules-2/bad\\name"},
		"daemon":                 {Name: "root/.gradle/daemon/log"},
		"other directory":        {Name: "tmp/not-cache"},
		"long path":              {Name: "root/.gradle/caches/modules-2/" + strings.Repeat("x/", 512)[:1023]},
		"duplicate":              entry,
		"hard link":              {Name: configurationEntry + "2", Typeflag: tar.TypeLink, Linkname: configurationEntry},
		"symbolic link":          {Name: configurationEntry + "2", Typeflag: tar.TypeSymlink, Linkname: "/etc/passwd"},
		"named pipe":             {Name: configurationEntry + "2", Typeflag: tar.TypeFifo},
		"directory outside only": {Name: "../escape"},
	} {
		err := copyState(io.Discard, bytes.NewReader(stateArchive(t, entry, extra)), examplePlan("one", "two"))
		if err == nil || !strings.Contains(err.Error(), "unexpected entry") {
			t.Errorf("%s: %v", name, err)
		}
	}
	complete := validState(t, "9.9.4")
	for name, content := range map[string][]byte{
		"no configuration cache": stateArchive(t, tar.Header{Name: keystoreMarker}),
		"truncated":              complete[:len(complete)/3],
		"no archive":             bytes.Repeat([]byte("x"), 1024),
	} {
		if err := copyState(io.Discard, bytes.NewReader(content), examplePlan("one", "two")); err == nil {
			t.Errorf("accepted: %s", name)
		}
	}
}

// A container cannot fill the disk of the agent.
func TestCopyStateLimits(t *testing.T) {
	t.Parallel()
	entry := tar.Header{Name: configurationEntry}
	// Only the header of the large file is there, because the agent must refuse it before
	// it reads the content.
	var content bytes.Buffer
	large := &tar.Header{Name: "artemis-gradle-state/" + configurationEntry, Size: maxArchiveBytes + 1}
	if err := tar.NewWriter(&content).WriteHeader(large); err != nil {
		t.Fatal(err)
	}
	if err := copyState(io.Discard, &content, examplePlan("one", "two")); err == nil || !strings.Contains(err.Error(), "too large") {
		t.Errorf("large file: %v", err)
	}
	many := []tar.Header{entry}
	for len(many) <= maxArchiveFiles {
		many = append(many, tar.Header{Typeflag: tar.TypeDir, Name: "directory/"})
	}
	err := copyState(io.Discard, bytes.NewReader(stateArchive(t, many...)), examplePlan("one", "two"))
	if err == nil || !strings.Contains(err.Error(), "too many") {
		t.Errorf("many files: %v", err)
	}
}

// The disposable containers see the build files and two empty classes, and nothing from
// a submission or a real test.
func TestProbeProjectHasOnlyBuildFilesAndSamples(t *testing.T) {
	t.Parallel()
	const initScript = "root/.gradle/init.d/artemis-compile.gradle"
	project := []string{"var/tmp/testing-dir/assignment/src/GradleProbe.java", "var/tmp/testing-dir/test/GradleProbeTest.java",
		"var/tmp/testing-dir/build.gradle", "var/tmp/testing-dir/gradlew"}
	for _, test := range []struct {
		current stage
		phases  []string
		want    []string
	}{
		{seed, []string{"one", "two"}, project},
		{verify, []string{"one"}, project},
		{seed, []string{"one"}, slices.Concat([]string{initScript}, project)},
	} {
		content, err := probeProject(examplePlan(test.phases...), test.current)
		if err != nil {
			t.Fatal(err)
		}
		headers, _ := readArchive(t, content)
		var names []string
		for _, header := range headers {
			names = append(names, header.Name)
			if (header.Mode == 0755) != strings.HasSuffix(header.Name, "gradlew") {
				t.Errorf("%s has mode %o", header.Name, header.Mode)
			}
		}
		if !slices.Equal(names, test.want) {
			t.Errorf("stage %d with %d phases: %v", test.current, len(test.phases), names)
		}
	}

	// The later containers get the same init script, from the agent and not from the seed
	// container.
	var output bytes.Buffer
	if err := copyState(&output, bytes.NewReader(validState(t, "9.9.4")), examplePlan("one")); err != nil {
		t.Fatal(err)
	}
	headers, contents := readArchive(t, output.Bytes())
	script := contents[len(contents)-1]
	if headers[len(headers)-1].Name != initScript || !strings.Contains(script, "caches/9.9.4/localci/ajc.jsa") || strings.Contains(script, "%") {
		t.Errorf("unexpected init script %s", script)
	}
}

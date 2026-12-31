//go:build integration

package wire

// This test compares the Go format with the Java classes that the core uses.

import (
	"bytes"
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"slices"
	"strings"
	"testing"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// Oracle.java prints messages that Java has written, and it reads the files with messages that
// this test has written. The bytes have to be the same in both directions.
//
// The classpath must point to WEB-INF/classes and WEB-INF/lib/* from
// bootBuildAgentWar. The JVM only participates in the compatibility test.
func TestJavaCodec(t *testing.T) {
	classpath := os.Getenv("ARTEMIS_TEST_CLASSPATH")
	if classpath == "" {
		t.Fatal("set ARTEMIS_TEST_CLASSPATH to the extracted Java build agent")
	}
	args := []string{"-cp", classpath, "testdata/Oracle.java"}
	oracle := func() []byte {
		command := exec.Command("java", args...)
		command.Stderr = os.Stderr
		output, err := command.Output()
		if err != nil {
			t.Fatal(err)
		}
		return output
	}
	output := oracle()
	expected := messages(t, output)
	names := map[string]string{"AgentStatus": "BuildAgentStatus", "Language": "ProgrammingLanguage", "Project": "ProjectType", "Tool": "StaticCodeAnalysisTool"}
	for enumType, values := range enums {
		name := enumType.Name()
		if alias, ok := names[name]; ok {
			name = alias
		}
		want := "enum " + name + " " + strings.Join(values, " ")
		if !slices.Contains(strings.Split(string(output), "\n"), want) {
			t.Errorf("Java %s ordinals differ", name)
		}
	}
	if !IsQueueAdd(expected["added"]) || IsQueueAdd(expected["queue"]) {
		t.Fatal("did not recognize the Java ADD envelope")
	}
	for name, fixture := range fixtures(t) {
		if !bytes.Equal(expected[name], fixture) {
			t.Fatalf("Java format changed for %s", name)
		}
	}
	var job model.Job
	var registration model.Registration
	var address model.AddressReport
	var item model.Result
	var downloads model.Downloads
	for key, value := range map[string]any{"job": &job, "registration": &registration, "address": &address, "result": &item, "downloads": &downloads} {
		if err := Decode(expected[key], value); err != nil {
			t.Fatalf("%s: %v", key, err)
		}
	}
	var single, untrusted model.Job
	for _, format := range []struct{ single, untrusted string }{{"single", "untrusted"}, {"jdkSingle", "jdkUntrusted"}} {
		single, untrusted = model.Job{}, model.Job{}
		if err := errors.Join(Decode(expected[format.single], &single), Decode(expected[format.untrusted], &untrusted)); err != nil {
			t.Fatal(err)
		}
		if single.BuildGroup != nil || untrusted.RepositoryInfo.TestRepositoryURI != nil ||
			model.Value(single.BuildConfig.Branch) != "main" || untrusted.BuildConfig.Branch != nil ||
			!reflect.DeepEqual(untrusted.BuildGroup, &model.BuildGroup{BuildGroupID: "group-1", ExpectedContainerCount: 2, ContainerName: "student_tests"}) {
			t.Fatalf("wrong build group or repositories: %+v, %+v", single.BuildGroup, untrusted)
		}
	}
	checkEvent := func(name string, encoded []byte, err error) {
		t.Helper()
		if err != nil || !bytes.Equal(expected[name], encoded) {
			t.Errorf("%s differs from Java, got %d bytes, want %d: %v", name, len(encoded), len(expected[name]), err)
		}
	}
	encoded, err := MapEvent("test-agent", registration, registration)
	checkEvent("map", encoded, err)
	encoded, err = MapEvent(job.ID, job, nil)
	checkEvent("remove", encoded, err)
	encoded, err = QueueEvent(false, job)
	checkEvent("queue", encoded, err)
	encoded, err = QueueEvent(true, job)
	checkEvent("added", encoded, err)
	dir := t.TempDir()
	write := func(name string, value any) {
		encoded, err := Encode(value)
		if err != nil {
			t.Fatal(err)
		}
		file := filepath.Join(dir, name)
		if err = os.WriteFile(file, encoded, 0600); err != nil {
			t.Fatal(err)
		}
		args = append(args, file)
	}
	write("job", job)
	write("untrusted", untrusted)
	write("registration", registration)
	write("address", address)
	write("downloads", downloads)
	write("result", item)
	failures := map[string]model.Failure{
		"cancel":  {Status: model.Cancelled, Message: "Build job with id 123 was cancelled."},
		"timeout": {Status: model.Timeout, Message: "java.util.concurrent.TimeoutException"},
		"failed":  {Status: model.Failed, Message: "Build failed"},
	}
	for name, failure := range failures {
		encoded, err := Encode(failure)
		if err != nil || !bytes.Equal(expected[name], encoded) {
			t.Errorf("exception %s differs from Java: %v", name, err)
		}
		item.Exception = &failure
		write(name, item)
	}
	decoded := oracle()
	for _, message := range []string{"decoded ok", "decoded CancellationException Build job with id 123 was cancelled.", "decoded TimeoutException java.util.concurrent.TimeoutException", "decoded failed Build failed"} {
		if !bytes.Contains(decoded, []byte(message+"\n")) {
			t.Errorf("missing %s", message)
		}
	}
}

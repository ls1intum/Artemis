//go:build integration

package wire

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

// The classpath must point to WEB-INF/classes and WEB-INF/lib/* from
// bootBuildAgentWar. The JVM only participates in the compatibility test.
func TestJavaCodec(t *testing.T) {
	cp := os.Getenv("ARTEMIS_TEST_CLASSPATH")
	if cp == "" {
		t.Fatal("set ARTEMIS_TEST_CLASSPATH to the extracted Java build agent")
	}
	args := []string{"-cp", cp, "testdata/Oracle.java"}
	oracle := func() []byte {
		cmd := exec.Command("java", args...)
		cmd.Stderr = os.Stderr
		out, err := cmd.Output()
		if err != nil {
			t.Fatal(err)
		}
		return out
	}
	output := oracle()
	gold := messages(t, output)
	names := map[string]string{"AgentStatus": "BuildAgentStatus", "Language": "ProgrammingLanguage", "Project": "ProjectType", "Tool": "StaticCodeAnalysisTool"}
	for typ, values := range enums {
		name := typ.Name()
		if alias, ok := names[name]; ok {
			name = alias
		}
		want := "enum " + name + " " + strings.Join(values, " ")
		if !slices.Contains(strings.Split(string(output), "\n"), want) {
			t.Errorf("Java %s ordinals differ", name)
		}
	}
	if !IsQueueAdd(gold["added"]) || IsQueueAdd(gold["queue"]) {
		t.Fatal("did not recognize the Java ADD envelope")
	}
	for name, expected := range fixtures(t) {
		if !bytes.Equal(gold[name], expected) {
			t.Fatalf("Java format changed for %s", name)
		}
	}
	var job model.Job
	var registration model.Registration
	var address model.AddressReport
	var item model.Result
	for key, v := range map[string]any{"job": &job, "registration": &registration, "address": &address, "result": &item} {
		if err := Decode(gold[key], v); err != nil {
			t.Fatalf("%s: %v", key, err)
		}
	}
	var single, untrusted model.Job
	for _, format := range []struct{ single, untrusted string }{{"single", "untrusted"}, {"jdkSingle", "jdkUntrusted"}} {
		single, untrusted = model.Job{}, model.Job{}
		if err := errors.Join(Decode(gold[format.single], &single), Decode(gold[format.untrusted], &untrusted)); err != nil {
			t.Fatal(err)
		}
		if single.BuildGroup != nil || untrusted.RepositoryInfo.TestRepositoryURI != nil ||
			model.Value(single.BuildConfig.Branch) != "main" || untrusted.BuildConfig.Branch != nil ||
			!reflect.DeepEqual(untrusted.BuildGroup, &model.BuildGroup{BuildGroupID: "group-1", ExpectedContainerCount: 2, ContainerName: "student_tests"}) {
			t.Fatalf("wrong build group or repositories: %+v, %+v", single.BuildGroup, untrusted)
		}
	}
	checkEvent := func(name string, b []byte, err error) {
		t.Helper()
		if err != nil || !bytes.Equal(gold[name], b) {
			t.Errorf("%s differs from Java, got %d bytes, want %d: %v", name, len(b), len(gold[name]), err)
		}
	}
	b, err := MapEvent("test-agent", registration, registration)
	checkEvent("map", b, err)
	b, err = MapEvent(job.ID, job, nil)
	checkEvent("remove", b, err)
	b, err = QueueEvent(false, job)
	checkEvent("queue", b, err)
	b, err = QueueEvent(true, job)
	checkEvent("added", b, err)
	dir := t.TempDir()
	write := func(name string, v any) {
		b, err := Encode(v)
		if err != nil {
			t.Fatal(err)
		}
		file := filepath.Join(dir, name)
		if err = os.WriteFile(file, b, 0600); err != nil {
			t.Fatal(err)
		}
		args = append(args, file)
	}
	write("job", job)
	write("untrusted", untrusted)
	write("registration", registration)
	write("address", address)
	write("result", item)
	failures := map[string]model.Failure{
		"cancel":  {Status: model.Cancelled, Message: "Build job with id 123 was cancelled."},
		"timeout": {Status: model.Timeout, Message: "java.util.concurrent.TimeoutException"},
		"failed":  {Status: model.Failed, Message: "Build failed"},
	}
	for name, f := range failures {
		b, err := Encode(f)
		if err != nil || !bytes.Equal(gold[name], b) {
			t.Errorf("exception %s differs from Java: %v", name, err)
		}
		item.Exception = &f
		write(name, item)
	}
	out := oracle()
	for _, msg := range []string{"decoded ok", "decoded CancellationException Build job with id 123 was cancelled.", "decoded TimeoutException java.util.concurrent.TimeoutException", "decoded failed Build failed"} {
		if !bytes.Contains(out, []byte(msg+"\n")) {
			t.Errorf("missing %s", msg)
		}
	}
}

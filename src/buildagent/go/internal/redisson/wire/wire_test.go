package wire

import (
	"bytes"
	"encoding/hex"
	"os"
	"reflect"
	"strings"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// fixtures returns the messages that Java has written, by their name.
func fixtures(t *testing.T) map[string][]byte {
	t.Helper()
	data, err := os.ReadFile("testdata/messages.txt")
	if err != nil {
		t.Fatal(err)
	}
	return messages(t, data)
}

// messages parses lines that consist of a name and a message in hexadecimal digits. It skips
// the other lines of the output of Oracle.java.
func messages(t *testing.T, data []byte) map[string][]byte {
	t.Helper()
	payloads := map[string][]byte{}
	for line := range strings.Lines(string(data)) {
		key, text, _ := strings.Cut(strings.TrimSpace(line), " ")
		if key == "decoded" || key == "enum" {
			continue
		}
		payload, err := hex.DecodeString(text)
		if err != nil {
			t.Fatal(err)
		}
		payloads[key] = payload
	}
	return payloads
}

// Both formats lead to the same values, and a value survives encoding and decoding.
func TestJavaMessages(t *testing.T) {
	payloads := fixtures(t)
	var job model.Job
	if err := Decode(payloads["job"], &job); err != nil {
		t.Fatal(err)
	}
	if job.ID != "123" || job.Name != "title" || job.BuildConfig.ProjectType != "PLAIN_GRADLE" ||
		model.Value(job.BuildAgent.DisplayName) != "Test 🔧" || !strings.Contains(job.BuildConfig.BuildScript, "🍏") ||
		job.JobTimingInfo.SubmissionDate.Nanosecond() != 123456789 || job.JobTimingInfo.SubmissionDate.Location().String() != "Europe/Berlin" ||
		job.BuildConfig.DockerRunConfig.MemorySwap != 2048 || job.RepositoryInfo.TriggeredByPushTo != "TESTS" {
		t.Fatal("corrupt job")
	}
	var registration model.Registration
	if err := Decode(payloads["jdkRegistration"], &registration); err != nil {
		t.Fatal(err)
	}
	if len(registration.RunningBuildJobs) != 1 || !reflect.DeepEqual(job, registration.RunningBuildJobs[0]) {
		t.Fatal("Java map and Kryo payload differ")
	}
	if model.Value(registration.BuildAgentDetails.OperatingSystem) != "Ubuntu 26.04.1 LTS (Linux 7.0.0-56-generic)" {
		t.Fatal("wrong operating system")
	}
	var address model.AddressReport
	if err := Decode(payloads["jdkAddress"], &address); err != nil {
		t.Fatal(err)
	}
	if len(address.Addresses) != 1 || address.Addresses[0] != "10.0.0.1" {
		t.Fatal("wrong address")
	}
	var date time.Time
	if err := Decode(payloads["jdkTime"], &date); err != nil {
		t.Fatal(err)
	}
	if !date.Equal(job.JobTimingInfo.SubmissionDate) {
		t.Fatal("wrong date")
	}
	for _, value := range []any{job, registration, address, date} {
		raw, err := Encode(value)
		if err != nil {
			t.Fatal(err)
		}
		copied := reflect.New(reflect.TypeOf(value))
		if err = Decode(raw, copied.Interface()); err != nil {
			t.Fatal(err)
		}
		if !reflect.DeepEqual(value, copied.Elem().Interface()) {
			t.Fatalf("round trip differs for %T", value)
		}
	}
}

// A message that is cut anywhere, has a byte too many or names another class is refused.
func TestCorruptInput(t *testing.T) {
	payloads := fixtures(t)
	for _, payload := range [][]byte{payloads["job"], payloads["jdkRegistration"]} {
		for length := 0; length < len(payload); length++ {
			var job model.Job
			if err := Decode(payload[:length], &job); err == nil {
				t.Fatal("accepted truncated payload")
			}
		}
	}
	var job model.Job
	for _, payload := range [][]byte{append(bytes.Clone(payloads["job"]), 0), bytes.ReplaceAll(payloads["job"], []byte("ArrayLis"), []byte("OtherLis"))} {
		if err := Decode(payload, &job); err == nil {
			t.Fatal("accepted unrelated schema")
		}
	}
}

// Go changes the fixtures at random. No input may let Decode panic. In a normal test run only
// the fixtures themselves are used.
func FuzzDecode(fuzz *testing.F) {
	data, err := os.ReadFile("testdata/messages.txt")
	if err != nil {
		fuzz.Fatal(err)
	}
	for line := range strings.Lines(string(data)) {
		_, text, _ := strings.Cut(strings.TrimSpace(line), " ")
		payload, _ := hex.DecodeString(text)
		fuzz.Add(payload)
	}
	fuzz.Fuzz(func(t *testing.T, payload []byte) {
		var job model.Job
		var registration model.Registration
		_ = Decode(payload, &job)
		_ = Decode(payload, &registration)
	})
}

// A job that a Java node adds to the queue has to wake up the agent.
func TestQueueWakeup(t *testing.T) {
	// QueueItemEvent is longer than Kryo's 32-character fast path for
	// ordinary strings. Java still uses its ASCII class-name encoding.
	java := []byte("\x01\x00de.tum.cit.aet.artemis.core.service.distributed.redisson.QueueItemEven\xf4\x01\x03jo\xe2")
	if !IsQueueAdd(java) {
		t.Fatal("Java queue add would wait for polling")
	}
	goEvent, err := QueueEvent(true, "job")
	if err != nil || !bytes.Equal(java, goEvent) {
		t.Fatal("queue event differs from Java")
	}
}

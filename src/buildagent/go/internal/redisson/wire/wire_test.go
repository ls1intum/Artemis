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

func fixtures(t *testing.T) map[string][]byte {
	t.Helper()
	data, err := os.ReadFile("testdata/messages.txt")
	if err != nil {
		t.Fatal(err)
	}
	return messages(t, data)
}

func messages(t *testing.T, data []byte) map[string][]byte {
	t.Helper()
	out := map[string][]byte{}
	for line := range strings.Lines(string(data)) {
		key, text, _ := strings.Cut(strings.TrimSpace(line), " ")
		if key == "decoded" || key == "enum" {
			continue
		}
		b, err := hex.DecodeString(text)
		if err != nil {
			t.Fatal(err)
		}
		out[key] = b
	}
	return out
}

func TestJavaMessages(t *testing.T) {
	f := fixtures(t)
	var job model.Job
	if err := Decode(f["job"], &job); err != nil {
		t.Fatal(err)
	}
	if job.ID != "123" || job.Name != "title" || job.BuildConfig.ProjectType != "PLAIN_GRADLE" ||
		model.Value(job.BuildAgent.DisplayName) != "Test 🔧" || !strings.Contains(job.BuildConfig.BuildScript, "🍏") ||
		job.JobTimingInfo.SubmissionDate.Nanosecond() != 123456789 || job.JobTimingInfo.SubmissionDate.Location().String() != "Europe/Berlin" ||
		job.BuildConfig.DockerRunConfig.MemorySwap != 2048 || job.RepositoryInfo.TriggeredByPushTo != "TESTS" {
		t.Fatal("corrupt job")
	}
	var registration model.Registration
	if err := Decode(f["jdkRegistration"], &registration); err != nil {
		t.Fatal(err)
	}
	if len(registration.RunningBuildJobs) != 1 || !reflect.DeepEqual(job, registration.RunningBuildJobs[0]) {
		t.Fatal("Java map and Kryo payload differ")
	}
	if model.Value(registration.BuildAgentDetails.OperatingSystem) != "Ubuntu 26.04.1 LTS (Linux 7.0.0-56-generic)" {
		t.Fatal("wrong operating system")
	}
	var address model.AddressReport
	if err := Decode(f["jdkAddress"], &address); err != nil {
		t.Fatal(err)
	}
	if len(address.Addresses) != 1 || address.Addresses[0] != "10.0.0.1" {
		t.Fatal("wrong address")
	}
	var date time.Time
	if err := Decode(f["jdkTime"], &date); err != nil {
		t.Fatal(err)
	}
	if !date.Equal(job.JobTimingInfo.SubmissionDate) {
		t.Fatal("wrong date")
	}
	for _, v := range []any{job, registration, address, date} {
		raw, err := Encode(v)
		if err != nil {
			t.Fatal(err)
		}
		x := reflect.New(reflect.TypeOf(v))
		if err = Decode(raw, x.Interface()); err != nil {
			t.Fatal(err)
		}
		if !reflect.DeepEqual(v, x.Elem().Interface()) {
			t.Fatalf("round trip differs for %T", v)
		}
	}
}

func TestCorruptInput(t *testing.T) {
	f := fixtures(t)
	for _, b := range [][]byte{f["job"], f["jdkRegistration"]} {
		for n := 0; n < len(b); n++ {
			var out model.Job
			if err := Decode(b[:n], &out); err == nil {
				t.Fatal("accepted truncated payload")
			}
		}
	}
	var out model.Job
	for _, b := range [][]byte{append(bytes.Clone(f["job"]), 0), bytes.ReplaceAll(f["job"], []byte("ArrayLis"), []byte("OtherLis"))} {
		if err := Decode(b, &out); err == nil {
			t.Fatal("accepted unrelated schema")
		}
	}
}

func FuzzDecode(f *testing.F) {
	data, err := os.ReadFile("testdata/messages.txt")
	if err != nil {
		f.Fatal(err)
	}
	for line := range strings.Lines(string(data)) {
		_, text, _ := strings.Cut(strings.TrimSpace(line), " ")
		b, _ := hex.DecodeString(text)
		f.Add(b)
	}
	f.Fuzz(func(t *testing.T, b []byte) {
		var job model.Job
		var registration model.Registration
		_ = Decode(b, &job)
		_ = Decode(b, &registration)
	})
}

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

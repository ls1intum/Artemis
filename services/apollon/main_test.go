package main

import (
	"bytes"
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
	"time"
)

// Exercise the actual child-process protocol even under go test.
func TestMain(m *testing.M) {
	if len(os.Args) == 2 && os.Args[1] == "worker" {
		if os.Getenv("BLOCK_TEST_WORKER") == "1" {
			time.Sleep(time.Minute)
		}
		main()
		return
	}
	os.Exit(m.Run())
}

const example = `{"version":"4.2.0","type":"ClassDiagram","nodes":[{"id":"c","type":"class","width":150,"height":120,"data":{"name":"Invoice"}}],"edges":[]}`

func TestQueueLimits(t *testing.T) {
	p := newPool(1, 1)
	defer p.close()
	p.wait = time.Millisecond
	handler := routes(p)
	check := func() {
		r := httptest.NewRequest(http.MethodPost, "/api/converter/pdf", strings.NewReader(example))
		r.Header.Set("Content-Type", "application/json")
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, r)
		if w.Code != 503 || w.Header().Get("Retry-After") != "2" {
			t.Fatal(w.Code, w.Header())
		}
	}
	// Exhaust the queue first, then simulate a busy worker with one waiting request.
	p.admitted <- struct{}{}
	p.admitted <- struct{}{}
	check()
	<-p.admitted
	busy := <-p.idle
	defer func() { p.idle <- busy }()
	check()
	if len(p.admitted) != 1 {
		t.Fatal("admission slot leaked")
	}
}

func TestTimeoutAndRecovery(t *testing.T) {
	p := newPool(1, 1)
	defer p.close()
	p.timeout = 100 * time.Millisecond
	t.Setenv("BLOCK_TEST_WORKER", "1")
	if _, err := p.render(context.Background(), pdf, []byte(example)); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("expected deadline, got %v", err)
	}
	t.Setenv("BLOCK_TEST_WORKER", "0")
	p.timeout = 10 * time.Second
	// The replacement should handle a rejected input and still serve another job.
	invalid, err := p.render(context.Background(), pdf, []byte("{}"))
	if err != nil || len(invalid) > 0 {
		t.Fatal("invalid input should have no output")
	}
	data, err := p.render(context.Background(), svg, []byte(example))
	if err != nil || !bytes.Contains(data, []byte("Invoice")) {
		t.Fatalf("replacement worker: %v", err)
	}
}

func TestCancellation(t *testing.T) {
	p := newPool(1, 0)
	defer p.close()
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if _, err := p.render(ctx, svg, []byte(example)); !errors.Is(err, context.Canceled) {
		t.Fatal(err)
	}
}

func TestFrameLimits(t *testing.T) {
	var buf bytes.Buffer
	if err := writeFrame(&buf, []byte("12345")); err != nil {
		t.Fatal(err)
	}
	if _, err := readFrame(&buf, 4); err == nil {
		t.Fatal("oversized frame accepted")
	}
	if _, err := readFrame(bytes.NewReader([]byte{0, 0, 0, 3, 1}), 4); err == nil {
		t.Fatal("truncated frame accepted")
	}
}

package main

import (
	"bytes"
	"context"
	"encoding/json"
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
		w := post(handler, "/api/converter/pdf", example)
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

func post(handler http.Handler, path, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(http.MethodPost, path, strings.NewReader(body))
	r.Header.Set("Content-Type", "application/json")
	w := httptest.NewRecorder()
	handler.ServeHTTP(w, r)
	return w
}

func TestModelEnvelopes(t *testing.T) {
	p := newPool(1, 1)
	defer p.close()
	handler := routes(p)
	quoted := func(model string) string {
		data, err := json.Marshal(map[string]string{"model": model})
		if err != nil {
			t.Fatal(err)
		}
		return string(data)
	}
	with := func(model, field string) string { return strings.TrimSuffix(model, "}") + "," + field + "}" }
	const v2 = `{"version":"2.0.0","type":"ClassDiagram","elements":[{"id":"c","type":"Class","name":"Invoice","bounds":{"x":0,"y":0,"width":150,"height":120},"attributes":[],"methods":[]}],"relationships":[]}`
	const v3 = `{"version":"3.0.0","type":"ClassDiagram","elements":{"c":{"id":"c","type":"Class","name":"Invoice","bounds":{"x":0,"y":0,"width":150,"height":120},"attributes":[],"methods":[]}},"relationships":{}}`
	shortV2 := strings.Replace(v2, "2.0.0", "2.0", 1)
	inner := strings.Replace(example, "Invoice", "Receipt", 1)
	nested := `{"model":{"model":` + with(example, `"model":`+inner) + `}}`
	for name, c := range map[string]struct {
		body string
		want int
	}{
		"direct":                             {example, 200},
		"object":                             {`{"model":` + example + `}`, 200},
		"string":                             {quoted(example), 200},
		"wrapped twice":                      {`{"model":` + quoted(example) + `}`, 200},
		"diagram after three wrappers":       {quoted(nested), 200},
		"four wrappers":                      {quoted(quoted(quoted(quoted(example)))), 422},
		"versioned wrapper":                  {`{"version":2,"model":` + example + `}`, 200},
		"incidental object":                  {quoted(with(example, `"model":{}`)), 200},
		"incidental null":                    {quoted(with(example, `"model":null`)), 200},
		"incidental text":                    {with(example, `"model":"not-json"`), 200},
		"incidental different case":          {with(example, `"MODEL":{}`), 200},
		"short v2":                           {shortV2, 200},
		"short v2 with incidental model":     {quoted(with(shortV2, `"model":`+inner)), 200},
		"escaped short v2":                   {quoted(strings.Replace(shortV2, `"version":"2.0"`, `"Version":"\u0032.0"`, 1)), 200},
		"unsupported short version":          {strings.Replace(shortV2, `"2.0"`, `"2.1"`, 1), 422},
		"incidental in v2":                   {quoted(with(v2, `"model":{}`)), 200},
		"incidental in v3":                   {quoted(with(v3, `"model":{}`)), 200},
		"invalid JSON":                       {`{`, 400},
		"invalid JSON in string":             {quoted("not-json"), 400},
		"invalid JSON in outer string":       {quoted(quoted("not-json")), 400},
		"invalid JSON behind three wrappers": {`{"model":{"model":{"model":"not-json"}}}`, 400},
		"escaped version":                    {quoted(with(strings.Replace(example, "4.2.0", `\u0034.2.0`, 1), `"model":{}`)), 200},
		"array":                              {quoted("[]"), 422},
		"null":                               {`{"model":null}`, 422},
		"scalar":                             {`{"model":5}`, 422},
		"incomplete outer diagram":           {`{"version":"4.0.0","nodes":[],"model":{}}`, 422},
	} {
		t.Run(name, func(t *testing.T) {
			w := post(handler, "/api/converter/svg?embedFonts=false", c.body)
			if w.Code != c.want {
				t.Fatalf("status %d, want %d: %.200s", w.Code, c.want, w.Body)
			}
			if c.want == 200 && !strings.Contains(w.Body.String(), "Invoice") {
				t.Fatal("rendered a different diagram")
			}
		})
	}
}

func TestNormalizedModelSizeLimit(t *testing.T) {
	p := newPool(1, 0)
	defer p.close()
	// Adding the patch version to a full-size compact diagram would exceed the worker frame limit.
	const model = `{"version":"2.0","type":"ClassDiagram","elements":[],"relationships":[],"title":""}`
	body := strings.Replace(model, `""`, `"`+strings.Repeat("x", maxInput-len(model))+`"`, 1)
	w := post(routes(p), "/api/converter/pdf", body)
	if w.Code != http.StatusRequestEntityTooLarge {
		t.Fatalf("got HTTP %d: %.100s", w.Code, w.Body)
	}
}

func TestShutdownLimit(t *testing.T) {
	if longest := readLimit + queueWait + renderLimit; shutdownLimit <= longest {
		t.Errorf("a shutdown after %v cuts off an admitted request, which can take %v", shutdownLimit, longest)
	}
	// Kubernetes kills the container after 30 seconds by default.
	if shutdownLimit >= 30*time.Second {
		t.Errorf("a shutdown must end before the container is killed, got %v", shutdownLimit)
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

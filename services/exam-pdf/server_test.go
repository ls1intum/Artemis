package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"strings"
	"testing"
	"time"
)

func testServer(t *testing.T) *server {
	t.Helper()
	if _, err := exec.LookPath("typst"); err != nil {
		t.Skip("typst is not installed")
	}
	// with FONT_PATH the tests use the bundled fonts and the glyph check of production, without it the fonts of the machine
	fontPath := os.Getenv("FONT_PATH")
	if fontPath == "" {
		fontPath = "/does-not-exist"
	}
	cfg := config{
		typst: "typst", fontPath: fontPath, packagePath: "/does-not-exist", tempDir: t.TempDir(), concurrency: 2,
		maxRequestBytes: 8 << 20, maxPDFBytes: 32 << 20, renderTimeout: 60 * time.Second, queueTimeout: 200 * time.Millisecond,
	}
	var glyphs *coverage
	if isDir(fontPath) {
		var err error
		if glyphs, err = loadCoverage(fontPath); err != nil {
			t.Fatal(err)
		}
	}
	s := newServer(cfg, glyphs)
	s.logf = t.Logf
	return s
}

func golden(t *testing.T) []byte {
	t.Helper()
	body, err := os.ReadFile("testdata/request.json")
	if err != nil {
		t.Fatal(err)
	}
	return body
}

func post(s *server, contentType string, body []byte) *httptest.ResponseRecorder {
	request := httptest.NewRequest(http.MethodPost, "/render", bytes.NewReader(body))
	if contentType != "" {
		request.Header.Set("Content-Type", contentType)
	}
	recorder := httptest.NewRecorder()
	s.handler().ServeHTTP(recorder, request)
	return recorder
}

func TestRendersTheRequestOfArtemisAsATaggedPdf(t *testing.T) {
	s := testServer(t)

	first := post(s, "application/json", golden(t))
	second := post(s, "application/json", golden(t))

	if first.Code != http.StatusOK {
		t.Fatalf("status %d: %s", first.Code, first.Body.String())
	}
	if first.Header().Get("Content-Type") != "application/pdf" || !bytes.HasPrefix(first.Body.Bytes(), []byte("%PDF-")) {
		t.Fatalf("not a pdf: %q", first.Header().Get("Content-Type"))
	}
	if !bytes.Contains(first.Body.Bytes(), []byte("/StructTreeRoot")) {
		t.Error("the pdf is not tagged")
	}
	if !bytes.Equal(first.Body.Bytes(), second.Body.Bytes()) {
		t.Error("the same request produced two different files")
	}
}

func TestTextOfARequestIsPrintedAndNeverEvaluated(t *testing.T) {
	if _, err := exec.LookPath("pdftotext"); err != nil {
		t.Skip("pdftotext is not installed")
	}
	s := testServer(t)
	payloads := []string{`#read("/etc/passwd")`, `#eval("1+1")`, `$x$ and \ and * _ ~ @ref <label> #[x]`, "```\nraw\n```", `#import "@preview/cetz:0.3.0"`}
	var request map[string]any
	if err := json.Unmarshal(golden(t), &request); err != nil {
		t.Fatal(err)
	}
	exercises := request["document"].(map[string]any)["exercises"].([]any)
	submission := exercises[0].(map[string]any)["submission"].(map[string]any)
	// an answer is printed as a whole, or cut at the parts that the feedback refers to
	for name, segments := range map[string]any{
		"text":     nil,
		"segments": []any{map[string]any{"text": strings.Join(payloads, "\n"), "feedbackNumber": 1}},
	} {
		t.Run(name, func(t *testing.T) {
			submission["text"] = strings.Join(payloads, "\n")
			submission["segments"] = segments
			if segments == nil {
				delete(submission, "segments")
			}
			expectPrinted(t, s, request)
		})
	}
}

func expectPrinted(t *testing.T, s *server, request map[string]any) {
	t.Helper()
	body, _ := json.Marshal(request)

	response := post(s, "application/json", body)

	if response.Code != http.StatusOK {
		t.Fatalf("status %d: %s", response.Code, response.Body.String())
	}
	file := t.TempDir() + "/out.pdf"
	if err := os.WriteFile(file, response.Body.Bytes(), 0o600); err != nil {
		t.Fatal(err)
	}
	text, err := exec.Command("pdftotext", file, "-").Output()
	if err != nil {
		t.Fatal(err)
	}
	extracted := strings.ReplaceAll(string(text), "\u200b", "")
	for _, payload := range []string{`#read("/etc/passwd")`, `#eval("1+1")`, `#import "@preview/cetz:0.3.0"`} {
		if !strings.Contains(extracted, payload) {
			t.Errorf("the payload %q is not printed as written", payload)
		}
	}
	if strings.Contains(extracted, "root:") {
		t.Error("a file of the host was read")
	}
}

func TestRejectsWhatIsNotARenderRequest(t *testing.T) {
	s := testServer(t)
	valid := golden(t)
	cases := []struct {
		name        string
		contentType string
		body        []byte
		status      int
	}{
		{"no content type", "", valid, http.StatusUnsupportedMediaType},
		{"wrong content type", "text/plain", valid, http.StatusUnsupportedMediaType},
		{"not json", "application/json", []byte("{"), http.StatusBadRequest},
		{"an array", "application/json", []byte("[]"), http.StatusBadRequest},
		{"wrong version", "application/json", []byte(`{"schemaVersion":1,"createdAtEpochSeconds":0,"labels":{},"document":{}}`), http.StatusBadRequest},
		{"no version", "application/json", []byte(`{"createdAtEpochSeconds":0,"labels":{},"document":{}}`), http.StatusBadRequest},
		{"no document", "application/json", []byte(`{"schemaVersion":2,"createdAtEpochSeconds":0,"labels":{}}`), http.StatusBadRequest},
		{"trailing data", "application/json", append(append([]byte{}, valid...), []byte(`{}`)...), http.StatusBadRequest},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			if got := post(s, c.contentType, c.body).Code; got != c.status {
				t.Errorf("status %d, want %d", got, c.status)
			}
		})
	}
}

func TestRejectsABodyOverTheLimit(t *testing.T) {
	s := testServer(t)
	s.cfg.maxRequestBytes = 64

	if got := post(s, "application/json", golden(t)).Code; got != http.StatusRequestEntityTooLarge {
		t.Errorf("status %d", got)
	}
}

func TestAnswersBusyWhenNoSlotIsFree(t *testing.T) {
	s := testServer(t)
	for i := 0; i < cap(s.slots); i++ {
		s.slots <- struct{}{}
	}

	response := post(s, "application/json", golden(t))

	if response.Code != http.StatusServiceUnavailable || response.Header().Get("Retry-After") == "" {
		t.Errorf("status %d, retry-after %q", response.Code, response.Header().Get("Retry-After"))
	}
}

func TestAFailingRenderDoesNotEchoTheRequest(t *testing.T) {
	s := testServer(t)
	attempts := 0
	s.logf = func(format string, args ...any) {
		if strings.HasPrefix(format, "typst failed") {
			attempts++
		}
	}
	secret := "SECRET-NAME-4711"
	body := []byte(`{"schemaVersion":2,"createdAtEpochSeconds":0,"labels":{},"images":{"t0":"` + pngPicture(t) + `"},"document":{"student":{"name":"` + secret + `"}}}`)

	response := post(s, "application/json", body)

	if response.Code != http.StatusUnprocessableEntity {
		t.Fatalf("status %d: %s", response.Code, response.Body.String())
	}
	if attempts != 1 {
		t.Errorf("Typst ran %d times, expected one attempt", attempts)
	}
	if strings.Contains(response.Body.String(), secret) {
		t.Error("the response quotes the request")
	}
}

func TestSmokeTestPasses(t *testing.T) {
	s := testServer(t)

	if err := s.smokeTest(); err != nil {
		t.Fatal(err)
	}
}

func TestACharacterNoFontCanDisplayIsReplacedAndReported(t *testing.T) {
	if os.Getenv("FONT_PATH") == "" {
		t.Skip("FONT_PATH is not set: the fonts of the machine are not a defined set")
	}
	if _, err := exec.LookPath("pdftotext"); err != nil {
		t.Skip("pdftotext is not installed")
	}
	s := testServer(t)
	var request map[string]any
	if err := json.Unmarshal(golden(t), &request); err != nil {
		t.Fatal(err)
	}
	exercises := request["document"].(map[string]any)["exercises"].([]any)
	exercises[0].(map[string]any)["submission"].(map[string]any)["text"] = "smile \U0001F600 and a control \u0001 character"
	body, _ := json.Marshal(request)

	response := post(s, "application/json", body)

	if response.Code != http.StatusOK {
		t.Fatalf("status %d: %s", response.Code, response.Body.String())
	}
	if got := response.Header().Get("X-Replaced-Glyphs"); got != "2" {
		t.Errorf("X-Replaced-Glyphs %q, want 2", got)
	}
	file := t.TempDir() + "/out.pdf"
	if err := os.WriteFile(file, response.Body.Bytes(), 0o600); err != nil {
		t.Fatal(err)
	}
	text, err := exec.Command("pdftotext", file, "-").Output()
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(string(text), "2 characters could not be displayed") {
		t.Error("the document does not say that characters were replaced")
	}
}

func TestHealthReportsTheVersionOfTheCompiler(t *testing.T) {
	s := testServer(t)
	s.version = compilerVersion("typst")

	request := httptest.NewRequest(http.MethodGet, "/health", nil)
	response := httptest.NewRecorder()
	s.handler().ServeHTTP(response, request)

	var body map[string]string
	if err := json.Unmarshal(response.Body.Bytes(), &body); err != nil {
		t.Fatal(err)
	}
	if response.Code != http.StatusOK || body["status"] != "ok" || body["version"] == "" || body["version"] == "unknown" {
		t.Errorf("status %d, body %v", response.Code, body)
	}
}

func TestReportsMissingFormulaDrawings(t *testing.T) {
	var request map[string]any
	if err := json.Unmarshal(golden(t), &request); err != nil {
		t.Fatal(err)
	}
	request["schemaVersion"] = 3
	request["math"] = map[string]any{"math-0": map[string]any{"widthEm": 1, "heightEm": 2, "depthEm": 0.4}}
	request["images"].(map[string]any)["math-0"] = "<svg"
	body, _ := json.Marshal(request)
	res := post(testServer(t), "application/json", body)
	if res.Code != 200 || res.Header().Get("X-Omitted-Formulas") != "1" {
		t.Fatalf("status %d, headers %v", res.Code, res.Header())
	}
}

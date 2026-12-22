package main

import (
	"bytes"
	"compress/zlib"
	"context"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"hash/crc32"
	"image"
	"image/png"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

const sorting = `@startuml sorting
class Policy {
  <color:grey>+configure()</color>
}
interface SortStrategy {
  <color:green>+performSort(List<Date>)</color>
}
class MergeSort
MergeSort -up-|> SortStrategy #green
Policy -right-> SortStrategy #grey: sortAlgorithm
hide empty fields
hide empty methods
@enduml`

func TestMain(m *testing.M) {
	if len(os.Args) == 2 && os.Args[1] == "worker" {
		if filepath.Base(os.Args[0]) == "stalled-worker" {
			// Simulates a library call that never observes context cancellation.
			_, _ = io.Copy(io.Discard, os.Stdin)
			os.Exit(0)
		}
		os.Exit(workerMain())
	}
	os.Exit(m.Run())
}

func testService(t *testing.T) http.Handler {
	t.Helper()
	pool := newPool(os.Args[0], 1)
	t.Cleanup(pool.close)
	return handler(pool)
}

func post(t *testing.T, h http.Handler, path, source string, dark bool) *httptest.ResponseRecorder {
	t.Helper()
	body, err := json.Marshal(map[string]any{"source": source, "dark": dark})
	if err != nil {
		t.Fatal(err)
	}
	r := httptest.NewRequest("POST", path, bytes.NewReader(body))
	r.Header.Set("Content-Type", "application/json")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestArtemisRendering(t *testing.T) {
	h := testService(t)
	for _, tc := range []struct {
		dark  bool
		color string
	}{{false, "#FFF"}, {true, "#303030"}} {
		w := post(t, h, "/render/svg", sorting, tc.dark)
		if w.Code != 200 || w.Header().Get("Content-Type") != "image/svg+xml" || !strings.Contains(w.Body.String(), "sortAlgorithm") || !strings.Contains(w.Body.String(), tc.color) {
			t.Fatalf("SVG dark=%v: %d %.350s", tc.dark, w.Code, w.Body)
		}
		if !strings.Contains(w.Header().Get("Content-Security-Policy"), "sandbox") || w.Header().Get("X-Content-Type-Options") != "nosniff" {
			t.Fatal("missing SVG isolation headers")
		}
	}
	custom := strings.Replace(sorting, "class Policy", "!theme cerulean\nclass Policy", 1)
	for _, dark := range []bool{true, false} {
		w := post(t, h, "/render/svg", custom, dark)
		if w.Code != 200 || !strings.Contains(w.Body.String(), "#2FA4E7") {
			t.Fatalf("custom theme: %d %.350s", w.Code, w.Body)
		}
	}
	w := post(t, h, "/render/png", sorting, true)
	if w.Code != 200 || w.Header().Get("Content-Type") != "image/png" {
		t.Fatalf("PNG: %d %.350s", w.Code, w.Body)
	}
	if _, err := png.Decode(w.Body); err != nil {
		t.Fatal(err)
	}
}

func TestThemesThatTheRendererDoesNotBundle(t *testing.T) {
	h := testService(t)
	for _, tc := range []struct {
		theme, color string
	}{{"plain", "#FFF"}, {"blueprint", "#0B3558"}} {
		source := strings.Replace(sorting, "class Policy", "!theme "+tc.theme+"\nclass Policy", 1)
		for _, dark := range []bool{false, true} {
			w := post(t, h, "/render/svg", source, dark)
			if w.Code != 200 || strings.Contains(w.Body.String(), "Cannot load theme") || !strings.Contains(w.Body.String(), "background:"+tc.color) {
				t.Fatalf("%s SVG dark=%v: %d %.350s", tc.theme, dark, w.Code, w.Body)
			}
		}
		w := post(t, h, "/render/png", source, false)
		if _, err := png.Decode(w.Body); w.Code != 200 || err != nil {
			t.Fatalf("%s PNG: %d %v", tc.theme, w.Code, err)
		}
		w = post(t, h, "/validate", source, false)
		if w.Code != 200 || w.Body.String() != `{"valid":true}` {
			t.Fatalf("%s validation: %d %s", tc.theme, w.Code, w.Body)
		}
	}
}

func TestValidationAndErrorImages(t *testing.T) {
	h := testService(t)
	for _, tc := range []struct {
		source string
		valid  bool
		line   int
	}{
		{sorting, true, 0}, {"@startuml\nAlice -> Bob: hello\n@enduml", true, 0},
		{"@startuml\nenum \"<color:grey>Result</color>\" as Result {\nOK\n}\nclass Handler\nHandler ..> Result : returns\n@enduml", true, 0},
		{"@startuml\nenum <color:grey>Result</color> {\nOK\n}\n@enduml", false, 2}, {"@startuml\nclass Unclosed", false, 0}, {"class Student", false, 1},
	} {
		w := post(t, h, "/validate", tc.source, true)
		var v struct {
			Valid   bool
			Line    int
			Message string
		}
		if err := json.Unmarshal(w.Body.Bytes(), &v); err != nil {
			t.Fatalf("%d %s", w.Code, w.Body)
		}
		if w.Code != 200 || v.Valid != tc.valid || (!v.Valid && (v.Line < 1 || v.Message == "")) || (tc.line > 0 && v.Line != tc.line) {
			t.Fatalf("validation %q: %d %s", tc.source, w.Code, w.Body)
		}
	}
	for _, format := range []string{"svg", "png"} {
		w := post(t, h, "/render/"+format, "@startuml\nenum <color:grey>Result</color> {\nOK\n}\n@enduml", false)
		if w.Code != 422 || !strings.HasPrefix(w.Header().Get("Content-Type"), "image/") {
			t.Fatalf("expected error image: %d %.300s", w.Code, w.Body)
		}
	}
}

func TestMissingBlockErrorImages(t *testing.T) {
	h := testService(t)
	for _, source := range []string{"class Student", "@startuml\nclass Student"} {
		svg := post(t, h, "/render/svg", source, false)
		if svg.Code != 422 || svg.Header().Get("Content-Type") != "image/svg+xml" || !strings.Contains(svg.Body.String(), "<svg") || !strings.Contains(svg.Body.String(), "No complete diagram found") {
			t.Errorf("missing block %q: SVG status %d, content type %s, body %.300s", source, svg.Code, svg.Header().Get("Content-Type"), svg.Body)
		}
		raster := post(t, h, "/render/png", source, true)
		if _, err := png.Decode(raster.Body); raster.Code != 422 || raster.Header().Get("Content-Type") != "image/png" || err != nil {
			t.Errorf("missing block %q: PNG status %d, content type %s, decode error %v", source, raster.Code, raster.Header().Get("Content-Type"), err)
		}
	}
}

func TestSandbox(t *testing.T) {
	h := testService(t)
	file := filepath.Join(t.TempDir(), "included.puml")
	if err := os.WriteFile(file, []byte("Alice -> Bob: PrivateMessage"), 0600); err != nil {
		t.Fatal(err)
	}
	w := post(t, h, "/render/svg", "@startuml\n!include "+file+"\n@enduml", false)
	if w.Code != 422 || strings.Contains(w.Body.String(), "PrivateMessage") {
		t.Fatalf("include: %d %.300s", w.Code, w.Body)
	}
	var requested atomic.Bool
	remote := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { requested.Store(true) }))
	defer remote.Close()
	w = post(t, h, "/render/svg", "@startuml\n!includeurl "+remote.URL+"/diagram.puml\n@enduml", false)
	if w.Code != 422 || requested.Load() {
		t.Fatalf("remote include: HTTP %d, requested %t", w.Code, requested.Load())
	}
}

func TestLimits(t *testing.T) {
	h := testService(t)
	for _, tc := range []struct {
		source string
		code   int
	}{{" ", 400}, {strings.Repeat("😀", 5001), 413}, {strings.Repeat("😀", 5000), 200}} {
		w := post(t, h, "/validate", tc.source, false)
		if w.Code != tc.code {
			t.Fatalf("length %d: %d %s", len(tc.source), w.Code, w.Body)
		}
	}
	w := post(t, h, "/render/png", "@startuml\nskinparam dpi 5000\nAlice -> Bob: hello\n@enduml", false)
	if w.Code != 413 {
		t.Fatalf("oversize raster: %d", w.Code)
	}
}

func TestRasterWithViewBoxDimensions(t *testing.T) {
	w := post(t, testService(t), "/render/png", "@startuml\nskinparam svgDimensionStyle false\nAlice -> Bob: hi\n@enduml", false)
	if _, err := png.DecodeConfig(w.Body); w.Code != 200 || err != nil {
		t.Fatalf("expected PNG with custom SVG sizing: status %d, error %v", w.Code, err)
	}
}

func TestWorkerCancellation(t *testing.T) {
	stalled := filepath.Join(t.TempDir(), "stalled-worker")
	if err := os.Symlink(os.Args[0], stalled); err != nil {
		t.Fatal(err)
	}
	p := newPool(stalled, 1)
	defer p.close()
	ctx, cancel := context.WithTimeout(context.Background(), 200*time.Millisecond)
	defer cancel()
	if _, err := p.run(ctx, job{Path: "/validate", Source: sorting}); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("stalled worker: %v", err)
	}
	p.executable = os.Args[0]
	res, err := p.run(context.Background(), job{Path: "/validate", Source: sorting})
	if err != nil || res.Status != 200 {
		t.Fatalf("recovery: %v %v", res, err)
	}
}

// inlineImageWithoutPixels is a diagram with an inline PNG that declares 5500 x 5500 pixels but holds none. Its decoder
// allocates the whole image, 115 MiB, before it finds the pixels missing: more than a worker's soft memory limit, less
// than its hard one, so the worker replies.
func inlineImageWithoutPixels(t *testing.T) string {
	t.Helper()
	var image bytes.Buffer
	image.WriteString("\x89PNG\r\n\x1a\n")
	chunk := func(kind string, data []byte) {
		image.Write(binary.BigEndian.AppendUint32(nil, uint32(len(data))))
		image.WriteString(kind)
		image.Write(data)
		image.Write(binary.BigEndian.AppendUint32(nil, crc32.ChecksumIEEE(append([]byte(kind), data...))))
	}
	// 8-bit RGBA
	chunk("IHDR", append(binary.BigEndian.AppendUint32(binary.BigEndian.AppendUint32(nil, 5500), 5500), 8, 6, 0, 0, 0))
	var pixels bytes.Buffer
	compressor := zlib.NewWriter(&pixels)
	if _, err := compressor.Write(make([]byte, 16)); err != nil || compressor.Close() != nil {
		t.Fatal("cannot compress the pixel data")
	}
	chunk("IDAT", pixels.Bytes())
	chunk("IEND", nil)
	return "@startuml\nrectangle \"<img:data:image/png;base64," + base64.StdEncoding.EncodeToString(image.Bytes()) + ">\" as R\n@enduml"
}

// The runtime keeps the memory of a large allocation mapped, and on Linux RLIMIT_DATA counts it, so a worker could fail the
// next request, which may come from someone else.
func TestWorkerReplacedAfterLargeAllocation(t *testing.T) {
	p := newPool(os.Args[0], 1)
	defer p.close()
	kept := func(source string) bool {
		t.Helper()
		res, err := p.run(context.Background(), job{Path: "/render/svg", Source: source})
		if err != nil || res.Status != 200 {
			t.Fatalf("render: %d %v", res.Status, err)
		}
		w := <-p.idle
		defer func() { p.idle <- w }()
		return w.cmd != nil
	}
	if !kept(sorting) {
		t.Fatal("worker replaced after an ordinary render")
	}
	if kept(inlineImageWithoutPixels(t)) {
		t.Fatal("worker kept after a render that left most of its memory limit mapped")
	}
	if !kept(sorting) {
		t.Fatal("replacement worker did not render")
	}
}

func TestPublicQueueLeavesCapacityForPrivateValidation(t *testing.T) {
	pool := newPool(os.Args[0], 2)
	defer pool.close()
	h := handler(pool)
	// Keep the workers busy until a burst on the nginx route reaches its queue limit.
	first, second := <-pool.idle, <-pool.idle
	ctx, cancel := context.WithCancel(context.Background())
	count := cap(pool.admitted) + 1
	replies := make(chan int, count)
	for range count {
		go func() {
			r := httptest.NewRequestWithContext(ctx, http.MethodPost, "/render/svg", strings.NewReader(`{"source":"@startuml\nclass A\n@enduml"}`))
			r.Header.Set("Content-Type", "application/json")
			r.Header.Set("X-Artemis-Public-Render", "1")
			w := httptest.NewRecorder()
			h.ServeHTTP(w, r)
			replies <- w.Code
		}()
	}
	status := <-replies
	admitted := len(pool.admitted)
	pool.idle <- first
	pool.idle <- second
	private := post(t, h, "/validate", sorting, false)
	cancel()
	for i := 1; i < count; i++ {
		<-replies
	}
	if status != http.StatusServiceUnavailable || admitted > 1 || private.Code != http.StatusOK {
		t.Fatalf("public overflow status %d, public jobs in shared pool %d, private status %d", status, admitted, private.Code)
	}
}

func TestBoundedQueue(t *testing.T) {
	p := newPool(os.Args[0], 1)
	defer p.close()
	// Hold the only worker while requests fill the queue.
	w := <-p.idle
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	results := make(chan error, cap(p.admitted))
	for range cap(p.admitted) {
		go func() { _, err := p.run(ctx, job{Path: "/validate", Source: sorting}); results <- err }()
	}
	for len(p.admitted) < cap(p.admitted) && ctx.Err() == nil {
		time.Sleep(time.Millisecond)
	}
	if ctx.Err() != nil {
		p.idle <- w
		t.Fatal("queue did not fill")
	}
	_, err := p.run(ctx, job{Path: "/validate", Source: sorting})
	p.idle <- w
	if !errors.Is(err, errBusy) {
		t.Fatalf("overflow: %v", err)
	}
	for range cap(p.admitted) {
		if err := <-results; err != nil {
			t.Fatal(err)
		}
	}
}

func TestHTTPContracts(t *testing.T) {
	h := testService(t)
	for _, tc := range []struct {
		method, path, body, contentType string
		code                            int
	}{
		{"GET", "/health", "", "", 200}, {"GET", "/render/svg", "", "", 405},
		{"POST", "/validate", `{"source":"hello"} trailing`, "application/json", 400},
		{"POST", "/validate", `{"source":"hello"}`, "text/plain", 415},
		{"POST", "/validate", strings.Repeat(" ", 65537), "application/json", 413},
	} {
		r := httptest.NewRequest(tc.method, tc.path, strings.NewReader(tc.body))
		r.Header.Set("Content-Type", tc.contentType)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code != tc.code {
			t.Fatalf("%s %s: %d %s", tc.method, tc.path, w.Code, w.Body)
		}
	}
}

// Keep these cases aligned with PlantUmlIntegrationTest. The public nginx route bypasses the Java service.
func TestPublicDiagramPolicy(t *testing.T) {
	h := testService(t)
	public := func(path, source string) int {
		t.Helper()
		body, err := json.Marshal(renderRequest{Source: source})
		if err != nil {
			t.Fatal(err)
		}
		r := httptest.NewRequest(http.MethodPost, path, bytes.NewReader(body))
		r.Header.Set("Content-Type", "application/json")
		r.Header.Set("X-Artemis-Public-Render", "1")
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		return w.Code
	}
	var pixel bytes.Buffer
	if err := png.Encode(&pixel, image.NewRGBA(image.Rect(0, 0, 1, 1))); err != nil {
		t.Fatal(err)
	}
	withImage := "@startuml\nrectangle \"<img:data:image/png;base64," + base64.StdEncoding.EncodeToString(pixel.Bytes()) + ">\" as R\n@enduml"
	// The worker refuses an image or a sprite that the checks on the submitted text missed.
	for _, source := range []string{
		strings.Replace(withImage, "data:", "%chr(100)ata:", 1),
		"@startuml\n%string(\"spr\")ite s [2x2/16] {\nFF\nFF\n}\nclass Person\n@enduml",
	} {
		for isPublic, want := range map[bool]int{true: http.StatusBadRequest, false: http.StatusOK} {
			if res := render(job{Source: source, Path: "/render/svg", Public: isPublic}); res.Status != want {
				t.Errorf("worker with public=%t returned %d for %q, want %d", isPublic, res.Status, source, want)
			}
		}
	}
	for _, path := range []string{"/render/svg", "/render/png"} {
		if code := public(path, withImage); code != http.StatusBadRequest {
			t.Errorf("%s with inline image returned %d, want 400", path, code)
		}
		if w := post(t, h, path, withImage, false); w.Code != http.StatusOK {
			t.Errorf("private %s with inline image returned %d", path, w.Code)
		}
		// The preprocessor assembles these markers, so the submitted text does not contain them.
		for _, assembled := range []string{"%chr(100)ata:", "%string(\"da\")ta:", "%substr(\"xdata:\", 1)", "da\\\nta:", "da\\\r\n  ta:", "da\\\rta:", "%\\\rchr(100)ata:", "%chr\\\n(100)ata:"} {
			for _, source := range []string{
				strings.Replace(withImage, "data:", assembled, 1),
				"@startuml\nsprite $s " + assembled + "image/png;base64," + base64.StdEncoding.EncodeToString(pixel.Bytes()) + "\nrectangle \"<$s>\" as R\n@enduml",
			} {
				if code := public(path, source); code != http.StatusBadRequest {
					t.Errorf("%s with an image assembled by %q returned %d, want 400", path, assembled, code)
				}
			}
		}
		for _, sprite := range []string{
			"sprite $s [4x4/16] {\nFFFF\nFFFF\nFFFF\nFFFF\n}", "sprite s <svg viewBox=\"0 0 9 9\"><image href=\"&#100;ata:image/png;base64,AA\"/></svg>",
			"  SPRITE s {\n<svg></svg>\n}", "spr\\\rite s <svg></svg>", "/' c '/ sprite s <svg></svg>", "sprite $\u00B2 <svg></svg>",
		} {
			if code := public(path, "@startuml\n!pragma svgparser sax\n"+sprite+"\nclass Person\n@enduml"); code != http.StatusBadRequest {
				t.Errorf("%s with %q returned %d, want 400", path, sprite, code)
			}
		}
		if code := public(path, "@startuml\nsprite -> Player : moves\nPlayer --> sprite : hits [target]\n@enduml"); code != http.StatusOK {
			t.Errorf("%s with a participant named sprite returned %d", path, code)
		}
		for _, directive := range []string{
			"!$count = 3", "  !while $count > 0", "!procedure $draw()", "!function $name()", "!foreach $item in $items",
			"!include other.puml", "!define NAME value", "!IF %true()", "/'c'/!$count = 3", "/' a\n comment '/ !$count = 3",
			"\u00A0!$count = 3", "Alice -> Bob : /'\n!$count = 3\n'/", "/'/ !$count = 3", "Alice -> Bob : /' x\n/' y '/ !$count = 3",
			"'/\n/'/ !$count = 3", "\ufeff!define NAME value", "class A\r!themeExtra", "!pragma2", "!theme/'c'/Extra",
		} {
			if code := public(path, "@startuml\n"+directive+"\nclass Person\n@enduml"); code != http.StatusBadRequest {
				t.Errorf("%s with %q returned %d, want 400", path, directive, code)
			}
		}
		if code := public(path, "@startuml\n!theme plain\n!pragma layout smetana\n/' a comment '/\nclass Person\nnote right of Person : Hello! 100% (done)\n@enduml"); code != http.StatusOK {
			t.Errorf("%s with theme and pragma returned %d", path, code)
		}
	}
}

package main

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"log"
	"mime"
	"net/http"
	"os"
	"os/exec"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// schemaVersion is the version of the render request this build understands. Artemis writes the same number, see ExamSummaryRenderRequestDTO.
const schemaVersion = 1

type server struct {
	cfg    config
	slots  chan struct{}
	glyphs *coverage
	// version of the compiler, reported by /health
	version string
	logf    func(format string, args ...any)
}

func newServer(cfg config, glyphs *coverage) *server {
	return &server{cfg: cfg, slots: make(chan struct{}, cfg.concurrency), glyphs: glyphs, logf: log.Printf}
}

func (s *server) handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /health", s.serveHealth)
	mux.HandleFunc("POST /render", s.serveRender)
	return mux
}

// serveHealth answers once the start-up render has worked. The version follows the convention of Artemis for extension services: a top-level "version".
func (s *server) serveHealth(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(map[string]string{"status": "ok", "version": s.version})
}

func (s *server) serveRender(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	mediaType, _, err := mime.ParseMediaType(r.Header.Get("Content-Type"))
	if err != nil || mediaType != "application/json" {
		http.Error(w, "Expected application/json", http.StatusUnsupportedMediaType)
		return
	}
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, s.cfg.maxRequestBytes))
	if err != nil {
		if _, ok := errors.AsType[*http.MaxBytesError](err); ok {
			http.Error(w, "Request body too large", http.StatusRequestEntityTooLarge)
		} else {
			http.Error(w, "Unreadable request body", http.StatusBadRequest)
		}
		return
	}
	prepared, createdAt, replaced, problem := s.prepare(body)
	if problem != "" {
		http.Error(w, problem, http.StatusBadRequest)
		return
	}
	pdf, err := s.render(r.Context(), prepared, createdAt)
	switch {
	case errors.Is(err, errBusy):
		w.Header().Set("Retry-After", "2")
		http.Error(w, "Renderer busy", http.StatusServiceUnavailable)
		return
	case errors.Is(err, context.DeadlineExceeded):
		http.Error(w, "Render timed out", http.StatusGatewayTimeout)
		return
	case errors.Is(err, context.Canceled):
		return
	case errors.Is(err, errRenderFailed):
		http.Error(w, "The document could not be rendered", http.StatusUnprocessableEntity)
		return
	case err != nil:
		s.logf("render error: %v", err)
		http.Error(w, "Renderer unavailable", http.StatusServiceUnavailable)
		return
	}
	w.Header().Set("Content-Type", "application/pdf")
	w.Header().Set("X-Replaced-Glyphs", strconv.Itoa(replaced))
	w.Header().Set("Content-Length", strconv.Itoa(len(pdf)))
	_, _ = w.Write(pdf)
}

// prepare checks the request and cleans its strings. A problem is described for the caller, and never quotes the request.
func (s *server) prepare(body []byte) (prepared []byte, createdAt int64, replaced int, problem string) {
	var head struct {
		SchemaVersion         *int           `json:"schemaVersion"`
		CreatedAtEpochSeconds *int64         `json:"createdAtEpochSeconds"`
		Document              map[string]any `json:"document"`
		Labels                map[string]any `json:"labels"`
	}
	if err := json.Unmarshal(body, &head); err != nil {
		return nil, 0, 0, "Expected a JSON object"
	}
	if head.SchemaVersion == nil || *head.SchemaVersion != schemaVersion {
		return nil, 0, 0, "Unsupported schemaVersion, expected " + strconv.Itoa(schemaVersion)
	}
	if head.CreatedAtEpochSeconds == nil || head.Document == nil || head.Labels == nil {
		return nil, 0, 0, "Expected createdAtEpochSeconds, labels and document"
	}
	covers := func(rune) bool { return true }
	if s.glyphs != nil {
		covers = s.glyphs.covers
	}
	prepared, replaced, err := sanitize(body, covers)
	if err != nil {
		return nil, 0, 0, "Expected a JSON object"
	}
	return prepared, *head.CreatedAtEpochSeconds, replaced, ""
}

func envOr(name, fallback string) string {
	if value := os.Getenv(name); value != "" {
		return value
	}
	return fallback
}

func envInt(name string, fallback int) int {
	if value, err := strconv.Atoi(os.Getenv(name)); err == nil && value > 0 {
		return value
	}
	return fallback
}

func loadConfig() config {
	return config{
		typst:           envOr("TYPST_BIN", "typst"),
		fontPath:        envOr("FONT_PATH", "/fonts"),
		packagePath:     envOr("PACKAGE_PATH", "/packages"),
		tempDir:         envOr("RENDER_TMPDIR", os.TempDir()),
		concurrency:     envInt("RENDER_CONCURRENCY", 2),
		maxRequestBytes: int64(envInt("MAX_REQUEST_MB", 16)) << 20,
		maxPDFBytes:     int64(envInt("MAX_PDF_MB", 64)) << 20,
		renderTimeout:   time.Duration(envInt("RENDER_TIMEOUT_SECONDS", 60)) * time.Second,
		queueTimeout:    2 * time.Second,
	}
}

func main() {
	if len(os.Args) == 2 && os.Args[1] == "healthcheck" {
		client := http.Client{Timeout: 2 * time.Second}
		res, err := client.Get("http://127.0.0.1:8080/health")
		if err != nil {
			os.Exit(1)
		}
		res.Body.Close()
		if res.StatusCode != http.StatusOK {
			os.Exit(1)
		}
		return
	}
	if len(os.Args) != 1 {
		os.Exit(2)
	}
	cfg := loadConfig()
	var glyphs *coverage
	if isDir(cfg.fontPath) {
		var err error
		if glyphs, err = loadCoverage(cfg.fontPath); err != nil {
			log.Fatalf("cannot read the fonts: %v", err)
		}
	} else {
		log.Printf("no font directory %s: system fonts are used and no character is replaced", cfg.fontPath)
	}
	s := newServer(cfg, glyphs)
	if err := s.smokeTest(); err != nil {
		log.Fatalf("the renderer does not work: %v", err)
	}
	s.version = compilerVersion(cfg.typst)

	httpServer := http.Server{
		Addr: ":8080", Handler: s.handler(),
		ReadHeaderTimeout: 3 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      cfg.renderTimeout + 30*time.Second,
		IdleTimeout:       30 * time.Second,
		MaxHeaderBytes:    8192,
	}
	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGTERM, syscall.SIGINT)
	go func() {
		<-stop
		ctx, cancel := context.WithTimeout(context.Background(), cfg.renderTimeout+5*time.Second)
		defer cancel()
		_ = httpServer.Shutdown(ctx)
	}()
	log.Printf("exam-pdf renderer listening on %s with %d slots", httpServer.Addr, cfg.concurrency)
	if err := httpServer.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Fatal(err)
	}
}

// smokeTest renders a minimal document, so that a missing binary, font or template fails at startup and not with the first student.
func (s *server) smokeTest() error {
	request := map[string]any{
		"schemaVersion": schemaVersion, "createdAtEpochSeconds": 0, "contentHash": "0000000000000000", "labels": map[string]any{},
		"document": map[string]any{
			"meta":      map[string]any{"generatedAt": "2000-01-01T00:00:00", "rendererVersion": "0", "language": "en", "timeZone": "UTC", "viewProfile": "STUDENT"},
			"exam":      map[string]any{"examId": 1, "courseId": 1, "title": "Smoke test", "courseTitle": "Smoke test", "examMode": "REAL"},
			"student":   map[string]any{"studentExamId": 1, "name": "Smoke", "login": "smoke", "testRun": false, "submitted": true},
			"exercises": []any{},
		},
	}
	body, err := json.Marshal(request)
	if err != nil {
		return err
	}
	prepared, createdAt, _, problem := s.prepare(body)
	if problem != "" {
		return errors.New(problem)
	}
	ctx, cancel := context.WithTimeout(context.Background(), s.cfg.renderTimeout)
	defer cancel()
	_, err = s.render(ctx, prepared, createdAt)
	return err
}

// compilerVersion is the version number of Typst, for example "0.15.1", or "unknown" if the compiler does not tell.
func compilerVersion(typst string) string {
	out, err := exec.Command(typst, "--version").Output()
	if err != nil {
		return "unknown"
	}
	// "typst 0.15.1 (abcdef12)"
	if fields := strings.Fields(string(out)); len(fields) >= 2 && len(fields[1]) <= 32 {
		return fields[1]
	}
	return "unknown"
}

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
	"os/signal"
	"regexp"
	"strings"
	"syscall"
	"time"
	"unicode/utf16"
)

const (
	renderTimeout  = 8 * time.Second
	maxSourceUnits = 10000
	// An escaped UTF-16 code unit can occupy six bytes in JSON.
	maxRequestBytes = 64 << 10
	maxImageBytes   = 4 << 20

	publicImageMessage = "Public diagrams cannot contain image data URLs or sprite definitions"
)

type renderRequest struct {
	Source string `json:"source"`
	Dark   bool   `json:"dark"`
}

type job struct {
	Source string
	Dark   bool
	Path   string
	// Public marks an anonymous request, whose preprocessed source must not contain an image either.
	Public bool
}

type response struct {
	Status int
	Type   string
	Body   []byte
}

func message(status int, text string) response {
	return response{status, "text/plain; charset=utf-8", []byte(text)}
}

// Mirror PlantUmlService for anonymous requests that never go through the Artemis API.
// A directive can start a line or follow a block comment, even when the comment spans lines.
var (
	directiveStart   = regexp.MustCompile(`(?m)(?:^|\r|'/)[\s\v\p{Z}\x{FEFF}]*!`)
	allowedDirective = regexp.MustCompile(`(?i)^(?:theme|pragma)\b`)
	blockComment     = regexp.MustCompile(`(?s)/'.*?'/`)
	imageDataURL     = regexp.MustCompile(`(?i)data:image/`)
	builtInFunction  = regexp.MustCompile(`%[A-Za-z_]\w*\s*\(`)
	// The renderer ends a line at \r as well.
	continuedLine = regexp.MustCompile(`\\(?:\r\n|\r|\n)\s*`)
	// A sprite definition embeds an image. An SVG sprite can even encode the data URL as XML entities.
	spriteDefinition = regexp.MustCompile(`(?im)(?:^|\r|'/)[\s\v\p{Z}\x{FEFF}]*sprite[\s\v\p{Z}]+\$?[-.\w\p{L}\p{N}/]+[\s\v\p{Z}]*(?:[<{\[]|data:)`)
)

func unsupportedDirective(source string) bool {
	for _, match := range directiveStart.FindAllStringIndex(source, -1) {
		if !allowedDirective.MatchString(source[match[1]:]) {
			return true
		}
	}
	return false
}

// publicSourceProblem explains why an anonymous request may not render the source, or returns an empty string.
func publicSourceProblem(source string) string {
	// Whether the renderer sees a comment depends on its position, and the preprocessor joins continued lines.
	plain := blockComment.ReplaceAllString(source, "")
	for _, text := range []string{source, plain, continuedLine.ReplaceAllString(source, ""), continuedLine.ReplaceAllString(plain, "")} {
		switch {
		case unsupportedDirective(text):
			return "Only the directives !theme and !pragma are supported in a diagram"
		case builtInFunction.MatchString(text):
			// A function such as %chr could assemble an image that none of these checks sees.
			return "Public diagrams cannot call preprocessor functions"
		case imageDataURL.MatchString(text), spriteDefinition.MatchString(text):
			// Even SVG output can decode an embedded raster before any output limit applies.
			return publicImageMessage
		}
	}
	return ""
}

func handler(pool *workerPool) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /health", func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(http.StatusOK) })
	// Keep anonymous traffic outside the shared queue until one public job can run. Even a full public
	// backlog can take only one of the two workers. Private requests can use both workers when available.
	publicQueue := make(chan struct{}, 9)
	publicActive := make(chan struct{}, 1)
	runPublic := func(ctx context.Context, req job) (response, error) {
		select {
		case publicQueue <- struct{}{}:
			defer func() { <-publicQueue }()
		default:
			return response{}, errBusy
		}
		select {
		case publicActive <- struct{}{}:
			defer func() { <-publicActive }()
			return pool.run(ctx, req)
		case <-ctx.Done():
			return response{}, ctx.Err()
		}
	}
	serve := func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Content-Security-Policy", "sandbox; default-src 'none'; img-src data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'")
		mt, _, err := mime.ParseMediaType(r.Header.Get("Content-Type"))
		if err != nil || mt != "application/json" {
			http.Error(w, "Expected application/json", http.StatusUnsupportedMediaType)
			return
		}
		body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxRequestBytes))
		if err != nil {
			if _, ok := errors.AsType[*http.MaxBytesError](err); ok {
				http.Error(w, "Request body too large", http.StatusRequestEntityTooLarge)
			} else {
				http.Error(w, "Unreadable request body", http.StatusBadRequest)
			}
			return
		}
		var input renderRequest
		if json.Unmarshal(body, &input) != nil || strings.TrimSpace(input.Source) == "" {
			http.Error(w, "Expected a non-empty diagram source", http.StatusBadRequest)
			return
		}
		units := 0
		for _, c := range input.Source {
			units += utf16.RuneLen(c)
		}
		if units > maxSourceUnits {
			http.Error(w, "Diagram exceeds 10000 UTF-16 code units", http.StatusRequestEntityTooLarge)
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), renderTimeout)
		defer cancel()
		run := pool.run
		public := r.Header.Get("X-Artemis-Public-Render") == "1"
		if public {
			if reason := publicSourceProblem(input.Source); reason != "" {
				http.Error(w, reason, http.StatusBadRequest)
				return
			}
			run = runPublic
		}
		res, err := run(ctx, job{input.Source, input.Dark, r.URL.Path, public})
		switch {
		case errors.Is(err, errBusy):
			w.Header().Set("Retry-After", "1")
			http.Error(w, "Renderer busy", http.StatusServiceUnavailable)
			return
		case errors.Is(err, context.DeadlineExceeded):
			http.Error(w, "Render timed out", http.StatusGatewayTimeout)
			return
		case err != nil:
			http.Error(w, "Renderer unavailable", http.StatusServiceUnavailable)
			return
		}
		w.Header().Set("Content-Type", res.Type)
		w.WriteHeader(res.Status)
		_, _ = w.Write(res.Body)
	}
	for _, path := range []string{"/render/svg", "/render/png", "/validate"} {
		mux.HandleFunc("POST "+path, serve)
	}
	return mux
}

func main() {
	if len(os.Args) == 2 {
		switch os.Args[1] {
		case "worker":
			os.Exit(workerMain(mappedMemory))
		case "healthcheck":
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
	}
	if len(os.Args) != 1 {
		os.Exit(2)
	}
	executable, err := os.Executable()
	if err != nil {
		log.Fatal(err)
	}
	pool := newPool(executable, 2)

	server := http.Server{
		Addr: ":8080", Handler: handler(pool),
		ReadHeaderTimeout: 3 * time.Second,
		ReadTimeout:       5 * time.Second,
		WriteTimeout:      15 * time.Second,
		IdleTimeout:       30 * time.Second,
		MaxHeaderBytes:    8192,
	}
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	go func() { <-ctx.Done(); _ = server.Close() }()
	err = server.ListenAndServe()
	pool.close()
	if !errors.Is(err, http.ErrServerClosed) {
		log.Fatal(err)
	}
}

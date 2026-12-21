// The Artemis converter listens only on a private container network.
package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"mime"
	"net/http"
	"os"
	"os/signal"
	"runtime/debug"
	"strings"
	"syscall"
	"time"
)

const (
	address   = ":8000"
	maxInput  = 4 << 20
	maxOutput = 16 << 20
	parallel  = 2
	queueSize = 12
)

func main() {
	switch {
	case len(os.Args) == 2 && os.Args[1] == "worker":
		if err := serveWorker(os.Stdin, os.Stdout); err != nil {
			os.Exit(1)
		}
	case len(os.Args) == 2 && os.Args[1] == "health":
		client := http.Client{Timeout: 2 * time.Second}
		resp, err := client.Get("http://127.0.0.1" + address + "/health")
		if err != nil || resp.StatusCode != http.StatusOK {
			os.Exit(1)
		}
		resp.Body.Close()
	default:
		if err := serve(); err != nil {
			log.Fatal(err)
		}
	}
}

func serve() error {
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGTERM, os.Interrupt)
	defer stop()
	pool := newPool(parallel, queueSize)
	defer pool.close()
	srv := http.Server{Addr: address, Handler: routes(pool), ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout: 10 * time.Second, WriteTimeout: 55 * time.Second, IdleTimeout: 60 * time.Second, MaxHeaderBytes: 16 << 10}
	done := make(chan error, 1)
	go func() { done <- srv.ListenAndServe() }()
	select {
	case err := <-done:
		return err
	case <-ctx.Done():
		shutdown, cancel := context.WithTimeout(context.Background(), 35*time.Second)
		defer cancel()
		return srv.Shutdown(shutdown)
	}
}

func rendererVersion() string {
	if info, ok := debug.ReadBuildInfo(); ok {
		for _, dep := range info.Deps {
			if dep.Path == "github.com/ls1intum/Apollon/go-renderer" {
				return strings.TrimPrefix(dep.Version, "v")
			}
		}
	}
	return "development"
}

func routes(p *pool) http.Handler {
	mux := http.NewServeMux()
	version := rendererVersion()
	mux.HandleFunc("GET /health", func(w http.ResponseWriter, _ *http.Request) { fmt.Fprint(w, "OK") })
	mux.HandleFunc("GET /api/converter/status", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]string{"status": "OK", "version": version})
	})
	mux.HandleFunc("POST /api/converter/pdf", p.convert)
	mux.HandleFunc("POST /api/converter/svg", p.convert)
	return mux
}

func fail(w http.ResponseWriter, status int, code string) {
	if status == http.StatusServiceUnavailable {
		w.Header().Set("Retry-After", "2")
	}
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	json.NewEncoder(w).Encode(map[string]string{"error": code})
}

// Reserve capacity before reading any potentially large request bodies.
func (p *pool) convert(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	kind, err := format(r)
	if err != nil {
		fail(w, 400, "INVALID_OPTION")
		return
	}
	if content, _, err := mime.ParseMediaType(r.Header.Get("Content-Type")); err != nil || content != "application/json" {
		fail(w, 415, "EXPECTED_JSON")
		return
	}
	select {
	case p.admitted <- struct{}{}:
		defer func() { <-p.admitted }()
	default:
		fail(w, 503, "BUSY")
		return
	}
	data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxInput))
	if err != nil {
		var limit *http.MaxBytesError
		if errors.As(err, &limit) {
			fail(w, 413, "BODY_TOO_LARGE")
		} else {
			fail(w, 400, "INVALID_BODY")
		}
		return
	}
	if !validJSON(data) {
		fail(w, 400, "INVALID_JSON")
		return
	}
	output, err := p.render(r.Context(), kind, data)
	switch {
	case errors.Is(err, errBusy):
		fail(w, 503, "BUSY")
	case errors.Is(err, context.DeadlineExceeded):
		fail(w, 504, "TIMEOUT")
	case errors.Is(err, context.Canceled):
		return
	case err != nil:
		fail(w, 500, "RENDER_FAILED")
	case len(output) == 0:
		fail(w, 422, "UNSUPPORTED_MODEL")
	default:
		if kind == pdf {
			w.Header().Set("Content-Type", "application/pdf")
		} else {
			w.Header().Set("Content-Type", "image/svg+xml")
			w.Header().Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; font-src data:; sandbox")
		}
		w.Write(output)
	}
}

func format(r *http.Request) (byte, error) {
	if r.URL.Path == "/api/converter/pdf" {
		return pdf, nil
	}
	switch r.URL.Query().Get("embedFonts") {
	case "", "true":
		return embeddedSVG, nil
	case "false":
		return svg, nil
	default:
		return 0, errors.New("invalid embedFonts")
	}
}

// Distinguish invalid JSON (400) from valid but unsupported models (422).
func validJSON(body []byte) bool {
	var envelope struct{ Model json.RawMessage }
	if err := json.Unmarshal(body, &envelope); err != nil {
		return json.Valid(body)
	}
	if len(envelope.Model) == 0 || envelope.Model[0] != '"' {
		return true
	}
	var model string
	return json.Unmarshal(envelope.Model, &model) == nil && json.Valid([]byte(model))
}

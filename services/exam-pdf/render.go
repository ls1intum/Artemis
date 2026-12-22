package main

import (
	"bytes"
	"context"
	_ "embed"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"time"
)

// The template is part of the binary: nothing a request carries decides which Typst source runs.
//
//go:embed template/exam-summary.typ
var template []byte

var (
	errBusy         = errors.New("renderer busy")
	errRenderFailed = errors.New("render failed")
)

// job is a checked request: the data of the template and the picture files next to it.
type job struct {
	root      map[string]any
	files     map[string][]byte
	createdAt int64
	replaced  int
}

// config is read from the environment once.
type config struct {
	typst           string
	fontPath        string
	packagePath     string
	tempDir         string
	concurrency     int
	maxRequestBytes int64
	maxPDFBytes     int64
	renderTimeout   time.Duration
	queueTimeout    time.Duration
}

// capture keeps the first bytes of what a process writes, so that a noisy failure cannot fill the memory.
type capture struct {
	buffer bytes.Buffer
	limit  int
}

func (c *capture) Write(p []byte) (int, error) {
	if room := c.limit - c.buffer.Len(); room > 0 {
		c.buffer.Write(p[:min(room, len(p))])
	}
	return len(p), nil
}

// render returns the PDF of one request.
//
// A picture is an addition to a text that is printed in any case, and an uploaded file can be damaged in a way that only the compiler notices. A document that fails with
// pictures is therefore rendered once more without them, and the template prints the alternative texts.
func (s *server) render(ctx context.Context, request *job) ([]byte, error) {
	select {
	case s.slots <- struct{}{}:
		defer func() { <-s.slots }()
	case <-time.After(s.cfg.queueTimeout):
		return nil, errBusy
	case <-ctx.Done():
		return nil, ctx.Err()
	}

	runCtx, cancel := context.WithTimeout(ctx, s.cfg.renderTimeout)
	defer cancel()
	// pictures are decoded here, so this needs a slot as well
	request.files = takeImages(request.root)
	covers := func(rune) bool { return true }
	if s.glyphs != nil {
		covers = s.glyphs.covers
	}
	request.replaced = sanitize(request.root, covers)
	pdf, err := s.compile(runCtx, request)
	if _, hasImages := request.root["images"]; hasImages && errors.Is(err, errRenderFailed) {
		s.logf("rendering again without the pictures")
		delete(request.root, "images")
		request.files = nil
		pdf, err = s.compile(runCtx, request)
	}
	return pdf, err
}

// compile runs the template against one request.
//
// Typst runs in a directory of its own that holds the template, the request and its pictures, and nothing else: --root keeps it from reading anything outside, the environment is empty,
// the fonts are the bundled ones and the container has no network. The PDF is tagged and has to pass the PDF/UA-1 checks of the export.
func (s *server) compile(ctx context.Context, request *job) ([]byte, error) {
	data, err := encodeRequest(request.root)
	if err != nil {
		return nil, err
	}
	dir, err := os.MkdirTemp(s.cfg.tempDir, "render-")
	if err != nil {
		return nil, err
	}
	defer os.RemoveAll(dir)
	if err := os.WriteFile(filepath.Join(dir, "exam-summary.typ"), template, 0o600); err != nil {
		return nil, err
	}
	if err := os.WriteFile(filepath.Join(dir, "data.json"), data, 0o600); err != nil {
		return nil, err
	}
	for name, content := range request.files {
		if err := os.WriteFile(filepath.Join(dir, name), content, 0o600); err != nil {
			return nil, err
		}
	}

	args := []string{"compile", "--root", dir, "--pdf-standard", "ua-1", "--creation-timestamp", strconv.FormatInt(request.createdAt, 10), "--diagnostic-format", "short"}
	if isDir(s.cfg.fontPath) {
		args = append(args, "--font-path", s.cfg.fontPath, "--ignore-system-fonts")
	}
	if isDir(s.cfg.packagePath) {
		args = append(args, "--package-path", s.cfg.packagePath, "--package-cache-path", s.cfg.packagePath)
	}
	args = append(args, filepath.Join(dir, "exam-summary.typ"), filepath.Join(dir, "out.pdf"))

	command := exec.CommandContext(ctx, s.cfg.typst, args...)
	command.Dir = dir
	command.Env = []string{"HOME=" + dir, "TMPDIR=" + dir}
	command.WaitDelay = 2 * time.Second
	stderr := &capture{limit: 4096}
	command.Stderr = stderr
	if err := command.Run(); err != nil {
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		// the message can quote the text of the request, so it goes to the log of the service and not into the response
		s.logf("typst failed: %v: %s", err, stderr.buffer.String())
		return nil, errRenderFailed
	}

	info, err := os.Stat(filepath.Join(dir, "out.pdf"))
	if err != nil {
		return nil, err
	}
	if info.Size() > s.cfg.maxPDFBytes {
		return nil, fmt.Errorf("%w: the document is larger than %d bytes", errRenderFailed, s.cfg.maxPDFBytes)
	}
	pdf, err := os.ReadFile(filepath.Join(dir, "out.pdf"))
	if err != nil {
		return nil, err
	}
	if !bytes.HasPrefix(pdf, []byte("%PDF-")) {
		return nil, errRenderFailed
	}
	return pdf, nil
}

func isDir(path string) bool {
	info, err := os.Stat(path)
	return err == nil && info.IsDir()
}

package main

import (
	"context"
	"encoding/binary"
	"errors"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"time"

	diagram "github.com/ls1intum/Apollon/go-renderer"
)

const (
	pdf byte = iota + 1
	svg
	embeddedSVG
)

const (
	readLimit   = 10 * time.Second
	queueWait   = 5 * time.Second
	renderLimit = 10 * time.Second
	// A shutdown lets admitted requests finish, including their upload, within
	// the 30 seconds that Kubernetes grants by default.
	shutdownLimit = readLimit + queueWait + renderLimit + 3*time.Second
)

var errBusy = errors.New("renderer busy")

// Each slot owns a long-lived child of the same binary. A timed-out job
// can be stopped without abandoning a goroutine or stalling other requests.
type pool struct {
	admitted      chan struct{}
	idle          chan *worker
	wait, timeout time.Duration
}

func newPool(concurrency, queue int) *pool {
	p := &pool{admitted: make(chan struct{}, concurrency+queue), idle: make(chan *worker, concurrency), wait: queueWait, timeout: renderLimit}
	for range concurrency {
		p.idle <- new(worker)
	}
	return p
}

func (p *pool) close() {
	for range cap(p.idle) {
		(<-p.idle).stop()
	}
}

func (p *pool) render(ctx context.Context, kind byte, data []byte) ([]byte, error) {
	select {
	case <-ctx.Done():
		return nil, ctx.Err()
	case <-time.After(p.wait):
		return nil, errBusy
	case w := <-p.idle:
		defer func() { p.idle <- w }()
		job, cancel := context.WithTimeout(ctx, p.timeout)
		defer cancel()
		return w.run(job, kind, data)
	}
}

type worker struct {
	cmd    *exec.Cmd
	input  io.WriteCloser
	output io.ReadCloser
}

func (w *worker) start() error {
	path, err := os.Executable()
	if err != nil {
		return err
	}
	cmd := exec.Command(path, "worker")
	input, err := cmd.StdinPipe()
	if err != nil {
		return err
	}
	output, err := cmd.StdoutPipe()
	if err != nil {
		input.Close()
		return err
	}
	if err = cmd.Start(); err != nil {
		input.Close()
		output.Close()
		return err
	}
	w.cmd, w.input, w.output = cmd, input, output
	return nil
}

func (w *worker) stop() {
	if w.cmd != nil {
		w.input.Close()
		w.cmd.Process.Kill()
		w.cmd.Wait()
		w.cmd = nil
	}
}

func (w *worker) run(ctx context.Context, kind byte, data []byte) ([]byte, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	if w.cmd == nil {
		if err := w.start(); err != nil {
			return nil, err
		}
	}
	process := w.cmd.Process
	stop := context.AfterFunc(ctx, func() { process.Kill() })
	output, err := w.exchange(kind, data)
	if !stop() || err != nil {
		w.stop()
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
	}
	return output, err
}

// One format byte followed by a length-prefixed model. Replies are a
// length-prefixed document, with zero length reserved for rejected input.
func (w *worker) exchange(kind byte, data []byte) ([]byte, error) {
	if _, err := w.input.Write([]byte{kind}); err != nil {
		return nil, err
	}
	if err := writeFrame(w.input, data); err != nil {
		return nil, err
	}
	return readFrame(w.output, maxOutput)
}

func writeFrame(dst io.Writer, data []byte) error {
	if err := binary.Write(dst, binary.BigEndian, uint32(len(data))); err != nil {
		return err
	}
	_, err := dst.Write(data)
	return err
}

func readFrame(src io.Reader, limit uint32) ([]byte, error) {
	var size uint32
	if err := binary.Read(src, binary.BigEndian, &size); err != nil {
		return nil, err
	}
	if size > limit {
		return nil, errors.New("oversized frame")
	}
	data := make([]byte, size)
	_, err := io.ReadFull(src, data)
	return data, err
}

func serveWorker(in io.Reader, out io.Writer) error {
	paths, err := filepath.Glob("/fonts/*.ttf")
	if err != nil {
		return err
	}
	fonts, err := diagram.LoadFonts(paths...)
	if err != nil {
		return err
	}
	for {
		var kind [1]byte
		if _, err := io.ReadFull(in, kind[:]); err != nil {
			if err == io.EOF {
				return nil
			}
			return err
		}
		data, err := readFrame(in, maxInput)
		if err != nil {
			return err
		}
		options := diagram.Options{Fonts: fonts, EmbedInter: kind[0] == embeddedSVG}
		var document []byte
		switch kind[0] {
		case pdf:
			document, err = options.RenderPDF(data)
		case svg, embeddedSVG:
			document, err = options.Render(data)
		default:
			return errors.New("unknown format")
		}
		if err != nil || len(document) > maxOutput {
			document = nil
		}
		if err := writeFrame(out, document); err != nil {
			return err
		}
	}
}

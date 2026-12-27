package main

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"os"
	"os/exec"
	"runtime/metrics"
	"strconv"
)

var errBusy = errors.New("all render workers are busy")

// softMemoryLimit is a worker's GOMEMLIMIT. A worker that has mapped more is replaced after its reply: the runtime keeps
// heap memory mapped once it has used it, and on Linux RLIMIT_DATA counts that memory, so any allocation of a later job
// could exceed the limit and stop the worker.
const softMemoryLimit = 96 << 20

// A reply is a worker's response, and whether the worker has to be replaced before its next job.
type reply struct {
	response
	Replace bool `json:",omitempty"`
}

// A worker handles one diagram at a time. Keeping its parser warm avoids paying
// startup costs on each render. Killing it also stops non-cooperative library
// code when a deadline expires or the requesting client disconnects.
type workerPool struct {
	executable string
	idle       chan *worker
	admitted   chan struct{}
}

type worker struct {
	cmd      *exec.Cmd
	stdin    io.WriteCloser
	requests *json.Encoder
	replies  *json.Decoder
	count    int
}

func newPool(executable string, size int) *workerPool {
	p := &workerPool{executable: executable, idle: make(chan *worker, size), admitted: make(chan struct{}, size+16)}
	for range size {
		p.idle <- new(worker)
	}
	return p
}

func (p *workerPool) close() {
	for range cap(p.idle) {
		(<-p.idle).stop()
	}
}

func (w *worker) start(executable string) error {
	cmd := exec.Command(executable, "worker")
	// In particular, never inherit GRAPHVIZ_DOT or environment credentials.
	cmd.Env = []string{"GOMAXPROCS=1", "GOMEMLIMIT=" + strconv.Itoa(softMemoryLimit)}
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
	*w = worker{cmd: cmd, stdin: input, requests: json.NewEncoder(input), replies: json.NewDecoder(output)}
	return nil
}

func (w *worker) stop() {
	if w.cmd != nil {
		_ = w.cmd.Process.Kill()
		_ = w.stdin.Close()
		_ = w.cmd.Wait()
		*w = worker{}
	}
}

func (p *workerPool) run(ctx context.Context, req job) (response, error) {
	if err := ctx.Err(); err != nil {
		return response{}, err
	}
	select {
	case p.admitted <- struct{}{}:
		defer func() { <-p.admitted }()
	default:
		return response{}, errBusy
	}
	var w *worker
	select {
	case w = <-p.idle:
	case <-ctx.Done():
		return response{}, ctx.Err()
	}
	defer func() { p.idle <- w }()
	if w.cmd == nil {
		if err := w.start(p.executable); err != nil {
			return response{}, err
		}
	}
	killed := make(chan struct{})
	proc := w.cmd.Process
	stop := context.AfterFunc(ctx, func() { _ = proc.Kill(); close(killed) })
	var res reply
	err := w.requests.Encode(req)
	if err == nil {
		err = w.replies.Decode(&res)
	}
	if !stop() {
		<-killed
	}
	w.count++
	if err != nil || ctx.Err() != nil || w.count >= 128 || res.Replace {
		w.stop()
	}
	if ctx.Err() != nil {
		return response{}, ctx.Err()
	}
	return res.response, err
}

func workerMain(memoryUsage func() uint64) int {
	if err := limitWorkerMemory(); err != nil {
		return 1
	}
	in, out := json.NewDecoder(os.Stdin), json.NewEncoder(os.Stdout)
	for {
		var req job
		if err := in.Decode(&req); err != nil {
			if errors.Is(err, io.EOF) {
				return 0
			}
			return 1
		}
		res := render(req)
		if err := out.Encode(reply{res, memoryUsage() > softMemoryLimit}); err != nil {
			return 1
		}
	}
}

// mappedMemory is the memory the runtime has mapped, including heap memory it has freed but keeps mapped.
func mappedMemory() uint64 {
	sample := []metrics.Sample{{Name: "/memory/classes/total:bytes"}}
	metrics.Read(sample)
	return sample[0].Value.Uint64()
}

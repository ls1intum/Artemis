//go:build faults

// Package faultlab runs a complete build agent, written in Go or Java, against
// a Docker daemon that misbehaves on demand. The agent is a black box: jobs and
// commands go in through the data store, results come out of it, and everything
// the agent asks of Docker passes a proxy that can fail, hang or lie.
package faultlab

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"regexp"
	"sync"
	"time"
)

// Fault handles one Docker request instead of the daemon. It may call next.
type Fault func(w http.ResponseWriter, r *http.Request, next http.Handler)

type rule struct {
	method string
	path   *regexp.Regexp
	skip   int // requests that still pass
	times  int // requests that still fail, negative for all
	fault  Fault
	hits   int
}

// DockerProxy forwards the Docker API to the real daemon.
type DockerProxy struct {
	address string
	next    http.Handler

	mu     sync.Mutex
	server *http.Server
	rules  []*rule
	log    []string
}

var apiVersion = regexp.MustCompile(`^/v[0-9.]+`)

func NewDockerProxy(socket string) (*DockerProxy, error) {
	proxy := httputil.NewSingleHostReverseProxy(&url.URL{Scheme: "http", Host: "docker"})
	proxy.Transport = &http.Transport{DialContext: func(ctx context.Context, _, _ string) (net.Conn, error) {
		return (&net.Dialer{}).DialContext(ctx, "unix", socket)
	}}
	proxy.FlushInterval = -1
	proxy.ErrorHandler = func(w http.ResponseWriter, _ *http.Request, err error) { panic(http.ErrAbortHandler) }
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return nil, err
	}
	p := &DockerProxy{address: listener.Addr().String(), next: proxy}
	p.serve(listener)
	return p, nil
}

func (p *DockerProxy) URI() string { return "tcp://" + p.address }

func (p *DockerProxy) serve(listener net.Listener) {
	server := &http.Server{Handler: p}
	p.mu.Lock()
	p.server = server
	p.mu.Unlock()
	go server.Serve(listener)
}

// Down makes the daemon unreachable: open connections break and new ones are
// refused. Containers keep running, as with the live restore of Docker.
func (p *DockerProxy) Down() {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.server.Close()
	for _, c := range p.hijacked() {
		c()
	}
}

func (p *DockerProxy) Up() error {
	listener, err := net.Listen("tcp", p.address)
	if err == nil {
		p.serve(listener)
	}
	return err
}

// Hijacked exec streams leave the control of the HTTP server, so Down has to
// cancel their requests.
var streams sync.Map

func (p *DockerProxy) hijacked() (cancels []context.CancelFunc) {
	streams.Range(func(key, value any) bool {
		if s := key.(*stream); s.proxy == p {
			cancels = append(cancels, value.(context.CancelFunc))
		}
		return true
	})
	return cancels
}

type stream struct{ proxy *DockerProxy }

// On injects a fault. It lets skip matching requests pass and then applies to
// the next times requests, or to all of them if times is negative.
func (p *DockerProxy) On(method, path string, skip, times int, fault Fault) *DockerProxy {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.rules = append(p.rules, &rule{method: method, path: regexp.MustCompile("^" + path + "$"), skip: skip, times: times, fault: fault})
	return p
}

func (p *DockerProxy) Heal() {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.rules = nil
}

// Unused reports that faults are set but none of them was triggered, so the
// scenario has not tested anything.
func (p *DockerProxy) Unused() bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	hits := 0
	for _, r := range p.rules {
		hits += r.hits
	}
	return len(p.rules) > 0 && hits == 0
}

func (p *DockerProxy) Log() []string {
	p.mu.Lock()
	defer p.mu.Unlock()
	return append([]string(nil), p.log...)
}

func (p *DockerProxy) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	path := apiVersion.ReplaceAllString(r.URL.Path, "")
	var fault Fault
	p.mu.Lock()
	for _, rule := range p.rules {
		if rule.method != r.Method || !rule.path.MatchString(path) {
			continue
		}
		if rule.skip > 0 {
			rule.skip--
			continue
		}
		if rule.times != 0 {
			rule.times--
			rule.hits++
			fault = rule.fault
			break
		}
	}
	entry := time.Now().Format("15:04:05.000 ") + r.Method + " " + path
	if fault != nil {
		entry += "  <- fault"
	}
	p.log = append(p.log, entry)
	p.mu.Unlock()

	ctx, cancel := context.WithCancel(r.Context())
	defer cancel()
	s := &stream{p}
	streams.Store(s, cancel)
	defer streams.Delete(s)
	r = r.WithContext(ctx)
	if fault != nil {
		fault(w, r, p.next)
		return
	}
	if destructive.MatchString(r.Method + " " + path) {
		Status(http.StatusForbidden, "the fault lab protects the images of this host")(w, r, nil)
		return
	}
	p.next.ServeHTTP(w, r)
}

// The lab uses the real daemon of a developer. An agent with image cleanup
// must never delete images there.
var destructive = regexp.MustCompile(`^(DELETE /(images|volumes|networks)/|POST /[a-z]+/prune$)`)

// Status answers like a daemon that reports an error.
func Status(code int, message string) Fault {
	return func(w http.ResponseWriter, r *http.Request, _ http.Handler) {
		io.Copy(io.Discard, r.Body)
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(code)
		io.WriteString(w, `{"message":"`+message+`"}`)
	}
}

// Hang accepts the request and never answers.
func Hang(w http.ResponseWriter, r *http.Request, _ http.Handler) {
	io.Copy(io.Discard, r.Body)
	<-r.Context().Done()
	panic(http.ErrAbortHandler)
}

// Drop closes the connection without an answer.
func Drop(_ http.ResponseWriter, _ *http.Request, _ http.Handler) { panic(http.ErrAbortHandler) }

// LoseReply lets the daemon do its work but breaks the connection before the answer.
func LoseReply(_ http.ResponseWriter, r *http.Request, next http.Handler) {
	next.ServeHTTP(&discard{header: http.Header{}}, r)
	panic(http.ErrAbortHandler)
}

type discard struct{ header http.Header }

func (d *discard) Header() http.Header         { return d.header }
func (d *discard) Write(b []byte) (int, error) { return len(b), nil }
func (d *discard) WriteHeader(int)             {}

// Progress streams an image pull that moves on for the given time and succeeds.
func Progress(total time.Duration) Fault {
	return func(w http.ResponseWriter, r *http.Request, _ http.Handler) {
		w.Header().Set("Content-Type", "application/json")
		for end := time.Now().Add(total); time.Now().Before(end); time.Sleep(time.Second) {
			io.WriteString(w, `{"status":"Downloading","id":"layer","progressDetail":{"current":1,"total":2}}`+"\n")
			w.(http.Flusher).Flush()
		}
		io.WriteString(w, `{"status":"Status: Downloaded newer image for example"}`+"\n")
	}
}

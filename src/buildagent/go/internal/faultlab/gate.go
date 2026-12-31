//go:build faults

package faultlab

import (
	"io"
	"net"
	"sync"
	"testing"
)

// gate forwards the connections of one agent to the data store until it is closed.
type gate struct {
	mu     sync.Mutex
	closed bool
	open   map[net.Conn]bool
}

func newGate(t *testing.T, target string) (*gate, int) {
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	g := &gate{open: map[net.Conn]bool{}}
	go func() {
		for {
			agent, err := listener.Accept()
			if err != nil {
				return
			}
			store, err := net.Dial("tcp", target)
			g.mu.Lock()
			if err != nil || g.closed {
				agent.Close()
				if err == nil {
					store.Close()
				}
				g.mu.Unlock()
				continue
			}
			g.open[agent], g.open[store] = true, true
			g.mu.Unlock()
			forward := func(to, from net.Conn) {
				io.Copy(to, from)
				to.Close()
				from.Close()
				g.mu.Lock()
				delete(g.open, to)
				delete(g.open, from)
				g.mu.Unlock()
			}
			go forward(agent, store)
			go forward(store, agent)
		}
	}()
	return g, listener.Addr().(*net.TCPAddr).Port
}

func (g *gate) Set(closed bool) {
	g.mu.Lock()
	defer g.mu.Unlock()
	g.closed = closed
	if closed {
		for connection := range g.open {
			connection.Close()
		}
	}
}

// Command buildagent runs the standalone Artemis Docker build agent.
//
// The work is divided among these packages:
//   - config reads the settings from the environment.
//   - model holds the values that the agent exchanges with the core.
//   - redisson exchanges jobs, results and commands with the core through
//     Redis or Valkey.
//   - runner executes one job in a Docker container and reads its reports.
//   - agent claims jobs, watches the running builds and hands over the results.
//
// Some notes for readers who know Java: A function returns an error as its last value
// instead of throwing it. A call after defer runs when the function ends, like finally.
// The parentheses before the name of a function, such as (agent *Agent), make it a method
// of that type. The parameter ctx tells a function to stop, like the interruption of a
// thread. A name with a capital letter is visible to other packages, all others are not.
package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/agent"
	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

// revision is the Git commit of the agent. The Dockerfile sets it at link time
// with -ldflags "-X main.revision=...", so it is never assigned in the code.
var revision = "unknown"

// main runs the agent until it receives SIGTERM or an interrupt. The exit code
// 1 tells the restart policy of the container that the agent has failed.
func main() {
	// The signal cancels ctx. Everything that gets ctx as a parameter can
	// notice this and stop.
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	if err := run(ctx); err != nil && !errors.Is(err, context.Canceled) {
		slog.Error("agent stopped", "error", err)
		os.Exit(1)
	}
}

// run connects the packages, starts the health endpoint and then runs the agent
// until ctx is canceled. It is separate from main because os.Exit in main would
// skip the deferred cleanup.
func run(ctx context.Context) error {
	settings, err := config.Read(revision)
	if err != nil {
		return err
	}
	store := redisson.New(settings.Redis, settings.Member)
	defer store.Close()
	buildRunner, err := runner.New(ctx, settings)
	if err != nil {
		return err
	}
	defer buildRunner.Close()
	buildAgent := agent.New(settings, store, buildRunner)
	listener, err := net.Listen("tcp", fmt.Sprintf(":%d", settings.Port))
	if err != nil {
		return err
	}
	// The health endpoint answers while the agent still waits for the core. It
	// reports that the agent is not ready until the agent has registered.
	server := &http.Server{Handler: health(buildAgent.Ready), ReadTimeout: 5 * time.Second, WriteTimeout: 5 * time.Second}
	go func() {
		if err := server.Serve(listener); err != nil && !errors.Is(err, http.ErrServerClosed) {
			slog.Error("health server stopped", "error", err)
		}
	}()
	defer server.Close()
	// The core initializes the data store. An agent that starts first waits for
	// it, but it stops if it can never work with this store.
	for {
		err = store.Check(ctx)
		if err == nil {
			break
		}
		if errors.Is(err, redisson.ErrIncompatible) {
			return err
		}
		slog.Warn("waiting for Artemis", "error", err)
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(5 * time.Second):
		}
	}
	stopMaintenance, err := buildRunner.StartMaintenance(ctx, store, buildAgent.Ready)
	if err != nil {
		return err
	}
	defer stopMaintenance()
	return buildAgent.Run(ctx)
}

// health returns the endpoints that the Java agent has as well. The liveness
// endpoint only shows that the process answers. The others also need ready.
func health(ready func() bool) http.Handler {
	mux := http.NewServeMux()
	for _, endpoint := range []string{"/management/health", "/management/health/readiness", "/management/health/liveness"} {
		mux.HandleFunc("GET "+endpoint, func(response http.ResponseWriter, _ *http.Request) {
			response.Header().Set("Content-Type", "application/json")
			if endpoint != "/management/health/liveness" && !ready() {
				response.WriteHeader(http.StatusServiceUnavailable)
				fmt.Fprintln(response, `{"status":"DOWN"}`)
				return
			}
			fmt.Fprintln(response, `{"status":"UP"}`)
		})
	}
	return mux
}

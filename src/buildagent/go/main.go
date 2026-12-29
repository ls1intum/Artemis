// Command buildagent runs the standalone Artemis Docker build agent.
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

var revision = "unknown"

func main() {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	if err := run(ctx); err != nil && !errors.Is(err, context.Canceled) {
		slog.Error("agent stopped", "error", err)
		os.Exit(1)
	}
}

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
	server := &http.Server{Handler: health(buildAgent.Ready), ReadTimeout: 5 * time.Second, WriteTimeout: 5 * time.Second}
	go func() {
		if err := server.Serve(listener); err != nil && !errors.Is(err, http.ErrServerClosed) {
			slog.Error("health server stopped", "error", err)
		}
	}()
	defer server.Close()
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
	stopMaintenance, err := buildRunner.StartMaintenance(ctx, store)
	if err != nil {
		return err
	}
	defer stopMaintenance()
	return buildAgent.Run(ctx)
}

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

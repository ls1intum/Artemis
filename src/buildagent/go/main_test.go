package main

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

// Only the liveness endpoint answers with success while the agent is not ready.
func TestHealthEndpoints(t *testing.T) {
	ready := false
	handler := health(func() bool { return ready })
	for _, path := range []string{"/management/health", "/management/health/readiness", "/management/health/liveness"} {
		for _, state := range []bool{false, true} {
			ready = state
			response := httptest.NewRecorder()
			handler.ServeHTTP(response, httptest.NewRequest(http.MethodGet, path, nil))
			if (response.Code == 200) != (state || path == "/management/health/liveness") {
				t.Fatalf("unexpected status at %s: %d", path, response.Code)
			}
		}
	}
}

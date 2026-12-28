package main

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestHealthEndpoints(t *testing.T) {
	ready := false
	handler := health(func() bool { return ready })
	for _, path := range []string{"/management/health", "/management/health/readiness", "/management/health/liveness"} {
		for _, state := range []bool{false, true} {
			ready = state
			r := httptest.NewRecorder()
			handler.ServeHTTP(r, httptest.NewRequest(http.MethodGet, path, nil))
			if (r.Code == 200) != (state || path == "/management/health/liveness") {
				t.Fatalf("unexpected status at %s: %d", path, r.Code)
			}
		}
	}
}

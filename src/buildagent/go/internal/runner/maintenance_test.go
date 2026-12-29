package runner

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"path"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// runningJob is a data store with one claimed job.
type runningJob struct{ Usage }

// Processing returns the claimed job.
func (runningJob) Processing(context.Context) (map[string]model.Job, error) {
	return map[string]model.Job{"claimed": {}}, nil
}

// The first cleanup removes what an earlier process left behind, whatever its age. It must
// not hit the running preparation of an exercise.
func TestContainerCleanup(t *testing.T) {
	now := time.Now()
	containers := []map[string]any{}
	add := func(id string, age time.Duration) {
		containers = append(containers, map[string]any{"Id": id, "Names": []string{"/test-" + id},
			"Created": now.Add(-age).Unix(), "Labels": map[string]string{agentLabel: "agent"}})
	}
	add("claimed", time.Hour)
	add("young", time.Minute)
	add("old", time.Hour)
	add(gradle.ContainerName+"young", time.Minute)
	add(gradle.ContainerName+"old", time.Hour)
	var removed []string
	server := httptest.NewServer(http.HandlerFunc(func(writer http.ResponseWriter, request *http.Request) {
		if request.Method == http.MethodDelete {
			removed = append(removed, path.Base(request.URL.Path))
		} else if strings.HasSuffix(request.URL.Path, "/containers/json") {
			json.NewEncoder(writer).Encode(containers)
		}
	}))
	defer server.Close()
	runner, err := New(t.Context(), config.Config{Name: "agent", Git: config.Git{Path: t.TempDir()},
		Docker: config.Docker{URI: "tcp://" + server.Listener.Addr().String(), Prefix: "test-", ContainerExpiry: 5 * time.Minute}})
	if err != nil {
		t.Fatal(err)
	}
	defer runner.Close()
	runner.usage = runningJob{}
	for _, test := range []struct {
		first bool
		want  []string
	}{
		{true, []string{"young", "old", "gradle-old"}},
		{false, []string{"old", "gradle-old"}},
	} {
		removed = nil
		if err = runner.cleanupContainers(t.Context(), test.first); err != nil {
			t.Fatal(err)
		}
		if !slices.Equal(removed, test.want) {
			t.Errorf("first run %v: removed %v", test.first, removed)
		}
	}
}

package main

import (
	"encoding/json"
	"net/http"
	"slices"
	"strings"
	"sync"
	"testing"
)

// neverEmpty are the keys that Artemis always writes: values of enums, hashes, and what the service or Artemis itself sets.
var neverEmpty = []string{"kind", "type", "sha256", "language", "viewProfile", "generatedAt", "timeZone", "rendererVersion", "resultState", "examMode", "included", "status", "login", "exercises"}

// emptyPaths collects the paths of all texts and lists below a value. The elements of a list share a path, and the kind of an object is part of it.
func emptyPaths(value any, path string, found map[string]bool) {
	switch v := value.(type) {
	case []any:
		for _, element := range v {
			emptyPaths(element, path+"[]", found)
		}
	case map[string]any:
		path += kindOf(v)
		for key, child := range v {
			switch child.(type) {
			case string, []any:
				if !slices.Contains(neverEmpty, key) || key == "exercises" && strings.Contains(path, "result") {
					found[path+"."+key] = true
				}
			}
			emptyPaths(child, path+"."+key, found)
		}
	}
}

func kindOf(object map[string]any) string {
	for _, key := range []string{"kind", "type"} {
		if kind, ok := object[key].(string); ok {
			return "(" + kind + ")"
		}
	}
	return ""
}

func removePath(value any, path, target string) {
	switch v := value.(type) {
	case []any:
		for _, element := range v {
			removePath(element, path+"[]", target)
		}
	case map[string]any:
		path += kindOf(v)
		for key, child := range v {
			if path+"."+key == target {
				delete(v, key)
				continue
			}
			removePath(child, path+"."+key, target)
		}
	}
}

// Artemis leaves out every text and list that is empty, also those that have a value in nearly every exam, such as the name of the course.
func TestRendersARequestWithoutAnyOneOfItsTextsAndLists(t *testing.T) {
	s := testServer(t)
	parse := func() map[string]any {
		var request map[string]any
		if err := json.Unmarshal(golden(t), &request); err != nil {
			t.Fatal(err)
		}
		return request
	}
	// the keys of the markdown trees are identifiers, one name for all of them is enough
	parts := []string{"document", "markdown"}
	found := map[string]bool{}
	for _, part := range parts {
		emptyPaths(parse()[part], part, found)
	}
	if len(found) < 60 {
		t.Fatalf("only %d texts and lists found", len(found))
	}
	paths := make(chan string)
	var workers sync.WaitGroup
	for range cap(s.slots) {
		workers.Go(func() {
			for path := range paths {
				request := parse()
				for _, part := range parts {
					removePath(request[part], part, path)
				}
				body, _ := json.Marshal(request)
				if response := post(s, "application/json", body); response.Code != http.StatusOK {
					t.Errorf("status %d without %s", response.Code, path)
				}
			}
		})
	}
	for path := range found {
		paths <- path
	}
	close(paths)
	workers.Wait()
}

func TestAHeadingWithoutTextDoesNotStopTheDocument(t *testing.T) {
	s := testServer(t)
	for name, content := range map[string]string{
		"nothing":        `[]`,
		"a space":        `[{"type":"text","text":" "}]`,
		"a picture":      `[{"type":"image","alt":"A picture","key":"missing"}]`,
		"an empty style": `[{"type":"strong","content":[{"type":"text","text":""}]}]`,
		"a line break":   `[{"type":"break"}]`,
	} {
		t.Run(name, func(t *testing.T) {
			var request map[string]any
			if err := json.Unmarshal(golden(t), &request); err != nil {
				t.Fatal(err)
			}
			var nodes []any
			if err := json.Unmarshal([]byte(content), &nodes); err != nil {
				t.Fatal(err)
			}
			for _, tree := range request["markdown"].(map[string]any) {
				tree.(map[string]any)["blocks"] = []any{map[string]any{"type": "heading", "level": 1, "content": nodes}}
			}
			body, _ := json.Marshal(request)

			if response := post(s, "application/json", body); response.Code != http.StatusOK {
				t.Errorf("status %d", response.Code)
			}
		})
	}
}

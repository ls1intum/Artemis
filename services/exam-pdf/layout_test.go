package main

import (
	"encoding/json"
	"net/http"
	"os"
	"os/exec"
	"strings"
	"testing"
)

// layoutOf renders the golden request after a change and returns the text of the pages as it is laid out.
func layoutOf(t *testing.T, change func(document map[string]any)) string {
	t.Helper()
	if _, err := exec.LookPath("pdftotext"); err != nil {
		t.Skip("pdftotext is not installed")
	}
	var request map[string]any
	if err := json.Unmarshal(golden(t), &request); err != nil {
		t.Fatal(err)
	}
	change(request["document"].(map[string]any))
	body, _ := json.Marshal(request)
	response := post(testServer(t), "application/json", body)
	if response.Code != http.StatusOK {
		t.Fatalf("status %d: %s", response.Code, response.Body.String())
	}
	file := t.TempDir() + "/out.pdf"
	if err := os.WriteFile(file, response.Body.Bytes(), 0o600); err != nil {
		t.Fatal(err)
	}
	text, err := exec.Command("pdftotext", "-layout", file, "-").Output()
	if err != nil {
		t.Fatal(err)
	}
	return string(text)
}

// The header of an exercise must never be the last thing on a page, wherever the exercise before it ends.
func TestTheHeaderOfAnExerciseStaysWithItsContent(t *testing.T) {
	for lines := 1; lines <= 60; lines += 2 {
		text := layoutOf(t, func(document map[string]any) {
			first := document["exercises"].([]any)[0].(map[string]any)
			submission := first["submission"].(map[string]any)
			submission["text"] = strings.Repeat("line\n", lines)
			delete(submission, "segments")
		})
		for number, page := range strings.Split(text, "\f") {
			title := strings.LastIndex(page, "2. Sorting: complexity and code")
			// the first page lists the exercises in a table
			if number > 0 && title >= 0 && !strings.Contains(page[title:], "Implement mergeSort") {
				t.Fatalf("with %d lines before it, the header of the exercise is alone on page %d", lines, number+1)
			}
		}
	}
}

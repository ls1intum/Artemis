package main

import (
	"encoding/json"
	"fmt"
	"net/http"
	"os"
	"os/exec"
	"regexp"
	"slices"
	"strings"
	"testing"
)

// pdfOf renders the golden request after a change and returns the path of the PDF.
func pdfOf(t *testing.T, change func(document map[string]any)) string {
	t.Helper()
	return renderRequest(t, func(request map[string]any) {
		change(request["document"].(map[string]any))
	})
}

func renderRequest(t *testing.T, change func(request map[string]any)) string {
	t.Helper()
	var request map[string]any
	if err := json.Unmarshal(golden(t), &request); err != nil {
		t.Fatal(err)
	}
	change(request)
	body, _ := json.Marshal(request)
	response := post(testServer(t), "application/json", body)
	if response.Code != http.StatusOK {
		t.Fatalf("status %d: %s", response.Code, response.Body.String())
	}
	file := t.TempDir() + "/out.pdf"
	if err := os.WriteFile(file, response.Body.Bytes(), 0o600); err != nil {
		t.Fatal(err)
	}
	return file
}

// outputOf runs a PDF inspection tool and returns what it prints.
func outputOf(t *testing.T, tool string, args ...string) string {
	t.Helper()
	if _, err := exec.LookPath(tool); err != nil {
		t.Skip(tool + " is not installed")
	}
	output, err := exec.Command(tool, args...).Output()
	if err != nil {
		t.Fatal(err)
	}
	return string(output)
}

// layoutOf renders the golden request after a change and returns the text of the pages as it is laid out.
func layoutOf(t *testing.T, change func(document map[string]any)) string {
	t.Helper()
	return outputOf(t, "pdftotext", "-layout", pdfOf(t, change), "-")
}

func withoutResults(document map[string]any) {
	delete(document, "result")
	for _, exercise := range document["exercises"].([]any) {
		for _, field := range []string{"achievedPoints", "percentage", "resultCompletedAt", "feedback", "complaint"} {
			delete(exercise.(map[string]any), field)
		}
	}
}

func TestScoresUseTheCoursePrecision(t *testing.T) {
	for _, test := range []struct {
		digits                     int
		lang                       string
		points, percentage         float64
		wantPoints, wantPercentage string
	}{
		{0, "en", 2.5, 50.49, "3", "50"},
		{1, "de", 2.45, 49.98, "2,5", "50"},
		{2, "en", 1.005, 20.105, "1.01", "20.11"},
		{3, "en", 2.499, 49.98, "2.499", "49.98"},
		{4, "en", 2.49995, 49.99984, "2.5", "49.9998"},
		{5, "de", 2.49999, 49.9998, "2,49999", "49,9998"},
	} {
		t.Run(fmt.Sprint(test.digits), func(t *testing.T) {
			text := layoutOf(t, func(document map[string]any) {
				document["exam"].(map[string]any)["accuracyOfScores"] = test.digits
				document["meta"].(map[string]any)["language"] = test.lang
				result := document["result"].(map[string]any)
				result["achievedPoints"] = test.points
				result["maxPoints"] = 5
				result["achievedScore"] = test.percentage
			})
			cover := strings.Split(text, "\f")[0]
			for _, want := range []string{test.wantPoints + " / 5", test.wantPercentage + " %"} {
				if !strings.Contains(cover, want) {
					t.Errorf("missing %q on the cover:\n%s", want, cover)
				}
			}
		})
	}
}

// Every exercise starts on a page of its own, and the list on the first page names that page and links to it, also before the results are published.
func TestTheListOfExercisesLeadsToTheirPages(t *testing.T) {
	for name, change := range map[string]func(map[string]any){"published": func(map[string]any) {}, "unpublished": withoutResults} {
		t.Run(name, func(t *testing.T) {
			var exercises []any
			file := pdfOf(t, func(document map[string]any) {
				change(document)
				exercises = document["exercises"].([]any)
			})
			pages := strings.Split(outputOf(t, "pdftotext", "-layout", file, "-"), "\f")
			links := outputOf(t, "pdftohtml", "-xml", "-i", "-stdout", file)
			for number, exercise := range exercises {
				title := exercise.(map[string]any)["title"].(string)
				heading := fmt.Sprintf("%d. %s", number+1, title)
				start := slices.IndexFunc(pages, func(page string) bool {
					lines := strings.Split(strings.TrimSpace(page), "\n")
					// the first line is the header of the page
					body := strings.TrimSpace(strings.Join(lines[1:], "\n"))
					return strings.HasPrefix(body, heading)
				}) + 1
				if start == 0 {
					t.Errorf("%q does not start a page", heading)
					continue
				}
				if !regexp.MustCompile(`(?m)^\s*` + fmt.Sprint(number+1) + `\s+` + regexp.QuoteMeta(title) + `.*\s` + fmt.Sprint(start) + `$`).MatchString(pages[0]) {
					t.Errorf("the first page does not name page %d for %q", start, title)
				}
				for _, text := range []string{title, fmt.Sprint(start)} {
					if !regexp.MustCompile(`<a href="[^"]*#` + fmt.Sprint(start) + `">` + regexp.QuoteMeta(text) + `</a>`).MatchString(links) {
						t.Errorf("%q is no link to page %d", text, start)
					}
				}
			}
		})
	}
}

// A student sees the submitted answers in both cases, with a notice only if the assessment is missing after publication.
func TestAQuizWithoutEvaluationHasNoResultColumns(t *testing.T) {
	columns := []string{"Accepted solutions", "Correct items"}
	published := layoutOf(t, func(map[string]any) {})
	for _, column := range columns {
		if !strings.Contains(published, column) {
			t.Errorf("the published quiz has no column %q", column)
		}
	}
	for _, state := range []string{"HIDDEN", "MISSING"} {
		t.Run(state, func(t *testing.T) {
			text := layoutOf(t, func(document map[string]any) {
				for _, exercise := range document["exercises"].([]any) {
					submission, _ := exercise.(map[string]any)["submission"].(map[string]any)
					if submission["kind"] == "quiz" {
						submission["resultState"] = state
						removeEvaluation(submission["answers"].([]any))
					}
				}
			})
			for _, column := range columns {
				if strings.Contains(text, column) {
					t.Errorf("unexpected column %q", column)
				}
			}
			if strings.Contains(text, "No assessment is available for this quiz submission") != (state == "MISSING") {
				t.Errorf("incorrect missing assessment notice for %s", state)
			}
		})
	}
}

func removeEvaluation(answers []any) {
	for _, answer := range answers {
		question := answer.(map[string]any)
		delete(question, "achievedPoints")
		delete(question, "explanation")
		for _, parts := range []string{"options", "spots", "dropLocations"} {
			list, _ := question[parts].([]any)
			for _, part := range list {
				for _, field := range []string{"correct", "invalid", "acceptedSolutions", "correctItems"} {
					delete(part.(map[string]any), field)
				}
			}
		}
	}
}

// The title of a question must never be the last thing on a page, wherever the question before it ends.
func TestTheTitleOfAQuestionStaysWithTheQuestion(t *testing.T) {
	for options := 25; options <= 45; options++ {
		text := layoutOf(t, func(document map[string]any) {
			for _, exercise := range document["exercises"].([]any) {
				submission, _ := exercise.(map[string]any)["submission"].(map[string]any)
				answers, _ := submission["answers"].([]any)
				if len(answers) > 0 {
					first := answers[0].(map[string]any)
					first["options"] = slices.Repeat(first["options"].([]any)[:1], options)
				}
			}
		})
		for number, page := range strings.Split(text, "\f") {
			title := strings.LastIndex(page, "2. Fill the gaps")
			if title >= 0 && !strings.Contains(page[title:], "depends on abstractions") {
				t.Fatalf("with %d options before it, the title of the question is alone on page %d", options, number+1)
			}
		}
	}
}

func TestFormulaUsesItsOwnImageOrKeepsTheSource(t *testing.T) {
	pdf := renderRequest(t, func(request map[string]any) {
		request["schemaVersion"] = 3
		request["images"].(map[string]any)["math-0"] = `<svg xmlns="http://www.w3.org/2000/svg" width="5pt" height="8pt"><rect width="5" height="8"/></svg>`
		request["math"] = map[string]any{"math-0": map[string]any{"widthEm": 1, "heightEm": 1.6, "depthEm": 0.2}}
		request["markdown"].(map[string]any)["e10.problem"] = map[string]any{"blocks": []any{map[string]any{"type": "paragraph", "content": []any{
			map[string]any{"type": "formula", "display": false, "key": "math-0", "source": "inlineFormula"},
			map[string]any{"type": "formula", "display": true, "key": "math-0", "source": "displayFormula"},
			map[string]any{"type": "formula", "display": false, "key": "math-1", "source": "missingFormula"},
		}}}}
	})
	// Older Poppler versions omit alternative text from pdfinfo -struct-text.
	// Inspect the tagged figures in the PDF itself, independent of that display format.
	var document struct{ Objects map[string]any }
	objects := outputOf(t, "qpdf", "--json=1", "--json-key=objects", pdf)
	if err := json.Unmarshal([]byte(objects), &document); err != nil {
		t.Fatal(err)
	}
	var alternatives []string
	for _, object := range document.Objects {
		dict, ok := object.(map[string]any)
		if ok && dict["/Type"] == "/StructElem" && dict["/S"] == "/Figure" {
			alt, _ := dict["/Alt"].(string)
			alternatives = append(alternatives, alt)
		}
	}
	for _, alt := range []string{"inlineFormula", "displayFormula"} {
		if !slices.Contains(alternatives, alt) {
			t.Errorf("missing tagged formula with alt %s", alt)
		}
	}
	text := outputOf(t, "pdftotext", pdf, "-")
	if !strings.Contains(text, "missingFormula") || strings.Contains(text, "inlineFormula") || strings.Contains(text, "displayFormula") {
		t.Errorf("wrong formula rendering in %s", text)
	}
}

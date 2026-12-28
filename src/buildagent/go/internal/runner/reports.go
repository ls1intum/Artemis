package runner

import (
	"archive/tar"
	"bytes"
	"encoding/json"
	"encoding/xml"
	"errors"
	"fmt"
	"io"
	"path"
	"regexp"
	"strings"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

const (
	maxFile    = 16 << 20
	maxTotal   = 64 << 20
	maxTests   = 50000
	maxReports = 100
	maxIssues  = 100000
)

// Read the untrusted archive as a stream. No entry, link or path is ever
// extracted on the agent. Match BuildResultLimits, retaining failures first.
func readReports(src io.Reader, result *model.BuildResult, logs *buildLogs, maxFeedback int) error {
	reader := tar.NewReader(src)
	var total int64
	remaining, text := maxIssues, maxTotal
	tests := &result.Jobs[0]
	for {
		h, err := reader.Next()
		if errors.Is(err, io.EOF) {
			return nil
		}
		if err != nil {
			return err
		}
		name := path.Base(h.Name)
		ext := path.Ext(name)
		if h.Typeflag != tar.TypeReg || name == "pom.xml" || ext != ".xml" && ext != ".json" && ext != ".sarif" {
			continue
		}
		tool, isAnalysis := tools[name]
		if h.Size > maxFile || h.Size > maxTotal-total {
			logs.line("The file %s is too large and is ignored.", name)
			if isAnalysis {
				return fmt.Errorf("the static code analysis report %s is too large to be processed", name)
			}
			continue
		}
		total += h.Size
		data, err := io.ReadAll(reader)
		if err != nil {
			return err
		}
		if isAnalysis {
			if len(result.StaticCodeAnalysisReports) >= maxReports {
				continue
			}
			report, parseErr := analysisReport(tool, data)
			if parseErr == nil {
				if len(report.Issues) > remaining {
					// Copy the rest, so that the others do not stay in memory.
					report.Issues = append([]model.Issue{}, report.Issues[:remaining]...)
				}
				remaining -= len(report.Issues)
				text -= textLength(report.Issues)
				result.StaticCodeAnalysisReports = append(result.StaticCodeAnalysisReports, report)
			}
			err = parseErr
		} else if len(bytes.TrimSpace(data)) == 0 {
			logs.line("The file %s does not contain any testcases.", name)
		} else {
			data = bytes.ReplaceAll(data, []byte("\n\t"), nil)
			switch ext {
			case ".xml":
				err = parseJUnit(data, tests, maxFeedback, &text)
			case ".json":
				parseCustom(data, tests, maxFeedback, &text)
			}
		}
		if err != nil {
			logs.line("Error while parsing report file %s, ignoring.", name)
		}
		if text < 0 {
			// A shortened result would look like a complete one.
			return fmt.Errorf("the reports contain too much text to be processed, the limit is exceeded in the file %s", name)
		}
	}
}

// Findings can share a text, such as the message of a rule. The result repeats
// it for each of them, so a small report could exhaust the memory of the agent.
func textLength(issues []model.Issue) int {
	total := 0
	for _, issue := range issues {
		for _, s := range []*string{issue.FilePath, issue.Rule, issue.Category, issue.Message, issue.Priority} {
			total += len(model.Value(s))
		}
	}
	return total
}

func addTest(t *model.Tests, passed bool, test model.Test) {
	if passed {
		if len(t.SuccessfulTests)+len(t.FailedTests) < maxTests {
			t.SuccessfulTests = append(t.SuccessfulTests, test)
		}
	} else if len(t.FailedTests) < maxTests {
		t.FailedTests = append(t.FailedTests, test)
		t.SuccessfulTests = t.SuccessfulTests[:min(len(t.SuccessfulTests), maxTests-len(t.FailedTests))]
	}
}

func parseCustom(data []byte, tests *model.Tests, limit int, left *int) {
	var feedback struct {
		Name, Message string
		Successful    bool
	}
	if json.Unmarshal(data, &feedback) != nil || strings.TrimSpace(feedback.Name) == "" || !feedback.Successful && strings.TrimSpace(feedback.Message) == "" {
		return
	}
	if *left -= len(feedback.Name); *left < 0 {
		return
	}
	addTest(tests, feedback.Successful, model.Test{Name: feedback.Name, TestMessages: []string{truncate(feedback.Message, limit)}})
}

type testFailure struct {
	Message *string `xml:"message,attr"`
	Detail  string  `xml:",chardata"`
}

type suite struct {
	XMLName xml.Name
	Name    *string `xml:"name,attr"`
	Suites  []suite `xml:"testsuite"`
	Cases   []struct {
		Name    *string      `xml:"name,attr"`
		Class   *string      `xml:"classname,attr"`
		Skip    *struct{}    `xml:"skipped"`
		Failure *testFailure `xml:"failure"`
		Error   *testFailure `xml:"error"`
	} `xml:"testcase"`
}

var xmlDeclaration = regexp.MustCompile(`^\s*<\?xml\s[^>]*\?>`)

// The Java parsers read a report as a UTF-8 string, whatever its declaration
// says. Go would refuse other encodings, XML 1.1 and invalid bytes.
func xmlText(data []byte) []byte {
	data = bytes.TrimPrefix(bytes.ToValidUTF8(data, []byte("\uFFFD")), []byte("\uFEFF"))
	return xmlDeclaration.ReplaceAll(data, nil)
}

func parseJUnit(data []byte, tests *model.Tests, limit int, left *int) error {
	data = bytes.Map(func(r rune) rune {
		if r < 32 && r != '\t' && r != '\n' && r != '\r' || r == 0xfffe || r == 0xffff {
			return -1
		}
		return r
	}, xmlText(data))
	var root suite
	if err := xml.Unmarshal(data, &root); err != nil {
		return err
	}
	if root.XMLName.Local == "testsuites" {
		root.Cases = nil
		if len(root.Suites) == 1 {
			root = root.Suites[0]
		}
	}
	root.collect("", tests, limit, left)
	return nil
}

// As in JUnitXmlParser, omit the outer suite name for a single suite and
// qualify nested test names. A skipped case is neither a success nor a failure.
// Every nested name repeats the names of its suites, so all of them count
// towards the text limit, and collecting stops when it is exceeded. The server
// hashes long names, so none is shortened.
func (s *suite) collect(prefix string, tests *model.Tests, limit int, left *int) {
	for _, c := range s.Cases {
		if c.Skip != nil {
			continue
		}
		name := "null"
		if c.Name != nil {
			name = *c.Name
		}
		if *left -= len(prefix) + len(name); *left < 0 {
			return
		}
		test := model.Test{Name: prefix + name, TestClass: c.Class, TestMessages: []string{}}
		failure := c.Failure
		if failure == nil {
			failure = c.Error
		}
		if failure != nil {
			m := failure.Detail
			if failure.Message != nil {
				m = *failure.Message
			}
			test.TestMessages = append(test.TestMessages, truncate(m, limit))
		}
		addTest(tests, failure == nil, test)
	}
	for i := range s.Suites {
		child := &s.Suites[i]
		next := prefix
		if child.Name != nil {
			if *left -= len(prefix) + len(*child.Name) + 1; *left < 0 {
				return
			}
			next += *child.Name + "."
		}
		child.collect(next, tests, limit, left)
	}
}

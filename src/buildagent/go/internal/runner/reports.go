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
	maxFileSize  = 16 << 20
	maxTotalSize = 64 << 20
	maxTests     = 50000
	maxReports   = 100
	maxIssues    = 100000
)

// Read the untrusted archive as a stream. No entry, link or path is ever
// extracted on the agent. Match BuildResultLimits, retaining failures first.
func readReports(source io.Reader, result *model.BuildResult, logs *buildLogs, maxFeedback int) error {
	reader := tar.NewReader(source)
	var total int64
	issuesLeft, textLeft := maxIssues, maxTotalSize
	tests := &result.Jobs[0]
	for {
		header, err := reader.Next()
		if errors.Is(err, io.EOF) {
			return nil
		}
		if err != nil {
			return err
		}
		name := path.Base(header.Name)
		extension := path.Ext(name)
		if header.Typeflag != tar.TypeReg || name == "pom.xml" || extension != ".xml" && extension != ".json" && extension != ".sarif" {
			continue
		}
		tool, isAnalysis := tools[name]
		if header.Size > maxFileSize || header.Size > maxTotalSize-total {
			logs.line("The file %s is too large and is ignored.", name)
			if isAnalysis {
				return fmt.Errorf("the static code analysis report %s is too large to be processed", name)
			}
			continue
		}
		total += header.Size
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
				if len(report.Issues) > issuesLeft {
					// Copy the rest, so that the others do not stay in memory.
					report.Issues = append([]model.Issue{}, report.Issues[:issuesLeft]...)
				}
				issuesLeft -= len(report.Issues)
				textLeft -= textLength(report.Issues)
				result.StaticCodeAnalysisReports = append(result.StaticCodeAnalysisReports, report)
			}
			err = parseErr
		} else if len(bytes.TrimSpace(data)) == 0 {
			logs.line("The file %s does not contain any testcases.", name)
		} else {
			data = bytes.ReplaceAll(data, []byte("\n\t"), nil)
			switch extension {
			case ".xml":
				err = parseJUnit(data, tests, maxFeedback, &textLeft)
			case ".json":
				parseCustom(data, tests, maxFeedback, &textLeft)
			}
		}
		if err != nil {
			logs.line("Error while parsing report file %s, ignoring.", name)
		}
		if textLeft < 0 {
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
		for _, text := range []*string{issue.FilePath, issue.Rule, issue.Category, issue.Message, issue.Priority} {
			total += len(model.Value(text))
		}
	}
	return total
}

func addTest(tests *model.Tests, passed bool, test model.Test) {
	if passed {
		if len(tests.SuccessfulTests)+len(tests.FailedTests) < maxTests {
			tests.SuccessfulTests = append(tests.SuccessfulTests, test)
		}
	} else if len(tests.FailedTests) < maxTests {
		tests.FailedTests = append(tests.FailedTests, test)
		tests.SuccessfulTests = tests.SuccessfulTests[:min(len(tests.SuccessfulTests), maxTests-len(tests.FailedTests))]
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

type testSuite struct {
	XMLName xml.Name
	Name    *string     `xml:"name,attr"`
	Suites  []testSuite `xml:"testsuite"`
	Cases   []struct {
		Name    *string      `xml:"name,attr"`
		Class   *string      `xml:"classname,attr"`
		Skipped *struct{}    `xml:"skipped"`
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
	data = bytes.Map(func(character rune) rune {
		if character < 32 && character != '\t' && character != '\n' && character != '\r' || character == 0xfffe || character == 0xffff {
			return -1
		}
		return character
	}, xmlText(data))
	var root testSuite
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
func (suite *testSuite) collect(prefix string, tests *model.Tests, limit int, left *int) {
	for _, testCase := range suite.Cases {
		if testCase.Skipped != nil {
			continue
		}
		name := "null"
		if testCase.Name != nil {
			name = *testCase.Name
		}
		if *left -= len(prefix) + len(name); *left < 0 {
			return
		}
		test := model.Test{Name: prefix + name, TestClass: testCase.Class, TestMessages: []string{}}
		failure := testCase.Failure
		if failure == nil {
			failure = testCase.Error
		}
		if failure != nil {
			message := failure.Detail
			if failure.Message != nil {
				message = *failure.Message
			}
			test.TestMessages = append(test.TestMessages, truncate(message, limit))
		}
		addTest(tests, failure == nil, test)
	}
	for i := range suite.Suites {
		child := &suite.Suites[i]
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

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

// This file reads the reports of a build. They were written by student code, so nothing in
// them can be trusted.

// The limits for the reports of a build. The sizes are in bytes, and maxTotalSize also
// limits the text of the result.
const (
	maxFileSize  = 16 << 20
	maxTotalSize = 64 << 20
	maxTests     = 50000
	maxReports   = 100
	maxIssues    = 100000
)

// readReports reads all report files of the archive and adds their content to the result.
// It skips a broken XML or SARIF report and a test report that is too large, and tells so in
// the log. It skips an invalid JSON test result without a message. An error means that the
// result would be incomplete, which fails the build.
//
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

// textLength returns how many bytes the texts of the findings take.
//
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

// addTest adds a test result. If there are too many, failed tests replace successful ones,
// as in BuildResultLimits.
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

// parseCustom reads a test result in the JSON format of Artemis, see CustomFeedback. A
// script can write it without a test framework. A failed test needs a message. The names of
// the fields are the keys of the JSON object. left is the text that the result may still
// get, and all reports reduce the same number.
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

// testFailure is a failure or an error of a JUnit test.
type testFailure struct {
	Message *string `xml:"message,attr"`
	Detail  string  `xml:",chardata"` // used if there is no message
}

// testSuite is the element testsuite or testsuites of a JUnit report. Suites can contain
// other suites.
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

// xmlDeclaration matches the first line of an XML file, which names its encoding.
var xmlDeclaration = regexp.MustCompile(`^\s*<\?xml\s[^>]*\?>`)

// xmlText prepares a report for the XML decoder.
//
// The Java parsers read a report as a UTF-8 string, whatever its declaration
// says. Go would refuse other encodings, XML 1.1 and invalid bytes.
func xmlText(data []byte) []byte {
	data = bytes.TrimPrefix(bytes.ToValidUTF8(data, []byte("\uFFFD")), []byte("\uFEFF"))
	return xmlDeclaration.ReplaceAll(data, nil)
}

// parseJUnit reads a JUnit report. It first removes the characters that XML does not allow,
// because the output of a program can contain them. For bytes.Map the result -1 means to
// drop a character.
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

// collect adds the tests of this suite and of the suites in it. The prefix consists of the
// names of the outer suites.
//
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
		// Use a pointer, because a loop over the values would copy every suite.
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

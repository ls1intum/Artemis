package runner

import (
	"archive/tar"
	"bytes"
	"fmt"
	"strings"
	"testing"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// The name of a test contains the names of the suites around it. The limit of four
// characters counts an emoji as two, as in Java.
func TestNestedJUnit(t *testing.T) {
	var tests model.Tests
	err := parseJUnit([]byte(`<?xml version="1.0"?><!-- leading comment --><testsuites>
	 <testsuite name="first"><testsuite name="nested"><testcase name="passes" classname="Outer$Inner"/>
	 <testcase name="fails"><failure message="🔧abc">detail</failure></testcase></testsuite></testsuite>
	 <testsuite name="second"><testcase name="skipped"><skipped/></testcase><testcase name="errors"><error>oops</error></testcase></testsuite>
	 </testsuites>`), &tests, 4, new(maxTotalSize))
	if err != nil {
		t.Fatal(err)
	}
	if len(tests.SuccessfulTests) != 1 || len(tests.FailedTests) != 2 || tests.SuccessfulTests[0].Name != "first.nested.passes" || model.Value(tests.SuccessfulTests[0].TestClass) != "Outer$Inner" || tests.FailedTests[0].Name != "first.nested.fails" || tests.FailedTests[0].TestMessages[0] != "🔧ab" || tests.FailedTests[1].TestMessages[0] != "oops" {
		t.Fatalf("unexpected tests: %+v", tests)
	}
}

// Go refuses reports with another encoding, but the Java agent reads them.
func TestEncodings(t *testing.T) {
	for _, prefix := range []string{"\uFEFF", `<?xml version="1.0" encoding="ISO-8859-1"?>`, "\n<?xml version='1.1' encoding='UTF-16'?>\n"} {
		var tests model.Tests
		if err := parseJUnit([]byte(prefix+"<testsuite><testcase name='x'><failure message='caf\xe9'/></testcase></testsuite>"), &tests, 100, new(maxTotalSize)); err != nil {
			t.Fatal(err)
		}
		if len(tests.FailedTests) != 1 || tests.FailedTests[0].TestMessages[0] != "caf\uFFFD" {
			t.Fatalf("unexpected tests: %+v", tests)
		}
		report, err := analysisReport("CHECKSTYLE", []byte(prefix+"<checkstyle><file name='A.java'><error line='1' message='caf\xe9' source='a.b.C'/></file></checkstyle>"))
		if err != nil || len(report.Issues) != 1 || model.Value(report.Issues[0].Message) != "caf\uFFFD" {
			t.Fatalf("unexpected report: %+v, %v", report, err)
		}
	}
}

// A report must not be able to read files of the agent.
func TestInvalidXMLDoesNotResolveEntities(t *testing.T) {
	var tests model.Tests
	if parseJUnit([]byte(`<!DOCTYPE x [<!ENTITY x SYSTEM "file:///unreadable">]><testsuite><testcase name="x"><failure>&x;</failure></testcase></testsuite>`), &tests, 100, new(maxTotalSize)) == nil || len(tests.FailedTests) > 0 {
		t.Fatal("external XML entity accepted")
	}
}

// One archive with every kind of file: one that is ignored, a broken one, test reports in
// both formats, an analysis report and a link.
func TestMixedArchive(t *testing.T) {
	var archive bytes.Buffer
	writer := tar.NewWriter(&archive)
	for _, item := range [][2]string{{"pom.xml", "<testsuite><testcase name='pom'/></testsuite>"}, {"x/bad.xml", "<broken>"}, {"x/result.xml", "<testsuites><testsuite name='suite'><testcase name='ok'/></testsuite></testsuites>"}, {"custom.json", `{"name":"custom","successful":false,"message":"oops"}`}, {"invalid.json", `{"name":"invalid"}`}, {"gcc.xml", `<root>src/a.c:31:12: warning: unused field [-Wunused-field]</root>`}} {
		if err := writer.WriteHeader(&tar.Header{Name: item[0], Size: int64(len(item[1]))}); err != nil {
			t.Fatal(err)
		}
		if _, err := writer.Write([]byte(item[1])); err != nil {
			t.Fatal(err)
		}
	}
	if err := writer.WriteHeader(&tar.Header{Name: "link.xml", Linkname: "/etc/passwd", Typeflag: tar.TypeSymlink}); err != nil {
		t.Fatal(err)
	}
	if err := writer.Close(); err != nil {
		t.Fatal(err)
	}
	logs := &buildLogs{limit: 10, width: 1000}
	result := model.BuildResult{Jobs: []model.Tests{{}}}
	if err := readReports(&archive, &result, logs, 3); err != nil {
		t.Fatal(err)
	}
	if len(logs.entries) != 1 || !strings.Contains(logs.entries[0].Log, "bad.xml") {
		t.Fatal("invalid report did not produce a warning")
	}
	tests := result.Jobs[0]
	if len(tests.FailedTests) != 1 || tests.FailedTests[0].TestMessages[0] != "oop" || len(tests.SuccessfulTests) != 1 || tests.SuccessfulTests[0].Name != "ok" {
		t.Fatalf("unexpected tests: %+v", tests)
	}
	issues := result.StaticCodeAnalysisReports[0].Issues
	if len(issues) != 1 || model.Value(issues[0].Category) != "BadPractice" || model.Value(issues[0].StartLine) != 31 {
		t.Fatal("unexpected GCC issue")
	}
}

// The limits for the size of a report, the lines of the log and the number of tests.
func TestLimits(t *testing.T) {
	var archive bytes.Buffer
	writer := tar.NewWriter(&archive)
	if err := writer.WriteHeader(&tar.Header{Name: "checkstyle-result.xml", Size: maxFileSize + 1}); err != nil {
		t.Fatal(err)
	}
	logs := &buildLogs{width: 5, limit: 2}
	result := model.BuildResult{Jobs: []model.Tests{{}}}
	if err := readReports(&archive, &result, logs, 20000); err == nil || !strings.Contains(err.Error(), "too large") {
		t.Fatal("oversized SCA report must fail the job")
	}
	fmt.Fprint(logs, "123456789\nextra\n")
	if len(logs.entries) != 2 || logs.entries[1].Log != "12345\n" {
		t.Fatalf("log cap failed: %+v", logs.entries)
	}
	tests := model.Tests{SuccessfulTests: make([]model.Test, maxTests)}
	addTest(&tests, false, model.Test{Name: "last"})
	if len(tests.FailedTests) != 1 || len(tests.SuccessfulTests) != maxTests-1 {
		t.Fatal("failures should take precedence")
	}
}

// Whitespace in a failure message is kept, and Java knows more line breaks than Go.
func TestWhitespaceAndLineBreaks(t *testing.T) {
	var tests model.Tests
	if err := parseJUnit([]byte("<testsuites><testcase name='bad'/><testsuite><testcase name='x'><failure>    </failure></testcase></testsuite><testsuite name='t'><testcase name='y'><failure message='   '>oops</failure></testcase></testsuite></testsuites>"), &tests, 100, new(maxTotalSize)); err != nil {
		t.Fatal(err)
	}
	if len(tests.SuccessfulTests) != 0 || len(tests.FailedTests) != 2 || tests.FailedTests[0].TestMessages[0] != "    " || tests.FailedTests[1].TestMessages[0] != "   " {
		t.Fatal("failure messages differ from JUnitXmlParser")
	}
	logs := &buildLogs{limit: 20, width: 80}
	fmt.Fprint(logs, "a\rb\r\nc\nd\u0085e\u2028f")
	want := []string{"a\r", "b\r", "\n", "c\n", "d\u0085", "e\u2028", "f"}
	if len(logs.entries) != len(want) {
		t.Fatal("incorrect line count")
	}
	for i, line := range want {
		if logs.entries[i].Log != line {
			t.Errorf("line %d mismatch", i)
		}
	}
}

// A small report can refer to the same long text many times. The result contains it each
// time, so all of them count towards the limit.
func TestRepeatedText(t *testing.T) {
	long := strings.Repeat("x", 1<<20)
	sarif := func(issues int) string {
		findings := strings.Repeat(`{"ruleId":"r","message":{"id":"m"},"locations":[{"physicalLocation":{"artifactLocation":{"uri":"a.py"},"region":{"startLine":1}}}]},`, issues)
		return `{"runs":[{"tool":{"driver":{"name":"Ruff","rules":[{"id":"r","messageStrings":{"m":{"text":"` + long + `"}}}]}},"results":[` + strings.TrimSuffix(findings, ",") + `]}]}`
	}
	junit := func(tests int) string {
		return "<testsuite><testsuite name=\"" + long + "\">" + strings.Repeat("<testcase name=\"a\"/>", tests) + "</testsuite></testsuite>"
	}
	read := func(name, data string) (model.BuildResult, error) {
		var archive bytes.Buffer
		writer := tar.NewWriter(&archive)
		if err := writer.WriteHeader(&tar.Header{Name: name, Size: int64(len(data))}); err != nil {
			t.Fatal(err)
		}
		if _, err := writer.Write([]byte(data)); err != nil {
			t.Fatal(err)
		}
		if err := writer.Close(); err != nil {
			t.Fatal(err)
		}
		result := model.BuildResult{Jobs: []model.Tests{{}}}
		err := readReports(&archive, &result, &buildLogs{limit: 10, width: 100}, 20000)
		return result, err
	}
	spotbugs := func(findings int) string {
		return "<BugCollection><Project><SrcDir>" + long + "</SrcDir></Project>" + strings.Repeat("<BugInstance type='r'><SourceLine sourcepath='A.java' start='1' end='1'/></BugInstance>", findings) + "</BugCollection>"
	}
	if result, err := read("spotbugsXml.xml", spotbugs(10)); err != nil || len(result.StaticCodeAnalysisReports[0].Issues) != 10 || *result.StaticCodeAnalysisReports[0].Issues[9].FilePath != long+"/A.java" {
		t.Fatalf("findings in a long directory: %v", err)
	}
	if result, err := read("ruff.sarif", sarif(10)); err != nil || len(result.StaticCodeAnalysisReports[0].Issues) != 10 {
		t.Fatalf("findings with a long message: %v", err)
	}
	if result, err := read("result.xml", junit(10)); err != nil || len(result.Jobs[0].SuccessfulTests) != 10 || result.Jobs[0].SuccessfulTests[0].Name != long+".a" {
		t.Fatalf("tests with a long suite name: %v", err)
	}
	// Both reports are small, but their result would not fit into memory.
	for name, data := range map[string]string{"ruff.sarif": sarif(1000), "result.xml": junit(1000), "spotbugsXml.xml": spotbugs(1000)} {
		if _, err := read(name, data); err == nil || !strings.Contains(err.Error(), "too much text") {
			t.Fatalf("incomplete result of %s: %v", name, err)
		}
	}
}

// The paths have to be checked before the whole report is in memory.
func TestRepeatedPaths(t *testing.T) {
	long := strings.Repeat("x", 1<<20)
	report, err := analysisReport("SPOTBUGS", []byte("<BugCollection><Project><SrcDir>"+long+"</SrcDir></Project><BugInstance>"+strings.Repeat("<SourceLine sourcepath='A.java'/>", 1000)+"</BugInstance></BugCollection>"))
	if err != nil || len(report.Issues) > maxTotalSize>>20 {
		t.Fatalf("%d findings with a long directory: %v", len(report.Issues), err)
	}
	report, err = analysisReport("PMD", []byte("<pmd><file name='src\\A.java'><violation/><violation/></file></pmd>"))
	if err != nil || *report.Issues[0].FilePath != "src/A.java" || report.Issues[0].FilePath != report.Issues[1].FilePath {
		t.Fatalf("the findings of a file do not share its path: %v", err)
	}
}

// The limit covers both formats of test reports.
func TestTextLimitIncludesCustomTests(t *testing.T) {
	var tests model.Tests
	left := 5
	for range 2 {
		parseCustom([]byte(`{"name":"test","successful":true}`), &tests, 100, &left)
	}
	if left >= 0 || len(tests.SuccessfulTests) != 1 {
		t.Fatalf("%d tests, %d bytes left", len(tests.SuccessfulTests), left)
	}
}

// Findings behind the limit must not stay in memory with the result.
func TestIssueLimitDropsFindings(t *testing.T) {
	var archive bytes.Buffer
	writer := tar.NewWriter(&archive)
	for i, findings := range []int{maxIssues - 1, 3, 3} {
		data := "<BugCollection><BugInstance>" + strings.Repeat("<SourceLine sourcepath='A.java'/>", findings) + "</BugInstance></BugCollection>"
		if err := writer.WriteHeader(&tar.Header{Name: fmt.Sprintf("%d/spotbugsXml.xml", i), Size: int64(len(data))}); err != nil {
			t.Fatal(err)
		}
		if _, err := writer.Write([]byte(data)); err != nil {
			t.Fatal(err)
		}
	}
	if err := writer.Close(); err != nil {
		t.Fatal(err)
	}
	result := model.BuildResult{Jobs: []model.Tests{{}}}
	if err := readReports(&archive, &result, &buildLogs{limit: 10, width: 100}, 20000); err != nil {
		t.Fatal(err)
	}
	reports := result.StaticCodeAnalysisReports
	if len(reports) != 3 || len(reports[0].Issues) != maxIssues-1 || len(reports[1].Issues) != 1 || cap(reports[1].Issues) != 1 || reports[2].Issues == nil || cap(reports[2].Issues) != 0 {
		t.Fatal("dropped findings are still part of the result")
	}
}

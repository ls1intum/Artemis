package runner

import (
	_ "embed"
	"encoding/xml"
	"fmt"
	"path"
	"regexp"
	"strconv"
	"strings"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

var tools = map[string]model.Tool{
	"checkstyle-result.xml": "CHECKSTYLE", "pmd.xml": "PMD", "cpd.xml": "PMD_CPD", "spotbugsXml.xml": "SPOTBUGS", "gcc.xml": "GCC", "swiftlint-result.xml": "SWIFTLINT",
	"clang-tidy.sarif": "CLANG_TIDY", "clippy.sarif": "CLIPPY", "dart_analyze.sarif": "DART_ANALYZE", "eslint.sarif": "ESLINT", "lintr_results.sarif": "LINTR",
	"rubocop.sarif": "RUBOCOP", "ruff.sarif": "RUFF", "detekt.sarif": "DETEKT", "golangci-lint.sarif": "GOLANGCI_LINT", "roslyn.sarif": "ROSLYN",
}

// Rule groups from SwiftLintRuleKinds and ClippyCategorizer. Neither
// tool includes a category with each finding.
//
//go:embed lint-categories.txt
var groups string

var categories = func() map[string]string {
	out := map[string]string{}
	for line := range strings.Lines(groups) {
		fields := strings.Fields(line)
		for _, rule := range fields[2:] {
			out[fields[0]+"/"+rule] = fields[1]
		}
	}
	return out
}()

type analysisXML struct {
	Content string `xml:",chardata"`
	Files   []struct {
		Name   string `xml:"name,attr"`
		Errors []struct {
			Line     *int    `xml:"line,attr"`
			Column   *int    `xml:"column,attr"`
			Severity *string `xml:"severity,attr"`
			Message  *string `xml:"message,attr"`
			Source   string  `xml:"source,attr"`
		} `xml:"error"`
		Violations []struct {
			Rule     *string `xml:"rule,attr"`
			Set      *string `xml:"ruleset,attr"`
			Priority *string `xml:"priority,attr"`
			Start    int     `xml:"beginline,attr"`
			End      int     `xml:"endline,attr"`
			Column   int     `xml:"begincolumn,attr"`
			Last     int     `xml:"endcolumn,attr"`
			Message  string  `xml:",chardata"`
		} `xml:"violation"`
	} `xml:"file"`
	Duplications []struct {
		Lines int `xml:"lines,attr"`
		Files []struct {
			Path   string `xml:"path,attr"`
			Start  int    `xml:"line,attr"`
			End    int    `xml:"endline,attr"`
			Column int    `xml:"column,attr"`
			Last   int    `xml:"endcolumn,attr"`
		} `xml:"file"`
	} `xml:"duplication"`
	Sources []string `xml:"Project>SrcDir"`
	Bugs    []struct {
		Rule     *string `xml:"type,attr"`
		Category *string `xml:"category,attr"`
		Priority *string `xml:"priority,attr"`
		Message  *string `xml:"LongMessage"`
		Lines    []struct {
			Path  string `xml:"sourcepath,attr"`
			Start int    `xml:"start,attr"`
			End   int    `xml:"end,attr"`
		} `xml:"SourceLine"`
	} `xml:"BugInstance"`
}

func unix(s string) string { return strings.ReplaceAll(s, "\\", "/") }

func analysisReport(tool model.Tool, data []byte) (model.Report, error) {
	report := model.Report{Tool: tool, Issues: []model.Issue{}}
	var doc analysisXML
	switch tool {
	case "GCC", "PMD", "PMD_CPD", "CHECKSTYLE", "SWIFTLINT", "SPOTBUGS":
		if err := xml.Unmarshal(xmlText(data), &doc); err != nil {
			return report, err
		}
	default:
		return sarif(tool, data)
	}
	switch tool {
	case "GCC":
		for line := range strings.Lines(doc.Content) {
			if issue, ok := gccWarning(strings.TrimSpace(line)); ok {
				report.Issues = append(report.Issues, issue)
			}
		}
	case "PMD":
		for _, f := range doc.Files {
			file := unix(f.Name)
			for _, v := range f.Violations {
				report.Issues = append(report.Issues, model.Issue{
					FilePath: &file, StartLine: &v.Start, EndLine: &v.End, StartColumn: &v.Column, EndColumn: &v.Last,
					Rule: v.Rule, Category: v.Set, Message: new(strings.TrimSpace(v.Message)), Priority: v.Priority,
				})
			}
		}
	case "PMD_CPD":
		category := "Copy/Paste Detection"
		for _, dup := range doc.Duplications {
			var msg strings.Builder
			fmt.Fprintf(&msg, "Code duplication of %d lines in the following files:", dup.Lines)
			for _, f := range dup.Files {
				fmt.Fprintf(&msg, "\n - %s: Lines %d to %d", path.Base(unix(f.Path)), f.Start, f.End)
			}
			text := msg.String()
			for _, f := range dup.Files {
				report.Issues = append(report.Issues, model.Issue{FilePath: new(unix(f.Path)), StartLine: &f.Start, EndLine: &f.End,
					StartColumn: &f.Column, EndColumn: &f.Last, Rule: &category, Category: &category, Message: &text})
			}
		}
	case "SPOTBUGS":
		dir := ""
		if len(doc.Sources) > 0 {
			dir = doc.Sources[0]
		}
		dir = strings.TrimSuffix(dir, "/") + "/"
		// Every finding repeats the directory. Stop as soon as the paths alone
		// exceed the text limit. The caller refuses such a report, but it would
		// be too late if all of them were in memory first.
		left := maxTotal
		for _, bug := range doc.Bugs {
			for _, line := range bug.Lines {
				if left < 0 {
					return report, nil
				}
				file := unix(dir + line.Path)
				left -= len(file)
				report.Issues = append(report.Issues, model.Issue{FilePath: &file, StartLine: &line.Start, EndLine: &line.End,
					Rule: bug.Rule, Category: bug.Category, Message: bug.Message, Priority: bug.Priority})
			}
		}
	case "CHECKSTYLE", "SWIFTLINT":
		for _, f := range doc.Files {
			for _, e := range f.Errors {
				parts := strings.Split(e.Source, ".")
				rule, category := parts[len(parts)-1], "Unknown"
				if len(parts) > 1 {
					category = parts[len(parts)-2]
				}
				if category == "checks" {
					category = "miscellaneous"
				}
				if tool == "SWIFTLINT" {
					if strings.TrimSpace(rule) == "" {
						rule = "Unknown"
					}
					category = categories["swift/"+rule]
					if category == "" {
						category = "miscellaneous"
					}
				}
				report.Issues = append(report.Issues, model.Issue{FilePath: &f.Name, StartLine: e.Line, EndLine: e.Line, StartColumn: e.Column, EndColumn: e.Column,
					Rule: &rule, Category: &category, Message: e.Message, Priority: e.Severity})
			}
		}
	}
	return report, nil
}

var gccPattern = regexp.MustCompile(`^(.+?):(\d+):(\d+):\s*(warning|error|note):\s*(.+?)(?:\s+\[(-W[^\]]+)\])?$`)

func gccWarning(line string) (model.Issue, bool) {
	m := gccPattern.FindStringSubmatch(line)
	if m == nil {
		return model.Issue{}, false
	}
	l, err := strconv.Atoi(m[2])
	col, err2 := strconv.Atoi(m[3])
	if err != nil || err2 != nil {
		return model.Issue{}, false
	}
	rule, category := m[6], "Misc"
	switch {
	case rule == "":
		rule = "compiler-" + m[4]
	case strings.HasPrefix(rule, "-Wunused"):
		category = "BadPractice"
	case strings.Contains(rule, "implicit") || strings.Contains(rule, "declaration"):
		category = "UndefinedBehavior"
	case strings.Contains(rule, "format"):
		category = "Security"
	case strings.Contains(rule, "uninitialized"):
		category = "UndefinedBehavior"
	}
	return model.Issue{FilePath: new(unix(m[1])), StartLine: &l, EndLine: &l, StartColumn: &col, EndColumn: &col,
		Rule: &rule, Category: &category, Message: new(strings.TrimSpace(m[5])), Priority: &m[4]}, true
}

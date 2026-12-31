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

// This file reads the reports of the static code analysis tools that write XML. The file
// sarif.go reads the others. The Java package scaparser has a parser class for each format,
// and the findings have to be the same.

// tools maps the name of a report file to its tool.
var tools = map[string]model.Tool{
	"checkstyle-result.xml": "CHECKSTYLE", "pmd.xml": "PMD", "cpd.xml": "PMD_CPD", "spotbugsXml.xml": "SPOTBUGS", "gcc.xml": "GCC", "swiftlint-result.xml": "SWIFTLINT",
	"clang-tidy.sarif": "CLANG_TIDY", "clippy.sarif": "CLIPPY", "dart_analyze.sarif": "DART_ANALYZE", "eslint.sarif": "ESLINT", "lintr_results.sarif": "LINTR",
	"rubocop.sarif": "RUBOCOP", "ruff.sarif": "RUFF", "detekt.sarif": "DETEKT", "golangci-lint.sarif": "GOLANGCI_LINT", "roslyn.sarif": "ROSLYN",
}

// Rule groups from SwiftLintRuleKinds and ClippyCategorizer. Neither
// tool includes a category with each finding. The line with go:embed is an instruction for
// the compiler, which puts the content of the file into the variable.
//
//go:embed lint-categories.txt
var lintCategories string

// categories maps a language and a rule, for example swift/line_length, to the category
// of the rule. The function runs once when the program starts.
var categories = func() map[string]string {
	result := map[string]string{}
	for line := range strings.Lines(lintCategories) {
		fields := strings.Fields(line)
		for _, rule := range fields[2:] {
			result[fields[0]+"/"+rule] = fields[1]
		}
	}
	return result
}()

// analysisXML fits the reports of all XML tools. Each tool fills only some of the fields.
// The texts behind the fields tell the XML decoder which element or attribute belongs to
// a field, like the annotations of Jackson. A pointer stays nil if it is missing.
type analysisXML struct {
	// GCC: the output of the compiler as a text.
	Content string `xml:",chardata"`
	// Checkstyle and SwiftLint list errors for each file, and PMD lists violations.
	Files []struct {
		Name   string `xml:"name,attr"`
		Errors []struct {
			Line     *int    `xml:"line,attr"`
			Column   *int    `xml:"column,attr"`
			Severity *string `xml:"severity,attr"`
			Message  *string `xml:"message,attr"`
			Source   string  `xml:"source,attr"`
		} `xml:"error"`
		Violations []struct {
			Rule        *string `xml:"rule,attr"`
			RuleSet     *string `xml:"ruleset,attr"`
			Priority    *string `xml:"priority,attr"`
			StartLine   int     `xml:"beginline,attr"`
			EndLine     int     `xml:"endline,attr"`
			StartColumn int     `xml:"begincolumn,attr"`
			EndColumn   int     `xml:"endcolumn,attr"`
			Message     string  `xml:",chardata"`
		} `xml:"violation"`
	} `xml:"file"`
	// The copy/paste detection of PMD.
	Duplications []struct {
		Lines int `xml:"lines,attr"`
		Files []struct {
			Path        string `xml:"path,attr"`
			StartLine   int    `xml:"line,attr"`
			EndLine     int    `xml:"endline,attr"`
			StartColumn int    `xml:"column,attr"`
			EndColumn   int    `xml:"endcolumn,attr"`
		} `xml:"file"`
	} `xml:"duplication"`
	// SpotBugs. The paths of the findings are relative to the first source directory.
	Sources []string `xml:"Project>SrcDir"`
	Bugs    []struct {
		Rule     *string `xml:"type,attr"`
		Category *string `xml:"category,attr"`
		Priority *string `xml:"priority,attr"`
		Message  *string `xml:"LongMessage"`
		Lines    []struct {
			Path      string `xml:"sourcepath,attr"`
			StartLine int    `xml:"start,attr"`
			EndLine   int    `xml:"end,attr"`
		} `xml:"SourceLine"`
	} `xml:"BugInstance"`
}

// unixPath replaces the separators of a Windows path.
func unixPath(filePath string) string { return strings.ReplaceAll(filePath, "\\", "/") }

// analysisReport converts the report of a tool into the findings for the core. Every case
// below handles one format. The findings point to the values of the parsed document instead
// of copying them, which is safe because nothing changes the document later.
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
		for _, sourceFile := range doc.Files {
			filePath := unixPath(sourceFile.Name)
			for _, violation := range sourceFile.Violations {
				report.Issues = append(report.Issues, model.Issue{
					FilePath: &filePath, StartLine: &violation.StartLine, EndLine: &violation.EndLine, StartColumn: &violation.StartColumn, EndColumn: &violation.EndColumn,
					Rule: violation.Rule, Category: violation.RuleSet, Message: new(strings.TrimSpace(violation.Message)), Priority: violation.Priority,
				})
			}
		}
	case "PMD_CPD":
		category := "Copy/Paste Detection"
		for _, duplication := range doc.Duplications {
			var description strings.Builder
			fmt.Fprintf(&description, "Code duplication of %d lines in the following files:", duplication.Lines)
			for _, occurrence := range duplication.Files {
				fmt.Fprintf(&description, "\n - %s: Lines %d to %d", path.Base(unixPath(occurrence.Path)), occurrence.StartLine, occurrence.EndLine)
			}
			text := description.String()
			for _, occurrence := range duplication.Files {
				report.Issues = append(report.Issues, model.Issue{FilePath: new(unixPath(occurrence.Path)), StartLine: &occurrence.StartLine, EndLine: &occurrence.EndLine,
					StartColumn: &occurrence.StartColumn, EndColumn: &occurrence.EndColumn, Rule: &category, Category: &category, Message: &text})
			}
		}
	case "SPOTBUGS":
		directory := ""
		if len(doc.Sources) > 0 {
			directory = doc.Sources[0]
		}
		directory = strings.TrimSuffix(directory, "/") + "/"
		// Every finding repeats the directory. Stop as soon as the paths alone
		// exceed the text limit. The caller refuses such a report, but it would
		// be too late if all of them were in memory first.
		remaining := maxTotalSize
		for _, bug := range doc.Bugs {
			for _, location := range bug.Lines {
				if remaining < 0 {
					return report, nil
				}
				filePath := unixPath(directory + location.Path)
				remaining -= len(filePath)
				report.Issues = append(report.Issues, model.Issue{FilePath: &filePath, StartLine: &location.StartLine, EndLine: &location.EndLine,
					Rule: bug.Rule, Category: bug.Category, Message: bug.Message, Priority: bug.Priority})
			}
		}
	case "CHECKSTYLE", "SWIFTLINT":
		for _, sourceFile := range doc.Files {
			for _, violation := range sourceFile.Errors {
				// The source is the class of the check. Its package is the category, for
				// example com.puppycrawl.tools.checkstyle.checks.naming.MemberNameCheck.
				parts := strings.Split(violation.Source, ".")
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
				report.Issues = append(report.Issues, model.Issue{FilePath: &sourceFile.Name, StartLine: violation.Line, EndLine: violation.Line, StartColumn: violation.Column, EndColumn: violation.Column,
					Rule: &rule, Category: &category, Message: violation.Message, Priority: violation.Severity})
			}
		}
	}
	return report, nil
}

// gccPattern matches a line such as "src/a.c:31:12: warning: unused field [-Wunused-field]".
var gccPattern = regexp.MustCompile(`^(.+?):(\d+):(\d+):\s*(warning|error|note):\s*(.+?)(?:\s+\[(-W[^\]]+)\])?$`)

// gccWarning converts one line of the output of GCC, or returns false if the line is not a
// message with a position. GCC has no categories, so they are derived from the names of the
// options.
func gccWarning(line string) (model.Issue, bool) {
	match := gccPattern.FindStringSubmatch(line)
	if match == nil {
		return model.Issue{}, false
	}
	lineNumber, err := strconv.Atoi(match[2])
	column, columnErr := strconv.Atoi(match[3])
	if err != nil || columnErr != nil {
		return model.Issue{}, false
	}
	rule, category := match[6], "Misc"
	switch {
	case rule == "":
		rule = "compiler-" + match[4]
	case strings.HasPrefix(rule, "-Wunused"):
		category = "BadPractice"
	case strings.Contains(rule, "implicit") || strings.Contains(rule, "declaration"):
		category = "UndefinedBehavior"
	case strings.Contains(rule, "format"):
		category = "Security"
	case strings.Contains(rule, "uninitialized"):
		category = "UndefinedBehavior"
	}
	return model.Issue{FilePath: new(unixPath(match[1])), StartLine: &lineNumber, EndLine: &lineNumber, StartColumn: &column, EndColumn: &column,
		Rule: &rule, Category: &category, Message: new(strings.TrimSpace(match[5])), Priority: &match[4]}, true
}

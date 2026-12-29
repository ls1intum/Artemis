package runner

import (
	"cmp"
	"encoding/json"
	"errors"
	"net/url"
	"slices"
	"strings"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// This file reads reports in the SARIF format, a JSON format that many tools share. The
// JSON decoder finds the keys by the names of the fields and ignores their case. So do not
// rename a field of the structs in this file.

// sarifMessage is a text, or the ID of a text that the rule or the tool defines.
type sarifMessage struct {
	ID   string
	Text *string
}

// sarifRule describes a check of a tool.
type sarifRule struct {
	ID                   string
	MessageStrings       map[string]sarifMessage
	DefaultConfiguration struct{ Level string }
	Properties           struct{ Category, Kind, Type string }
}

// sarifFinding is one entry of the results. It names its rule by ID, by the index in the
// list of rules, or both.
type sarifFinding struct {
	RuleID    string
	RuleIndex *int
	Rule      struct {
		ID    string
		Index *int
	}
	Level     string
	Message   sarifMessage
	Locations []struct {
		PhysicalLocation struct {
			ArtifactLocation struct{ URI string }
			Region           struct{ StartLine, StartColumn, EndLine, EndColumn *int }
		}
	}
}

// sarif converts a SARIF report into the findings for the core. cmp.Or returns the first
// of its arguments that is not the zero value, which is nil for a pointer.
//
// Use the first run and physical location, as in Artemis SarifParser.
// Invalid individual findings do not invalidate their siblings.
func sarif(tool model.Tool, data []byte) (model.Report, error) {
	var doc struct {
		Runs []struct {
			Tool struct {
				Driver struct {
					Rules                []sarifRule
					GlobalMessageStrings map[string]sarifMessage
				}
			}
			Results []sarifFinding
		}
	}
	report := model.Report{Tool: tool, Issues: []model.Issue{}}
	if err := json.Unmarshal(data, &doc); err != nil {
		return report, err
	}
	if len(doc.Runs) == 0 {
		return report, errors.New("missing SARIF run")
	}
	run := doc.Runs[0]
	driver := run.Tool.Driver
	// If an ID occurs twice, the first rule counts.
	rules := map[string]sarifRule{}
	for _, rule := range driver.Rules {
		if _, ok := rules[rule.ID]; !ok {
			rules[rule.ID] = rule
		}
	}
	for _, finding := range run.Results {
		ruleID := cmp.Or(finding.RuleID, finding.Rule.ID)
		if len(finding.Locations) == 0 || ruleID == "" {
			continue
		}
		location := finding.Locations[0].PhysicalLocation
		region := location.Region
		file, err := url.Parse(location.ArtifactLocation.URI)
		if err != nil || file.Path == "" || region.StartLine == nil {
			continue
		}
		index := cmp.Or(finding.RuleIndex, finding.Rule.Index)
		// Prefer the index of the rule to its ID. An ID can also have a suffix after the
		// last slash that the list of rules does not contain.
		rule, ok := rules[ruleID]
		if index != nil && *index >= 0 && *index < len(driver.Rules) {
			rule, ok = driver.Rules[*index], true
		} else if !ok {
			if separator := strings.LastIndexByte(ruleID, '/'); separator >= 0 {
				rule, ok = rules[ruleID[:separator]]
			}
		}
		text := cmp.Or(finding.Message.Text, rule.MessageStrings[finding.Message.ID].Text, driver.GlobalMessageStrings[finding.Message.ID].Text)
		if text == nil {
			continue
		}
		if tool == "RUBOCOP" && ok {
			text = new(strings.TrimPrefix(*text, rule.ID+": "))
		}
		level := cmp.Or(finding.Level, rule.DefaultConfiguration.Level, "warning")
		rule.ID = cmp.Or(rule.ID, ruleID)
		column := cmp.Or(region.StartColumn, new(1))
		report.Issues = append(report.Issues, model.Issue{
			FilePath: &file.Path, StartLine: region.StartLine, EndLine: cmp.Or(region.EndLine, region.StartLine),
			StartColumn: column, EndColumn: cmp.Or(region.EndColumn, new(*column+1)), Rule: &ruleID,
			Category: new(category(tool, rule)), Message: text, Priority: &level,
		})
	}
	return report, nil
}

// category returns the category of a finding. Every tool names it in another place or not
// at all. Each case does the same as the categorizer of the tool in Java.
func category(tool model.Tool, rule sarifRule) string {
	switch tool {
	case "CLIPPY":
		if group := categories["rust/"+rule.ID]; group != "" {
			return group
		}
		if strings.HasPrefix(rule.ID, "clippy::") {
			return "clippy_other"
		}
		return "rust_other"
	case "DART_ANALYZE":
		return cmp.Or(rule.Properties.Type, "UNKNOWN")
	case "RUFF":
		return cmp.Or(rule.Properties.Kind, "Unknown")
	case "RUBOCOP":
		name, _, _ := strings.Cut(rule.ID, "/")
		return name
	case "DETEKT":
		parts := strings.SplitN(rule.ID, ".", 3)
		if len(parts) == 3 && parts[0] == "detekt" && slices.Contains([]string{"complexity", "coroutines", "empty-blocks", "exceptions", "naming", "performance", "potential-bugs", "style"}, parts[1]) {
			return parts[1]
		}
		return "other"
	case "ROSLYN":
		group := rule.Properties.Category
		if group == "" && strings.HasPrefix(rule.ID, "CS") {
			return "Compiler"
		}
		if slices.Contains([]string{"Compiler", "Design", "Documentation", "Globalization", "Interoperability", "Maintainability", "Naming", "Performance", "Reliability", "Security", "Style", "Usage"}, group) {
			return group
		}
		return "Other"
	default:
		return "Lint"
	}
}

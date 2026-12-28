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

type message struct {
	ID   string
	Text *string
}

type rule struct {
	ID                   string
	MessageStrings       map[string]message
	DefaultConfiguration struct{ Level string }
	Properties           struct{ Category, Kind, Type string }
}

type finding struct {
	RuleID    string
	RuleIndex *int
	Rule      struct {
		ID    string
		Index *int
	}
	Level     string
	Message   message
	Locations []struct {
		PhysicalLocation struct {
			ArtifactLocation struct{ URI string }
			Region           struct{ StartLine, StartColumn, EndLine, EndColumn *int }
		}
	}
}

// Use the first run and physical location, as in Artemis SarifParser.
// Invalid individual findings do not invalidate their siblings.
func sarif(tool model.Tool, data []byte) (model.Report, error) {
	var doc struct {
		Runs []struct {
			Tool struct {
				Driver struct {
					Rules                []rule
					GlobalMessageStrings map[string]message
				}
			}
			Results []finding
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
	rules := map[string]rule{}
	for _, r := range driver.Rules {
		if _, ok := rules[r.ID]; !ok {
			rules[r.ID] = r
		}
	}
	for _, f := range run.Results {
		id := cmp.Or(f.RuleID, f.Rule.ID)
		if len(f.Locations) == 0 || id == "" {
			continue
		}
		loc := f.Locations[0].PhysicalLocation
		region := loc.Region
		file, err := url.Parse(loc.ArtifactLocation.URI)
		if err != nil || file.Path == "" || region.StartLine == nil {
			continue
		}
		idx := cmp.Or(f.RuleIndex, f.Rule.Index)
		r, ok := rules[id]
		if idx != nil && *idx >= 0 && *idx < len(driver.Rules) {
			r, ok = driver.Rules[*idx], true
		} else if !ok {
			if i := strings.LastIndexByte(id, '/'); i >= 0 {
				r, ok = rules[id[:i]]
			}
		}
		text := cmp.Or(f.Message.Text, r.MessageStrings[f.Message.ID].Text, driver.GlobalMessageStrings[f.Message.ID].Text)
		if text == nil {
			continue
		}
		if tool == "RUBOCOP" && ok {
			text = new(strings.TrimPrefix(*text, r.ID+": "))
		}
		level := cmp.Or(f.Level, r.DefaultConfiguration.Level, "warning")
		r.ID = cmp.Or(r.ID, id)
		col := cmp.Or(region.StartColumn, new(1))
		report.Issues = append(report.Issues, model.Issue{
			FilePath: &file.Path, StartLine: region.StartLine, EndLine: cmp.Or(region.EndLine, region.StartLine),
			StartColumn: col, EndColumn: cmp.Or(region.EndColumn, new(*col+1)), Rule: &id,
			Category: new(category(tool, r)), Message: text, Priority: &level,
		})
	}
	return report, nil
}

func category(tool model.Tool, r rule) string {
	switch tool {
	case "CLIPPY":
		if c := categories["rust/"+r.ID]; c != "" {
			return c
		}
		if strings.HasPrefix(r.ID, "clippy::") {
			return "clippy_other"
		}
		return "rust_other"
	case "DART_ANALYZE":
		return cmp.Or(r.Properties.Type, "UNKNOWN")
	case "RUFF":
		return cmp.Or(r.Properties.Kind, "Unknown")
	case "RUBOCOP":
		name, _, _ := strings.Cut(r.ID, "/")
		return name
	case "DETEKT":
		parts := strings.SplitN(r.ID, ".", 3)
		if len(parts) == 3 && parts[0] == "detekt" && slices.Contains([]string{"complexity", "coroutines", "empty-blocks", "exceptions", "naming", "performance", "potential-bugs", "style"}, parts[1]) {
			return parts[1]
		}
		return "other"
	case "ROSLYN":
		c := r.Properties.Category
		if c == "" && strings.HasPrefix(r.ID, "CS") {
			return "Compiler"
		}
		if slices.Contains([]string{"Compiler", "Design", "Documentation", "Globalization", "Interoperability", "Maintainability", "Naming", "Performance", "Reliability", "Security", "Style", "Usage"}, c) {
			return c
		}
		return "Other"
	default:
		return "Lint"
	}
}

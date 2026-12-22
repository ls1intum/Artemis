package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"strings"
)

const maxWrappers = 3

var (
	errInvalidJSON     = errors.New("invalid JSON")
	errTooManyWrappers = errors.New("too many model wrappers")
)

type envelope struct {
	Version, Model, Nodes, Edges, Elements, Relationships json.RawMessage
}

// extractDiagram selects the outermost diagram. Check the object at the depth
// limit too, since the renderer would otherwise follow its model field again.
func extractDiagram(body []byte) ([]byte, error) {
	for depth := 0; ; depth++ {
		if !json.Valid(body) {
			return nil, errInvalidJSON
		}
		var e envelope
		if json.Unmarshal(body, &e) != nil {
			return body, nil
		}
		// A wrapper may carry its own numeric version. Diagram versions are strings.
		var version string
		if len(e.Version) > 0 && json.Unmarshal(e.Version, &version) == nil && e.isDiagram(version) {
			return e.prepareDiagram(body, version)
		}
		if len(e.Model) == 0 {
			return body, nil
		}
		if depth == maxWrappers {
			return nil, errTooManyWrappers
		}
		body = e.Model
		if body[0] == '"' {
			var model string
			if err := json.Unmarshal(body, &model); err != nil {
				return nil, err
			}
			body = []byte(model)
		}
	}
}

func (e envelope) isDiagram(version string) bool {
	starts := func(raw json.RawMessage, prefix string) bool { return bytes.HasPrefix(raw, []byte(prefix)) }
	switch {
	case strings.HasPrefix(version, "4."):
		return starts(e.Nodes, "[") && starts(e.Edges, "[")
	case strings.HasPrefix(version, "3."):
		return starts(e.Elements, "{") && starts(e.Relationships, "{")
	case strings.HasPrefix(version, "2."):
		return starts(e.Elements, "[") && starts(e.Relationships, "[")
	}
	return false
}

// The renderer needs a three-part version for historical Artemis 2.0 diagrams
// and treats any model field as a wrapper. Leave all other diagrams untouched.
func (e envelope) prepareDiagram(body []byte, version string) ([]byte, error) {
	if len(e.Model) == 0 && version != "2.0" {
		return body, nil
	}
	var fields map[string]json.RawMessage
	if err := json.Unmarshal(body, &fields); err != nil {
		return nil, err
	}
	for name := range fields {
		// Like encoding/json, the renderer matches field names in any case.
		switch {
		case strings.EqualFold(name, "model"):
			delete(fields, name)
		case version == "2.0" && strings.EqualFold(name, "version"):
			fields[name] = json.RawMessage(`"2.0.0"`)
		}
	}
	// Escaping HTML could push a diagram over the input limit.
	var out bytes.Buffer
	encoder := json.NewEncoder(&out)
	encoder.SetEscapeHTML(false)
	err := encoder.Encode(fields)
	return bytes.TrimSpace(out.Bytes()), err
}

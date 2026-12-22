package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"strings"
)

var errInvalidJSON = errors.New("invalid JSON")

type envelope struct {
	Version, Model, Nodes, Edges, Elements, Relationships json.RawMessage
}

// extractDiagram returns the outermost diagram, which Artemis sends as a string
// in the model field. The renderer always follows that field, so drop it from
// objects that are diagrams themselves. It fails only on invalid JSON and
// leaves it to the renderer to reject unsupported models.
func extractDiagram(body []byte) ([]byte, error) {
	for range 3 {
		if !json.Valid(body) {
			return nil, errInvalidJSON
		}
		var e envelope
		if json.Unmarshal(body, &e) != nil || len(e.Model) == 0 {
			return body, nil
		}
		if e.isDiagram() {
			return withoutModel(body)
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
	if !json.Valid(body) {
		return nil, errInvalidJSON
	}
	return body, nil
}

func (e envelope) isDiagram() bool {
	// A wrapper may carry its own version, even as a number. Only diagrams use a string.
	var version string
	if json.Unmarshal(e.Version, &version) != nil {
		return false
	}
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

func withoutModel(body []byte) ([]byte, error) {
	var fields map[string]json.RawMessage
	if err := json.Unmarshal(body, &fields); err != nil {
		return nil, err
	}
	for name := range fields {
		// Like encoding/json, the renderer matches field names in any case.
		if strings.EqualFold(name, "model") {
			delete(fields, name)
		}
	}
	// Escaping HTML could push a diagram over the input limit.
	var out bytes.Buffer
	encoder := json.NewEncoder(&out)
	encoder.SetEscapeHTML(false)
	err := encoder.Encode(fields)
	return bytes.TrimSpace(out.Bytes()), err
}

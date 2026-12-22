package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"io"
	"io/fs"
	"path/filepath"
	"strings"
	"sync"
	"unicode"
)

// replacement is printed for a character that no bundled font can display.
const replacement = '\uFFFD'

// A PDF/UA export fails as a whole when a single character has no glyph. A student can type anything, so the service replaces what the fonts cannot
// display, counts it, and the template prints that count, instead of refusing the document.
type coverage struct {
	mu    sync.Mutex
	fonts []*charMap
	cache map[rune]bool
}

// loadCoverage reads the character maps of the fonts of a directory. Only those are kept in memory, not the fonts.
func loadCoverage(dir string) (*coverage, error) {
	c := &coverage{cache: map[rune]bool{}}
	err := filepath.WalkDir(dir, func(path string, entry fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		extension := strings.ToLower(filepath.Ext(path))
		if entry.IsDir() || (extension != ".ttf" && extension != ".otf" && extension != ".ttc") {
			return nil
		}
		maps, err := readCharMaps(path)
		if err != nil {
			return err
		}
		c.fonts = append(c.fonts, maps...)
		return nil
	})
	if err != nil {
		return nil, err
	}
	if len(c.fonts) == 0 {
		return nil, errors.New("no fonts in " + dir)
	}
	return c, nil
}

// covers reports whether a character can be printed: a font has a glyph for it, or it prints nothing (format characters such as the zero-width space). A few
// format characters are visible, for example the Arabic end of ayah, and need a glyph like any other.
func (c *coverage) covers(r rune) bool {
	if r == '\n' || r == '\t' || r == ' ' {
		return true
	}
	if unicode.IsControl(r) {
		return false
	}
	visibleFormat := unicode.Is(unicode.Prepended_Concatenation_Mark, r) || r >= 0x13430 && r <= 0x1345F
	if unicode.Is(unicode.Cf, r) && !visibleFormat || unicode.Is(unicode.Variation_Selector, r) {
		return true
	}
	c.mu.Lock()
	known, ok := c.cache[r]
	c.mu.Unlock()
	if ok {
		return known
	}
	found := false
	for _, font := range c.fonts {
		if font.has(r) {
			found = true
			break
		}
	}
	c.mu.Lock()
	c.cache[r] = found
	c.mu.Unlock()
	return found
}

// sanitizer cleans every string of a request.
type sanitizer struct {
	covers   func(rune) bool
	replaced int
}

// text normalises line breaks and replaces what cannot be printed. A string of a decoded JSON document is valid UTF-8, because the decoder replaces invalid bytes.
func (s *sanitizer) text(value string) string {
	if strings.ContainsRune(value, '\r') {
		value = strings.ReplaceAll(value, "\r\n", "\n")
		value = strings.ReplaceAll(value, "\r", "\n")
	}
	clean := true
	for _, r := range value {
		if !s.covers(r) {
			clean = false
			break
		}
	}
	if clean {
		return value
	}
	var out strings.Builder
	out.Grow(len(value))
	for _, r := range value {
		if s.covers(r) {
			out.WriteRune(r)
		} else {
			out.WriteRune(replacement)
			s.replaced++
		}
	}
	return out.String()
}

func (s *sanitizer) walk(value any) any {
	switch v := value.(type) {
	case string:
		return s.text(v)
	case []any:
		for i := range v {
			v[i] = s.walk(v[i])
		}
		return v
	case map[string]any:
		for key := range v {
			v[key] = s.walk(v[key])
		}
		return v
	default:
		return value
	}
}

// decodeRequest reads the one JSON object of a request.
func decodeRequest(body []byte) (map[string]any, error) {
	decoder := json.NewDecoder(bytes.NewReader(body))
	decoder.UseNumber()
	var root map[string]any
	if err := decoder.Decode(&root); err != nil {
		return nil, err
	}
	if _, err := decoder.Token(); err != io.EOF {
		return nil, errors.New("unexpected data after the request")
	}
	return root, nil
}

// encodeRequest writes the data of the template.
func encodeRequest(root map[string]any) ([]byte, error) {
	var out bytes.Buffer
	encoder := json.NewEncoder(&out)
	encoder.SetEscapeHTML(false)
	err := encoder.Encode(root)
	return out.Bytes(), err
}

// sanitize cleans every string of the request and returns the number of characters that were replaced. The count is also written to the request as "replacedGlyphs" for the
// template.
func sanitize(root map[string]any, covers func(rune) bool) int {
	s := &sanitizer{covers: covers}
	s.walk(root)
	root["replacedGlyphs"] = s.replaced
	return s.replaced
}

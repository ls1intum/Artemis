package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"io"
	"io/fs"
	"path/filepath"
	"regexp"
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

// covers reports whether a character can be printed: a font has a glyph for it, or it prints nothing (format characters such as the zero-width space).
func (c *coverage) covers(r rune) bool {
	if r == '\n' || r == '\t' || r == ' ' {
		return true
	}
	if unicode.IsControl(r) {
		return false
	}
	if unicode.Is(unicode.Cf, r) || unicode.Is(unicode.Variation_Selector, r) {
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

// sanitize returns the request with every string cleaned, and the number of characters that were replaced. The count is also written to the request as
// "replacedGlyphs" for the template.
func sanitize(body []byte, covers func(rune) bool) ([]byte, int, error) {
	decoder := json.NewDecoder(bytes.NewReader(body))
	decoder.UseNumber()
	var root map[string]any
	if err := decoder.Decode(&root); err != nil {
		return nil, 0, err
	}
	if _, err := decoder.Token(); err != io.EOF {
		return nil, 0, errors.New("unexpected data after the request")
	}
	keepSafeImages(root)
	s := &sanitizer{covers: covers}
	s.walk(root)
	root["replacedGlyphs"] = s.replaced
	var out bytes.Buffer
	encoder := json.NewEncoder(&out)
	encoder.SetEscapeHTML(false)
	if err := encoder.Encode(root); err != nil {
		return nil, 0, err
	}
	return out.Bytes(), s.replaced, nil
}

// An image of the request is an SVG that Artemis got from its diagram converter. Typst refuses absolute paths and paths outside of its root in an SVG, and the only
// files next to the request are the template and the data, but a drawing has no reason to refer to anything but itself, so the service keeps no drawing that does.
var (
	svgReference    = regexp.MustCompile(`(?is)\bhref\s*=\s*(?:"([^"]*)"|'([^']*)')`)
	svgDeclaration  = regexp.MustCompile(`(?i)<!(?:DOCTYPE|ENTITY)`)
	svgStartOfImage = regexp.MustCompile(`(?s)^\s*(?:<\?xml[^>]*>\s*)?(?:<!--.*?-->\s*)*<svg[\s>]`)
)

// keepSafeImages removes every entry of "images" that is not a self-contained SVG: one with a document type or entity declaration, or a reference to anything but
// a part of itself ("#id") or an embedded image ("data:image/...").
func keepSafeImages(root map[string]any) {
	images, ok := root["images"].(map[string]any)
	if !ok {
		delete(root, "images")
		return
	}
	for key, value := range images {
		if svg, isString := value.(string); !isString || !isSelfContainedSVG(svg) {
			delete(images, key)
		}
	}
}

func isSelfContainedSVG(svg string) bool {
	if !svgStartOfImage.MatchString(svg) || svgDeclaration.MatchString(svg) {
		return false
	}
	for _, match := range svgReference.FindAllStringSubmatch(svg, -1) {
		target := strings.TrimSpace(match[1] + match[2])
		if !strings.HasPrefix(target, "#") && !strings.HasPrefix(strings.ToLower(target), "data:image/") {
			return false
		}
	}
	return true
}

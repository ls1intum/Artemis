package main

import (
	"encoding/json"
	"os"
	"strings"
	"testing"
)

// clean decodes, sanitizes and encodes a request like the server does.
func clean(t *testing.T, body []byte, covers func(rune) bool) ([]byte, int) {
	t.Helper()
	root, err := decodeRequest(body)
	if err != nil {
		t.Fatal(err)
	}
	replaced := sanitize(root, covers)
	out, err := encodeRequest(root)
	if err != nil {
		t.Fatal(err)
	}
	return out, replaced
}

func latinOnly(r rune) bool { return r >= 0x20 && r < 0x250 }

func TestReplacesWhatNoFontCanDisplayAndCountsIt(t *testing.T) {
	body := []byte(`{"a":"caf\u00e9 \u65e5\u672c","n":[1.50,{"k":"x\u0000y"}],"price":10.0}`)

	out, replaced := clean(t, body, latinOnly)

	if replaced != 3 {
		t.Errorf("replaced %d, want 3 (two letters and a NUL)", replaced)
	}
	var tree map[string]any
	if err := json.Unmarshal(out, &tree); err != nil {
		t.Fatal(err)
	}
	if tree["a"] != "café \uFFFD\uFFFD" {
		t.Errorf("text %q", tree["a"])
	}
	if int(tree["replacedGlyphs"].(float64)) != 3 {
		t.Errorf("replacedGlyphs %v", tree["replacedGlyphs"])
	}
	if !strings.Contains(string(out), "1.50") || !strings.Contains(string(out), "10.0") {
		t.Errorf("numbers were rewritten: %s", out)
	}
}

func TestNormalisesLineBreaksAndKeepsTabsAndFormatCharacters(t *testing.T) {
	body := []byte(`{"a":"one\r\ntwo\rthree\tfour\u200bfive"}`)

	out, replaced := clean(t, body, func(r rune) bool { return r < 0x250 || r == '\u200b' })

	if replaced != 0 {
		t.Fatalf("replaced %d", replaced)
	}
	var tree map[string]any
	_ = json.Unmarshal(out, &tree)
	if tree["a"] != "one\ntwo\nthree\tfour\u200bfive" {
		t.Errorf("text %q", tree["a"])
	}
}

func TestDoesNotEscapeHTMLCharacters(t *testing.T) {
	out, _ := clean(t, []byte(`{"a":"<b> & </b>"}`), latinOnly)

	if !strings.Contains(string(out), "<b> & </b>") {
		t.Errorf("%s", out)
	}
}

func TestBundledFontsCoverTheScriptsOfTheExams(t *testing.T) {
	fonts := os.Getenv("FONT_PATH")
	if !isDir(fonts) {
		t.Skip("FONT_PATH is not set")
	}
	c, err := loadCoverage(fonts)
	if err != nil {
		t.Fatal(err)
	}

	for name, text := range map[string]string{
		"Latin with umlauts": "Zoë Müller-Åström ß ñ ç", "Greek": "Γειά σου", "Cyrillic": "Привет, мир", "Japanese": "こんにちは 世界", "Chinese": "你好，世界",
		"Typography": "« » – — … · ≤ ≥ ≠ → ← €", "Replacement": "\uFFFD",
	} {
		for _, r := range text {
			if !c.covers(r) {
				t.Errorf("%s: no font covers %q (U+%04X)", name, r, r)
			}
		}
	}
	for name, r := range map[string]rune{"emoji": '\U0001F600', "control": '\u0001', "NUL": 0} {
		if c.covers(r) {
			t.Errorf("%s (U+%04X) is covered, but nothing is expected to print it", name, r)
		}
	}
}

func TestAVisibleFormatCharacterNeedsAGlyph(t *testing.T) {
	c := &coverage{cache: map[rune]bool{}}
	for _, r := range []rune{0x0600, 0x06DD, 0x070F, 0x08E2, 0x110BD, 0x13430} {
		if c.covers(r) {
			t.Errorf("%U would be printed without a glyph", r)
		}
	}
	for _, r := range []rune{0x200B, 0x200D, 0x2060, 0xFE0F} {
		if !c.covers(r) {
			t.Errorf("%U prints nothing and must not be replaced", r)
		}
	}
}

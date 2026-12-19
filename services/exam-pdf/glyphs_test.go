package main

import (
	"encoding/json"
	"os"
	"strings"
	"testing"
)

func latinOnly(r rune) bool { return r >= 0x20 && r < 0x250 }

func TestReplacesWhatNoFontCanDisplayAndCountsIt(t *testing.T) {
	body := []byte(`{"a":"caf\u00e9 \u65e5\u672c","n":[1.50,{"k":"x\u0000y"}],"price":10.0}`)

	out, replaced, err := sanitize(body, latinOnly)

	if err != nil {
		t.Fatal(err)
	}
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

	out, replaced, err := sanitize(body, func(r rune) bool { return r < 0x250 || r == '\u200b' })

	if err != nil || replaced != 0 {
		t.Fatalf("err %v replaced %d", err, replaced)
	}
	var tree map[string]any
	_ = json.Unmarshal(out, &tree)
	if tree["a"] != "one\ntwo\nthree\tfour\u200bfive" {
		t.Errorf("text %q", tree["a"])
	}
}

func TestDoesNotEscapeHTMLCharacters(t *testing.T) {
	out, _, err := sanitize([]byte(`{"a":"<b> & </b>"}`), latinOnly)

	if err != nil || !strings.Contains(string(out), "<b> & </b>") {
		t.Errorf("%v %s", err, out)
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

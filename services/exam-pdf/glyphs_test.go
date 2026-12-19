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

func TestKeepsOnlySelfContainedImages(t *testing.T) {
	const plain = `<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10"/></svg>`
	for name, tc := range map[string]struct {
		svg  string
		keep bool
	}{
		"plain":                {plain, true},
		"with xml declaration": {"<?xml version=\"1.0\"?>\n" + plain, true},
		"internal reference":   {`<svg xmlns="http://www.w3.org/2000/svg"><use href="#a"/></svg>`, true},
		"embedded image":       {`<svg xmlns="http://www.w3.org/2000/svg"><image href="data:image/png;base64,AAAA"/></svg>`, true},
		"relative file":        {`<svg xmlns="http://www.w3.org/2000/svg"><image href="data.json"/></svg>`, false},
		"parent directory":     {`<svg xmlns="http://www.w3.org/2000/svg"><image xlink:href='../x.png'/></svg>`, false},
		"absolute path":        {`<svg xmlns="http://www.w3.org/2000/svg"><image href="/etc/passwd"/></svg>`, false},
		"remote":               {`<svg xmlns="http://www.w3.org/2000/svg"><image href="https://example.org/a.png"/></svg>`, false},
		"entity":               {"<!DOCTYPE svg [<!ENTITY a SYSTEM \"file:///etc/passwd\">]>" + plain, false},
		"not an svg":           {"<html></html>", false},
		"empty":                {"", false},
	} {
		t.Run(name, func(t *testing.T) {
			body, _ := json.Marshal(map[string]any{"images": map[string]any{"e1.diagram": tc.svg}, "document": map[string]any{}})

			out, _, err := sanitize(body, func(rune) bool { return true })
			if err != nil {
				t.Fatal(err)
			}
			var got struct {
				Images map[string]string `json:"images"`
			}
			if err := json.Unmarshal(out, &got); err != nil {
				t.Fatal(err)
			}
			if _, kept := got.Images["e1.diagram"]; kept != tc.keep {
				t.Errorf("kept = %v, want %v", kept, tc.keep)
			}
		})
	}
}

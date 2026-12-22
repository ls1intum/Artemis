package main

import (
	"bytes"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"hash/crc32"
	"image"
	"image/color"
	"image/gif"
	"image/jpeg"
	"image/png"
	"net/http"
	"strings"
	"testing"
)

func picture() image.Image {
	canvas := image.NewPaletted(image.Rect(0, 0, 40, 30), color.Palette{color.White, color.RGBA{200, 30, 30, 255}})
	for x := range 20 {
		canvas.SetColorIndex(x, 10, 1)
	}
	return canvas
}

func encoded(t *testing.T, mime string, encode func(*bytes.Buffer) error) string {
	t.Helper()
	var out bytes.Buffer
	if err := encode(&out); err != nil {
		t.Fatal(err)
	}
	return "data:image/" + mime + ";base64," + base64.StdEncoding.EncodeToString(out.Bytes())
}

func pngPicture(t *testing.T) string {
	return encoded(t, "png", func(out *bytes.Buffer) error { return png.Encode(out, picture()) })
}

// hugePNG is a few bytes that declare a picture of 60,000 x 60,000 pixels.
func hugePNG() string {
	header := make([]byte, 17)
	copy(header, "IHDR")
	binary.BigEndian.PutUint32(header[4:], 60_000)
	binary.BigEndian.PutUint32(header[8:], 60_000)
	header[12] = 8
	out := append([]byte("\x89PNG\r\n\x1a\n\x00\x00\x00\x0d"), header...)
	out = binary.BigEndian.AppendUint32(out, crc32.ChecksumIEEE(header))
	return "data:image/png;base64," + base64.StdEncoding.EncodeToString(out)
}

func TestWritesUploadedPicturesAsFilesOfTheirRealFormat(t *testing.T) {
	webp := append([]byte("RIFF\x1a\x00\x00\x00WEBPVP8X\x0a\x00\x00\x00"), 0, 0, 0, 0, 99, 0, 0, 49, 0, 0)
	for name, c := range map[string]struct {
		value     string
		extension string
	}{
		"png":                      {pngPicture(t), ".png"},
		"jpeg":                     {encoded(t, "jpeg", func(out *bytes.Buffer) error { return jpeg.Encode(out, picture(), nil) }), ".jpg"},
		"gif":                      {encoded(t, "gif", func(out *bytes.Buffer) error { return gif.Encode(out, picture(), nil) }), ".gif"},
		"webp":                     {"data:image/webp;base64," + base64.StdEncoding.EncodeToString(webp), ".webp"},
		"png that says it is jpeg": {strings.Replace(pngPicture(t), "image/png", "image/jpeg", 1), ".png"},
		"not a picture":            {"data:image/png;base64," + base64.StdEncoding.EncodeToString([]byte("hello")), ""},
		"not base64":               {"data:image/png;base64,***", ""},
		"declares too many pixels": {hugePNG(), ""},
		"a path":                   {"/etc/passwd", ""},
		"an address":               {"https://example.org/a.png", ""},
		"a file address":           {"file:///etc/passwd", ""},
	} {
		t.Run(name, func(t *testing.T) {
			root := map[string]any{"images": map[string]any{"t0": c.value}}

			files := takeImages(root)

			entry, kept := root["images"].(map[string]any)["t0"]
			if kept != (c.extension != "") || len(files) != map[bool]int{true: 1, false: 0}[kept] {
				t.Fatalf("kept %v with %d files", kept, len(files))
			}
			if kept && entry.(map[string]any)["file"] != "image-0"+c.extension {
				t.Errorf("entry %v", entry)
			}
		})
	}
}

func TestTheRequestChoosesNoFileName(t *testing.T) {
	root := map[string]any{"images": map[string]any{"../../etc/passwd": pngPicture(t), "t1": map[string]any{"file": "/etc/passwd"}, "t2": 7}}

	files := takeImages(root)

	if len(files) != 1 || files["image-0.png"] == nil {
		t.Errorf("files %v", files)
	}
	if images := root["images"].(map[string]any); len(images) != 1 {
		t.Errorf("an entry that is not text was kept: %v", images)
	}
}

func TestKeepsNoReferenceOutOfADrawing(t *testing.T) {
	const plain = `<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10"/></svg>`
	svg := func(body string) string { return `<svg xmlns="http://www.w3.org/2000/svg">` + body + `</svg>` }
	for name, c := range map[string]struct{ in, out string }{
		"plain":              {plain, plain},
		"with declarations":  {"<?xml version=\"1.0\"?><?plantuml 1.2026.1?>\n" + plain, "<?xml version=\"1.0\"?><?plantuml 1.2026.1?>\n" + plain},
		"internal reference": {svg(`<use href="#a"/>`), svg(`<use href="#a"/>`)},
		"embedded image":     {svg(`<image href="data:image/png;base64,AAAA"/>`), svg(`<image href="data:image/png;base64,AAAA"/>`)},
		"relative file":      {svg(`<image href="data.json"/>`), svg(`<image href="#"/>`)},
		"parent directory":   {svg(`<image xlink:href='../x.png'/>`), svg(`<image xlink:href="#"/>`)},
		"absolute path":      {svg(`<image href = "/etc/passwd"/>`), svg(`<image href = "#"/>`)},
		"link of a diagram":  {svg(`<a href="https://example.org"><text>x</text></a>`), svg(`<a href="#"><text>x</text></a>`)},
		"entity":             {"<!DOCTYPE svg [<!ENTITY a SYSTEM \"file:///etc/passwd\">]>" + plain, ""},
		"not an svg":         {"<html></html>", ""},
		"empty":              {"", ""},
	} {
		t.Run(name, func(t *testing.T) {
			if out, _ := selfContainedSVG(c.in); out != c.out {
				t.Errorf("got %s", out)
			}
		})
	}
}

// A damaged file whose header is fine is noticed only by the compiler. The document is printed without its pictures then.
func TestADamagedPictureDoesNotStopTheDocument(t *testing.T) {
	s := testServer(t)
	var request map[string]any
	if err := json.Unmarshal(golden(t), &request); err != nil {
		t.Fatal(err)
	}
	valid := pngPicture(t)
	raw, _ := base64.StdEncoding.DecodeString(valid[len("data:image/png;base64,"):])
	images := request["images"].(map[string]any)
	for key := range images {
		images[key] = "data:image/png;base64," + base64.StdEncoding.EncodeToString(raw[:len(raw)*2/3])
	}
	body, _ := json.Marshal(request)

	response := post(s, "application/json", body)

	if response.Code != http.StatusOK {
		t.Fatalf("status %d: %s", response.Code, response.Body.String())
	}
}

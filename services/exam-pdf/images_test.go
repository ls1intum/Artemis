package main

import (
	"bytes"
	"encoding/base64"
	"encoding/binary"
	"hash/crc32"
	"image"
	"image/color"
	"image/gif"
	"image/jpeg"
	"image/png"
	"slices"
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

func decoded(value string) []byte {
	content, _ := base64.StdEncoding.DecodeString(value[strings.Index(value, ",")+1:])
	return content
}

func asData(content []byte) string {
	return "data:image/png;base64," + base64.StdEncoding.EncodeToString(content)
}

func chunk(kind string, data ...byte) []byte {
	out := binary.LittleEndian.AppendUint32([]byte(kind), uint32(len(data)))
	return append(append(out, data...), make([]byte, len(data)%2)...)
}

func webp(chunks ...[]byte) string {
	body := append([]byte("WEBP"), slices.Concat(chunks...)...)
	return asData(append(binary.LittleEndian.AppendUint32([]byte("RIFF"), uint32(len(body))), body...))
}

func TestWritesUploadedPicturesAsFilesOfTheirRealFormat(t *testing.T) {
	// A single red pixel, encoded with cwebp -lossless.
	canvas := chunk("VP8X", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
	frame := chunk("VP8L", 0x2f, 0, 0, 0, 0, 7, 0x10, 0xfd, 0x8f, 0xfe, 7, 0x22, 0xa2, 0xff, 1)
	hugeFrame := chunk("VP8L", 0x2f, 0xff, 0xff, 0xff, 0x0f)
	jpegBytes := decoded(encoded(t, "jpeg", func(out *bytes.Buffer) error { return jpeg.Encode(out, picture(), nil) }))
	sof := bytes.Index(jpegBytes, []byte{0xff, 0xc0})
	secondFrame := append([]byte{}, jpegBytes[sof:sof+2+int(binary.BigEndian.Uint16(jpegBytes[sof+2:]))]...)
	binary.BigEndian.PutUint16(secondFrame[5:], 60_000)
	binary.BigEndian.PutUint16(secondFrame[7:], 60_000)
	gifBytes := decoded(encoded(t, "gif", func(out *bytes.Buffer) error { return gif.Encode(out, picture(), nil) }))
	largeFrame := append([]byte{}, gifBytes...)
	descriptor := bytes.Index(largeFrame, []byte{0x2c, 0, 0, 0, 0, 40, 0, 30, 0})
	binary.LittleEndian.PutUint16(largeFrame[descriptor+5:], 60_000)
	binary.LittleEndian.PutUint16(largeFrame[descriptor+7:], 60_000)
	pngBytes := decoded(pngPicture(t))
	secondHeader := slices.Concat(pngBytes[:33], decoded(hugePNG())[8:], pngBytes[33:])
	for name, c := range map[string]struct {
		value     string
		extension string
	}{
		"png":                      {pngPicture(t), ".png"},
		"jpeg":                     {encoded(t, "jpeg", func(out *bytes.Buffer) error { return jpeg.Encode(out, picture(), nil) }), ".jpg"},
		"gif":                      {encoded(t, "gif", func(out *bytes.Buffer) error { return gif.Encode(out, picture(), nil) }), ".png"},
		"webp":                     {webp(canvas, frame), ".webp"},
		"webp without a canvas":    {webp(frame), ".webp"},
		"webp without pixel data":  {webp(chunk("VP8L", 0x2f, 0, 0, 0, 0)), ""},
		"truncated png":            {asData(pngBytes[:len(pngBytes)*2/3]), ""},
		"truncated jpeg":           {asData(jpegBytes[:len(jpegBytes)-10]), ""},
		"webp with a larger frame": {webp(canvas, hugeFrame), ""},
		"webp with two frames":     {webp(canvas, frame, hugeFrame), ""},
		"webp without a frame":     {webp(canvas), ""},
		"animated webp":            {webp(canvas, chunk("ANIM", 0, 0, 0, 0, 0, 0), frame), ""},
		"webp that is cut off":     {webp(canvas, frame[:10]), ""},
		"jpeg with two frames":     {asData(slices.Concat(jpegBytes[:sof], secondFrame, jpegBytes[sof:])), ""},
		"jpeg with a late frame":   {asData(slices.Concat(jpegBytes[:len(jpegBytes)-2], secondFrame, jpegBytes[len(jpegBytes)-2:])), ""},
		"gif with a larger frame":  {asData(largeFrame), ""},
		"png with two headers":     {asData(secondHeader), ""},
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
		"embedded image":     {svg(`<image href="` + pngPicture(t) + `"/>`), svg(`<image href="` + pngPicture(t) + `"/>`)},
		"damaged image":      {svg(`<image href="data:image/png;base64,AAAA"/>`), svg(`<image href="#"/>`)},
		"huge image":         {svg(`<image href="` + hugePNG() + `"/>`), svg(`<image href="#"/>`)},
		"embedded drawing":   {svg(`<image href="data:image/svg+xml;base64,PHN2Zy8+"/>`), svg(`<image href="#"/>`)},
		"relative file":      {svg(`<image href="data.json"/>`), svg(`<image href="#"/>`)},
		"parent directory":   {svg(`<image xlink:href='../x.png'/>`), svg(`<image xlink:href="#"/>`)},
		"absolute path":      {svg(`<image href = "/etc/passwd"/>`), svg(`<image href = "#"/>`)},
		"link of a diagram":  {svg(`<a href="https://example.org"><text>x</text></a>`), svg(`<a href="#"><text>x</text></a>`)},
		"entity":             {"<!DOCTYPE svg [<!ENTITY a SYSTEM \"file:///etc/passwd\">]>" + plain, ""},
		"trailing comment":   {plain + "<!-- end -->", plain + "<!-- end -->"},
		"two drawings":       {plain + plain, ""},
		"truncated drawing":  {strings.TrimSuffix(plain, "</svg>"), ""},
		"not an svg":         {"<html></html>", ""},
		"empty":              {"", ""},
	} {
		t.Run(name, func(t *testing.T) {
			if out, _ := selfContainedSVG(c.in, func(size int) bool { return size <= maxPixelsPerImage }); out != c.out {
				t.Errorf("got %s", out)
			}
		})
	}
}

// A GIF is decoded by the service itself, so the budget has to refuse it before that: a small file can declare the largest picture, and a request holds many files.
func TestAGIFIsNotDecodedWithoutBudget(t *testing.T) {
	value := encoded(t, "gif", func(out *bytes.Buffer) error { return gif.Encode(out, picture(), nil) })
	asked := 0

	content, extension := rasterImage(value, func(size int) bool { asked = size; return false })

	if asked != 40*30 || content != nil || extension != "" {
		t.Errorf("asked for %d pixels, got %d bytes of type %q", asked, len(content), extension)
	}
}

// The pictures in the drawings of a request share the budget of the request, or a hundred drawings could each hold the largest picture.
func TestPicturesInsideOfDrawingsCount(t *testing.T) {
	large := encoded(t, "png", func(out *bytes.Buffer) error {
		return png.Encode(out, image.NewPaletted(image.Rect(0, 0, 5_000, 5_000), color.Palette{color.White}))
	})
	images := map[string]any{}
	for _, key := range []string{"a", "b", "c"} {
		images[key] = `<svg xmlns="http://www.w3.org/2000/svg"><image href="` + large + `"/></svg>`
	}

	takeImages(map[string]any{"images": images})

	for key, embedded := range map[string]bool{"a": true, "b": true, "c": false} {
		if strings.Contains(images[key].(string), "base64") != embedded {
			t.Errorf("the picture in drawing %s is embedded: %v", key, !embedded)
		}
	}
}

// A PNG with an intact header but incomplete pixels must not cost the student the diagram in a different exercise.
func TestADamagedPictureKeepsTheOtherDiagrams(t *testing.T) {
	file := renderRequest(t, func(request map[string]any) {
		images := request["images"].(map[string]any)
		raw := decoded(pngPicture(t))
		images["t0"] = asData(raw[:len(raw)*2/3])
		// This label exists only in the SVG, so alternative text cannot satisfy the assertion.
		images["t1"] = strings.ReplaceAll(images["t1"].(string), "borrows", "keptSVG")
	})
	text := outputOf(t, "pdftotext", "-layout", file, "-")
	if !strings.Contains(text, "[Image: A small pattern]") {
		t.Error("the missing PNG has no alternative text")
	}
	if !strings.Contains(text, "keptSVG") {
		t.Error("the unrelated PlantUML diagram is missing")
	}
}

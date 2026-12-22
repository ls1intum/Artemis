package main

import (
	"bytes"
	"encoding/base64"
	"encoding/binary"
	"image"
	_ "image/gif"
	_ "image/jpeg"
	_ "image/png"
	"regexp"
	"slices"
	"strconv"
	"strings"
)

// The pictures of a request are SVG documents that Artemis drew, and files that were uploaded to Artemis, as data: addresses. A file is untrusted: its format is read from its
// bytes, and its pixels are counted before the compiler decodes them, because a small file can declare a picture that does not fit into the memory.
const (
	maxPixelsPerImage   = 25_000_000
	maxPixelsPerRequest = 60_000_000
)

var (
	svgReference    = regexp.MustCompile(`(?is)(\bhref\s*=\s*)(?:"([^"]*)"|'([^']*)')`)
	svgDeclaration  = regexp.MustCompile(`(?i)<!(?:DOCTYPE|ENTITY)`)
	svgStartOfImage = regexp.MustCompile(`(?s)^\s*(?:<\?.*?\?>\s*|<!--.*?-->\s*)*<svg[\s>]`)
	dataURL         = regexp.MustCompile(`^data:image/[a-z+.-]{1,20};base64,`)
)

// takeImages replaces every entry of "images" by what the template can print, and drops the rest: an SVG stays a string, and a file becomes {"file": name}.
// The returned files belong next to the template.
func takeImages(root map[string]any) map[string][]byte {
	images, ok := root["images"].(map[string]any)
	if !ok {
		delete(root, "images")
		return nil
	}
	files := map[string][]byte{}
	pixels := 0
	keys := make([]string, 0, len(images))
	for key := range images {
		keys = append(keys, key)
	}
	// the order decides which pictures are dropped at the limit, so it has to be the same every time
	slices.Sort(keys)
	for _, key := range keys {
		value, _ := images[key].(string)
		if svg, isSVG := selfContainedSVG(value); isSVG {
			images[key] = svg
			continue
		}
		content, extension, size := rasterImage(value)
		if extension == "" || size > maxPixelsPerImage || pixels+size > maxPixelsPerRequest {
			delete(images, key)
			continue
		}
		pixels += size
		name := "image-" + strconv.Itoa(len(files)) + "." + extension
		files[name] = content
		images[key] = map[string]any{"file": name}
	}
	return files
}

// selfContainedSVG returns the drawing without references to anything but a part of itself ("#id") or an embedded picture ("data:image/..."), for example the links of a
// diagram. Typst refuses paths outside of its root and the container has no network, but a drawing has no reason to try. A document type or an entity is refused.
func selfContainedSVG(svg string) (string, bool) {
	if !svgStartOfImage.MatchString(svg) || svgDeclaration.MatchString(svg) {
		return "", false
	}
	return svgReference.ReplaceAllStringFunc(svg, func(reference string) string {
		match := svgReference.FindStringSubmatch(reference)
		target := strings.TrimSpace(match[2] + match[3])
		if strings.HasPrefix(target, "#") || strings.HasPrefix(strings.ToLower(target), "data:image/") {
			return reference
		}
		return match[1] + `"#"`
	}), true
}

// rasterImage decodes a data: address and returns the bytes, the extension of the real format and the number of pixels, or no extension if it is not a supported picture.
func rasterImage(value string) ([]byte, string, int) {
	prefix := dataURL.FindString(value)
	if prefix == "" {
		return nil, "", 0
	}
	content, err := base64.StdEncoding.DecodeString(value[len(prefix):])
	if err != nil {
		return nil, "", 0
	}
	width, height, extension := 0, 0, ""
	if w, h, ok := webpSize(content); ok {
		width, height, extension = w, h, "webp"
	} else if config, format, err := image.DecodeConfig(bytes.NewReader(content)); err == nil {
		width, height, extension = config.Width, config.Height, map[string]string{"png": "png", "jpeg": "jpg", "gif": "gif"}[format]
	}
	if width <= 0 || height <= 0 || width > maxPixelsPerImage || height > maxPixelsPerImage {
		return nil, "", 0
	}
	return content, extension, width * height
}

// webpSize reads the size from the first chunk of a WebP file. The standard library has no decoder for the format.
func webpSize(content []byte) (width, height int, ok bool) {
	if len(content) < 30 || string(content[:4]) != "RIFF" || string(content[8:12]) != "WEBP" {
		return 0, 0, false
	}
	data := content[20:]
	switch string(content[12:16]) {
	case "VP8X":
		return 1 + int(uint32(data[4])|uint32(data[5])<<8|uint32(data[6])<<16), 1 + int(uint32(data[7])|uint32(data[8])<<8|uint32(data[9])<<16), true
	case "VP8L":
		bits := binary.LittleEndian.Uint32(data[1:5])
		return 1 + int(bits&0x3fff), 1 + int(bits>>14&0x3fff), data[0] == 0x2f
	case "VP8 ":
		return int(binary.LittleEndian.Uint16(data[6:8]) & 0x3fff), int(binary.LittleEndian.Uint16(data[8:10]) & 0x3fff), true
	}
	return 0, 0, false
}

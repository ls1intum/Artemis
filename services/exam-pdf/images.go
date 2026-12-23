package main

import (
	"bytes"
	"encoding/base64"
	"encoding/binary"
	"encoding/xml"
	"image"
	"image/gif"
	_ "image/jpeg"
	"image/png"
	"io"
	"regexp"
	"slices"
	"strconv"
	"strings"

	_ "golang.org/x/image/webp"
)

// The pictures of a request are SVG documents that Artemis drew, and files that were uploaded to Artemis, as data: addresses. A file is untrusted: its format is read from its
// bytes, and its pixels are counted before the compiler decodes them, because a small file can declare a picture that does not fit into the memory. What counts is the frame
// that a decoder allocates, not the size that the container declares: a file that names more than one size is refused.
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
	// accept counts the pixels of a picture, and refuses one that does not fit. It is asked before a picture is decoded here or by the compiler.
	accept := func(size int) bool {
		if size > maxPixelsPerImage || pixels+size > maxPixelsPerRequest {
			return false
		}
		pixels += size
		return true
	}
	keys := make([]string, 0, len(images))
	for key := range images {
		keys = append(keys, key)
	}
	// the order decides which pictures are dropped at the limit, so it has to be the same every time
	slices.Sort(keys)
	for _, key := range keys {
		value, _ := images[key].(string)
		if svg, isSVG := selfContainedSVG(value, accept); isSVG {
			images[key] = svg
			continue
		}
		content, extension := rasterImage(value, accept)
		if extension == "" {
			delete(images, key)
			continue
		}
		name := "image-" + strconv.Itoa(len(files)) + "." + extension
		files[name] = content
		images[key] = map[string]any{"file": name}
	}
	return files
}

// selfContainedSVG returns the drawing without references to anything but a part of itself ("#id") or an embedded picture that is accepted, for example without the links of a
// diagram. An embedded drawing is refused, because its own references would not be seen here. Typst refuses paths outside of its root and the container has no network, but a drawing has no reason to try. A document type or an entity is refused.
func selfContainedSVG(svg string, accept func(size int) bool) (string, bool) {
	if !svgStartOfImage.MatchString(svg) || svgDeclaration.MatchString(svg) || !completeDrawing(svg) {
		return "", false
	}
	return svgReference.ReplaceAllStringFunc(svg, func(reference string) string {
		match := svgReference.FindStringSubmatch(reference)
		target := strings.TrimSpace(match[2] + match[3])
		if strings.HasPrefix(target, "#") {
			return reference
		}
		if content, extension := rasterImage(target, accept); extension != "" {
			return match[1] + `"data:image/` + strings.Replace(extension, "jpg", "jpeg", 1) + ";base64," + base64.StdEncoding.EncodeToString(content) + `"`
		}
		return match[1] + `"#"`
	}), true
}

// completeDrawing checks for one complete root element. Comments and processing instructions can surround the drawing.
func completeDrawing(svg string) bool {
	decoder := xml.NewDecoder(strings.NewReader(svg))
	found := false
	for {
		token, err := decoder.Token()
		if err != nil {
			return err == io.EOF && found
		}
		switch element := token.(type) {
		case xml.StartElement:
			if found || element.Name.Local != "svg" || decoder.Skip() != nil {
				return false
			}
			found = true
		case xml.CharData:
			if len(bytes.TrimSpace(element)) != 0 {
				return false
			}
		}
	}
}

// rasterImage decodes a data: address and returns the bytes and the extension of the real format, or no extension if it is not a supported picture or not accepted.
func rasterImage(value string, accept func(size int) bool) ([]byte, string) {
	prefix := dataURL.FindString(value)
	if prefix == "" {
		return nil, ""
	}
	content, err := base64.StdEncoding.DecodeString(value[len(prefix):])
	if err != nil {
		return nil, ""
	}
	width, height, extension := 0, 0, ""
	if string(content[:min(4, len(content))]) == "RIFF" {
		width, height = webpSize(content)
		extension = "webp"
	} else if config, format, err := image.DecodeConfig(bytes.NewReader(content)); err == nil && config.Width <= maxPixelsPerImage && config.Height <= maxPixelsPerImage {
		width, height = config.Width, config.Height
		switch {
		case format == "png" && pngHeaders(content) == 1:
			extension = "png"
		case format == "jpeg" && jpegFrames(content) == 1:
			extension = "jpg"
		case format == "gif":
			extension = "gif"
		}
	}
	if extension == "" || width <= 0 || height <= 0 || width > maxPixelsPerImage || height > maxPixelsPerImage || !accept(width*height) {
		return nil, ""
	}
	if extension == "gif" {
		if content = firstFrameAsPNG(content); content == nil {
			return nil, ""
		}
		extension = "png"
	} else if _, _, err := image.Decode(bytes.NewReader(content)); err != nil {
		// A valid header does not guarantee that the pixel data can be decoded. Discard only this picture.
		return nil, ""
	}
	return content, extension
}

// firstFrameAsPNG replaces a GIF, whose frames have sizes of their own. The decoder of the standard library refuses a frame that is larger than the declared picture.
func firstFrameAsPNG(content []byte) []byte {
	frame, err := gif.Decode(bytes.NewReader(content))
	if err != nil {
		return nil
	}
	var out bytes.Buffer
	if png.Encode(&out, frame) != nil {
		return nil
	}
	return out.Bytes()
}

// pngHeaders counts the chunks that declare a size.
func pngHeaders(content []byte) int {
	count := 0
	for rest := content[8:]; len(rest) >= 12; {
		if string(rest[4:8]) == "IHDR" {
			count++
		}
		length := int(binary.BigEndian.Uint32(rest))
		if length > len(rest)-12 {
			break
		}
		rest = rest[12+length:]
	}
	return count
}

// jpegFrames counts the segments that declare a size (SOF0 to SOF15 without DHT, JPG and DAC, which share the range).
func jpegFrames(content []byte) int {
	count := 0
	for i := 2; i+4 <= len(content); {
		marker := content[i+1]
		switch {
		case content[i] != 0xff:
			i++ // compressed data after the start of a scan
			continue
		case marker == 0xff:
			i++ // a fill byte
			continue
		case marker == 0 || marker == 1 || marker >= 0xd0 && marker <= 0xd9:
			i += 2 // an escaped byte, or a marker without content
			continue
		case marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc:
			count++
		}
		i += 2 + int(binary.BigEndian.Uint16(content[i+2:]))
	}
	return count
}

// webpSize reads the size of the frame of a WebP file, or nothing if the file is animated or its frame does not have the size that the file declares. The standard library has
// no decoder for the format.
func webpSize(content []byte) (width, height int) {
	if len(content) < 20 || int(binary.LittleEndian.Uint32(content[4:8])) != len(content)-8 || string(content[8:12]) != "WEBP" {
		return 0, 0
	}
	canvasWidth, canvasHeight, frames := 0, 0, 0
	for rest := content[12:]; len(rest) >= 8; {
		length := int(binary.LittleEndian.Uint32(rest[4:]))
		data := rest[8:]
		if length > len(data) {
			return 0, 0
		}
		data = data[:length]
		switch kind := string(rest[:4]); {
		case kind == "VP8X" && length == 10 && canvasWidth == 0:
			canvasWidth = 1 + int(uint32(data[4])|uint32(data[5])<<8|uint32(data[6])<<16)
			canvasHeight = 1 + int(uint32(data[7])|uint32(data[8])<<8|uint32(data[9])<<16)
		case kind == "VP8L" && length >= 5 && data[0] == 0x2f:
			bits := binary.LittleEndian.Uint32(data[1:])
			width, height = 1+int(bits&0x3fff), 1+int(bits>>14&0x3fff)
			frames++
		case kind == "VP8 " && length >= 10:
			width, height = int(binary.LittleEndian.Uint16(data[6:])&0x3fff), int(binary.LittleEndian.Uint16(data[8:])&0x3fff)
			frames++
		case kind == "VP8X" || kind == "VP8L" || kind == "VP8 " || kind == "ANIM" || kind == "ANMF":
			return 0, 0
		}
		rest = rest[min(8+length+length%2, len(rest)):]
	}
	if frames != 1 || canvasWidth != 0 && (canvasWidth != width || canvasHeight != height) {
		return 0, 0
	}
	return width, height
}

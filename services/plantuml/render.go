package main

import (
	"bytes"
	"context"
	"embed"
	"encoding/json"
	"encoding/xml"
	"errors"
	"image/png"
	"io/fs"
	"net/http"
	"regexp"
	"slices"
	"strconv"
	"strings"

	"github.com/ekalinin/gopuml"
)

//go:embed themes/puml-theme-artemislight.puml
var lightTheme string

//go:embed themes/puml-theme-artemisdark.puml
var darkTheme string

//go:embed themes/puml-theme-plain.puml themes/puml-theme-blueprint.puml
var compatibilityThemeFiles embed.FS

// compatibilityThemes holds Artemis replacements for the PlantUML themes plain and blueprint. gopuml does not bundle them, as
// their licenses could not be verified, and looks a theme it does not bundle up as puml-theme-<name>.puml in Options.FS.
// With a file system set, gopuml reads includes, sprites and style sheets from it alone and never from the host, so it holds
// nothing else.
var compatibilityThemes = func() fs.FS {
	themes, err := fs.Sub(compatibilityThemeFiles, "themes")
	if err != nil {
		panic(err)
	}
	return themes
}()

var explicitTheme = regexp.MustCompile(`(?im)^[\t ]*!theme\b`)
var startUML = regexp.MustCompile(`(?im)^[\t ]*@startuml\b`)

const missingDiagram = "No complete diagram found"

// gopuml can draw syntax errors only for sources that produced a block.
const missingBlockDiagnostic = `@startuml
note as Diagnostic
Syntax Error: ` + missingDiagram + `
Use matching @startuml and @enduml delimiters.
end note
@enduml`

type validation struct {
	Valid   bool   `json:"valid"`
	Line    int    `json:"line,omitempty"`
	Message string `json:"message,omitempty"`
}

func validate(blocks []*gopuml.Block) validation {
	if len(blocks) == 0 {
		return validation{Line: 1, Message: missingDiagram}
	}
	for _, block := range blocks {
		if err := block.Err; err != nil {
			if syntax, ok := errors.AsType[*gopuml.SyntaxError](err); ok {
				return validation{Line: syntax.Line, Message: syntax.Message}
			}
			if unsupported, ok := errors.AsType[*gopuml.UnsupportedError](err); ok {
				return validation{Line: unsupported.Line, Message: unsupported.Message}
			}
			return validation{Line: 1, Message: err.Error()}
		}
	}
	return validation{Valid: true}
}

func render(req job) response {
	ctx := context.Background()
	opts := gopuml.Options{SecurityProfile: "SANDBOX", NoMetadata: true, DotTimeout: renderTimeout, FS: compatibilityThemes}
	if req.Path != "/validate" && startUML.MatchString(req.Source) && !explicitTheme.MatchString(req.Source) {
		theme := lightTheme
		if req.Dark {
			theme = darkTheme
		}
		opts.Config = strings.Split(strings.TrimSpace(theme), "\n")
	}
	blocks, err := gopuml.Inspect(ctx, req.Source, &opts)
	if err != nil {
		return message(http.StatusUnprocessableEntity, "Cannot inspect this diagram")
	}
	// The handler checks the submitted text. Check what the preprocessor made of it too, before an inline image is decoded.
	if req.Public && slices.ContainsFunc(blocks, func(block *gopuml.Block) bool {
		source := strings.Join(block.Source(), "\n")
		return imageDataURL.MatchString(source) || spriteDefinition.MatchString(source)
	}) {
		return message(http.StatusBadRequest, publicImageMessage)
	}
	if req.Path == "/validate" {
		data, _ := json.Marshal(validate(blocks))
		return response{http.StatusOK, "application/json", data}
	}
	status := http.StatusOK
	if len(blocks) == 0 {
		status = http.StatusUnprocessableEntity
		blocks, err = gopuml.Inspect(ctx, missingBlockDiagnostic, &opts)
		if err != nil || len(blocks) == 0 {
			return message(http.StatusInternalServerError, "Cannot render missing diagram diagnostic")
		}
	}
	block := blocks[0]
	// SVG dimensions include the source's scale and dpi. Verify them before
	// asking the rasterizer to allocate a bitmap. The same parsed block is reused.
	var image limitedImage
	res, err := block.Render(ctx, &image, 0, &opts)
	if image.full {
		return message(http.StatusRequestEntityTooLarge, "Diagram output too large")
	}
	if err != nil {
		if block.Err == nil || res == nil || image.buf.Len() == 0 {
			return message(http.StatusUnprocessableEntity, "Cannot render this diagram")
		}
		status = http.StatusUnprocessableEntity
	}
	if req.Path == "/render/svg" {
		return response{status, "image/svg+xml", image.buf.Bytes()}
	}
	if !rasterFits(image.buf.Bytes()) {
		return message(http.StatusRequestEntityTooLarge, "Diagram exceeds raster dimensions")
	}
	opts.Format = gopuml.PNG
	image.buf.Reset()
	res, err = block.Render(ctx, &image, 0, &opts)
	if image.full {
		return message(http.StatusRequestEntityTooLarge, "Diagram output too large")
	}
	if res == nil || image.buf.Len() == 0 || (err != nil && block.Err == nil) {
		return message(http.StatusUnprocessableEntity, "Cannot render this diagram")
	}
	size, err := png.DecodeConfig(bytes.NewReader(image.buf.Bytes()))
	if err != nil {
		return message(http.StatusUnprocessableEntity, "Cannot render this diagram")
	}
	if !pixelDimensionsFit(size.Width, size.Height) {
		return message(http.StatusRequestEntityTooLarge, "Diagram exceeds raster dimensions")
	}
	return response{status, "image/png", image.buf.Bytes()}
}

type limitedImage struct {
	buf  bytes.Buffer
	full bool
}

func (b *limitedImage) Write(p []byte) (int, error) {
	if len(p) > maxImageBytes-b.buf.Len() {
		b.full = true
		return 0, errors.New("image too large")
	}
	return b.buf.Write(p)
}

func rasterFits(data []byte) bool {
	dec := xml.NewDecoder(bytes.NewReader(data))
	for {
		token, err := dec.Token()
		if err != nil {
			return false
		}
		start, ok := token.(xml.StartElement)
		if !ok {
			continue
		}
		if start.Name.Local != "svg" {
			return false
		}
		// gopuml always emits the scaled viewBox, including for diagrams that
		// disable width and height attributes with svgDimensionStyle.
		for _, attr := range start.Attr {
			if attr.Name.Local != "viewBox" {
				continue
			}
			fields := strings.Fields(attr.Value)
			if len(fields) != 4 {
				return false
			}
			width, errW := strconv.Atoi(fields[2])
			height, errH := strconv.Atoi(fields[3])
			return errW == nil && errH == nil && pixelDimensionsFit(width, height)
		}
		return false
	}
}

func pixelDimensionsFit(width, height int) bool {
	return width > 0 && width <= 4096 && height > 0 && height <= 4096 && width*height <= 4_000_000
}

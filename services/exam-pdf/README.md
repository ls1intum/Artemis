# Exam PDF renderer

Renders the exam summary of one student exam to a tagged PDF (PDF/UA-1). Artemis sends a JSON render request, the service compiles a fixed
[Typst](https://typst.app) template against it and returns the PDF.

- **Data, not markup.** The template reads `data.json` and nothing else. Text of students and instructors is only ever inserted as a value, never evaluated.
- **Closed sandbox.** The container has no network (`internal` network in `deployment/docker/exam-pdf.yml`), a read-only file system, bundled fonts and no packages.
  Typst runs per request in its own directory with `--root`, an empty environment and a timeout.
- **No character lost silently.** A character that no bundled font can display would fail the PDF/UA export, so the service replaces it with U+FFFD, counts it
  (`replacedGlyphs`, response header `X-Replaced-Glyphs`), and the document says so.
- **Pictures are checked individually.** The service checks the XML of SVG drawings, removes external references and decodes each PNG, JPEG, GIF or WebP within the pixel limits.
  An unreadable picture is omitted and its alternative text remains available. Typst runs once per render request. A compilation failure returns `422`.
- **Deterministic.** The same request yields the same file; the creation date is `createdAtEpochSeconds`.

## API

| Request | Answer |
| --- | --- |
| `POST /render`, `application/json`, the render request | `200 application/pdf`, `400` invalid request, `413` too large, `422` the template rejected the document, `503` busy (`Retry-After`), `504` timeout |
| `GET /health` | `200` once the start-up render succeeded |

The render request is defined by `ExamSummaryRenderRequestDTO` in Artemis. `testdata/request.json` is the reference: Artemis builds it from a sample document
(`ExamSummaryRenderRequestContractTest`) and the tests of this service render it, so a change of the format fails on one side until both are changed.
To update it after changing the format, run `UPDATE_GOLDEN=1 ./gradlew test --tests '*ExamSummaryRenderRequestContractTest' -x webapp` in the repository root.

Version 2 requests still print LaTeX source. Version 3 can include a `key` on formula nodes, self-contained SVGs in `images` and dimensions by key in `math`.
`widthEm` and `heightEm` describe the full box. `depthEm` is the distance below the baseline. The template scales to the column and preserves source as alternative text.
A missing image leaves the delimited source in the PDF. `X-Omitted-Formulas` counts missing drawings for which the writer supplied dimensions.

Labels are not in the template. Artemis sends them in the language of the document, from the `exam.summaryPdf.*` keys of its message bundles
(`ExamSummaryLabelsTest` keeps template and bundles in step).

## Develop

```sh
# Typst 0.15.1 must be on the PATH. Install pdftotext (Poppler) and qpdf for the text and accessibility tests.
# Without FONT_PATH the tests use the fonts of your machine.
go test ./...

# the pinned fonts and compiler, as in the image
sh assets.sh /tmp/exam-pdf-assets amd64 amd64      # on arm64 Linux: arm64 arm64
FONT_PATH=/tmp/exam-pdf-assets/fonts go test ./...

docker build -t artemis-exam-pdf services/exam-pdf   # runs the tests with the real compiler and fonts
```

| Environment variable | Default | Meaning |
| --- | --- | --- |
| `TYPST_BIN` | `typst` | the compiler |
| `FONT_PATH` | `/fonts` | bundled fonts; if the directory does not exist, system fonts are used and no character is replaced |
| `PACKAGE_PATH` | `/packages` | vendored Typst packages (none are used yet) |
| `RENDER_CONCURRENCY` | `2` | parallel renders; further requests wait 2 s, then get `503` |
| `MAX_REQUEST_MB`, `MAX_PDF_MB` | `32`, `64` | size limits |
| `RENDER_TIMEOUT_SECONDS` | `60` | per render |

Third-party components and licences are in `notices/`; `assets.sh` pins every download by SHA-256.

# Private Apollon converter

The service accepts Apollon v2, v3 and v4 JSON. Each worker translates legacy drawing data in memory and renders SVG or a single searchable vector PDF. No database or public Apollon instance is required. The service keeps no result cache, stores no diagram and does not change submissions, feedback or assessment data.

The image contains a static Go executable, Inter and selected Noto fallback fonts, and the licenses of the fonts, Go and all linked modules. The build runs Go tests and exercises the target binary with Node and Poppler on loopback with network access disabled. Build tools and fixtures stay in the build stages.

## Run locally

From the repository root, build and start a converter with no published port.

```sh
docker build -t artemis-apollon:local services/apollon
docker run --rm --name converter --network none --read-only --memory 2g --cpus 2 \
  --cap-drop ALL --security-opt no-new-privileges --pids-limit 128 artemis-apollon:local
```

In a second terminal, run the benchmark in a separate container sharing the converter's loopback interface.

```sh
docker run --rm --network container:converter \
  -v "$PWD/services/apollon/test:/test:ro" node:26.15.1-slim node /test/benchmark.mjs
docker stop converter
```

The benchmark submits class diagrams with 20, 35 and 50 elements, warms each case three times and reports median and p95 HTTP latency for 20 requests per format. Mount a writable directory at `/out` and add `-e OUTPUT_DIR=/out` to the benchmark container to save examples.

## Contract

The converter does not authenticate requests. Restrict TCP 8000 to the Artemis core using a dedicated internal network or a network policy. Keep it off public ingress. See [Extension services](../../documentation/docs/admin/extension-services.mdx#apollon-service).

| Method and path             | Result                                                                          |
| --------------------------- | ------------------------------------------------------------------------------- |
| `GET /health`               | Liveness for container probes                                                   |
| `GET /api/converter/status` | Status and the pinned Apollon Go module version                                 |
| `POST /api/converter/svg`   | SVG with embedded Inter by default. Use `?embedFonts=false` for external fonts. |
| `POST /api/converter/pdf`   | Vector PDF with embedded font subsets and selectable text                       |

Send JSON directly or under `model` as an object or JSON string. The service accepts up to three nested `model` wrappers, including the one Artemis sends. It renders the first complete diagram and ignores any `model` field on that diagram. A fourth wrapper returns 422. The service never accepts arbitrary SVG.

Legacy v2 arrays and v3 ID-keyed collections share the same drawing pipeline as v4. The converter reads the historical version `2.0` as `2.0.0` in memory. The request body and the normalized diagram must each fit within 4 MiB. The renderer limits geometry, node count and edges. Invalid JSON returns 400, an unsupported content type returns 415 and an oversized request returns 413. Unsupported models, oversized output and PDF glyphs without a matching font return 422.

Two persistent worker processes accept one diagram each. The server admits at most 14 simultaneous requests including up to 12 waiting jobs when both workers are busy. It allows five seconds to obtain a worker, then 10 seconds to render at most 16 MiB. Saturation returns 503 with a retry delay. A canceled or timed-out job terminates its worker. The next request starts a replacement. A render timeout returns 504.

## Updating Apollon

Update the Go module version in `services/apollon` with `go get github.com/ls1intum/Apollon/go-renderer@<commit>`, run `go mod tidy`, `go test -race ./...` and `go vet ./...`, and rebuild the Docker image. Commit both `go.mod` and `go.sum`. The image reports the resolved module version through the status endpoint.

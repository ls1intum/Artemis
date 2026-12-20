# Private Apollon converter

Build from the repository root. The test stage uses loopback only. It submits both raw models and
Artemis requests with the model encoded as a JSON string. Poppler checks the PDF page dimensions,
text, fonts and a rendered connector. Poppler and the test inputs stay in the build stage.

```sh
docker build -t artemis-apollon:local services/apollon
docker run --rm --name converter --network none --read-only --memory 2g --cpus 2 \
  --cap-drop ALL --security-opt no-new-privileges --pids-limit 128 \
  -v "$PWD/services/apollon/test:/app/test:ro" artemis-apollon:local
```

In a second terminal, run the benchmark on loopback in the container.

```sh
docker exec converter node test/benchmark.mjs
docker stop converter
```

The benchmark submits 20, 35 and 50 elements (classes plus relationships), warms each case three times
and reports median and p95 HTTP latency for 20 requests per format. To inspect the inputs and outputs,
mount a writable directory at `/out` for the benchmark and set `-e OUTPUT_DIR=/out` on `docker exec`.
The benchmark requests SVG without embedded fonts. The default SVG embeds Inter.

## Contract

Only the Artemis core needs access to TCP 8000. The optional `ARTEMIS_APOLLON_TOKEN` requires
`Authorization: Bearer <token>` on every API operation. The core uses the same environment variable.
Use a dedicated internal network or restrict a private listener to the core addresses. Keep the service
off public ingress. Deployment instructions are in [Extension services](../../documentation/docs/admin/extension-services.mdx#apollon-service).

| Method and path | Result |
| --- | --- |
| `GET /health` | Liveness for container probes, no credentials required |
| `GET /api/converter/status` | Status and upstream Apollon version |
| `POST /api/converter/svg` | SVG, optionally with `?embedFonts=false` |
| `POST /api/converter/pdf` | One vector PDF page with selectable text |

Send JSON with the model as the body or under `model`. Both formats go through the same importer,
layout code, connection routing and geometry checks. PDF requests pass the generated SVG through
stdin to librsvg and Cairo at 72 dpi so one SVG pixel equals one PDF point. The converter never accepts
arbitrary SVG as input. Different font shaping can shift text slightly compared with Apollon's pdfmake output.

The HTTP body limit is 4 MiB. The upstream worker pool bounds queue length, render time, node count
and output area. Queue saturation returns 503 with a retry delay. A native conversion gets at most
10 seconds and 16 MiB of output within the 30 second PDF job budget. The core allows 45 seconds for
rendering including queueing. No Redis, collaboration relay or stored diagrams are involved.

## Updating Apollon

The Dockerfile pins the source archive and SHA-256 of [Apollon #936](https://github.com/ls1intum/Apollon/pull/936).
This commit reports 5.7.0 and includes the headless rendering optimizations. Update the commit and
checksum together. Review the upstream route and worker message contract when upgrading, then rebuild
and compare exports. The deployment uses the upstream MIT license and Inter's font license, both
included in the image.

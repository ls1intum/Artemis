# Artemis math renderer

The private service renders individual formulas for Artemis. The Java server extracts math from Markdown, selects visible content and validates the returned SVG. The worker receives only formula bodies, local integers, display flags and a theme. It does not evaluate JavaScript, run a TeX installation or fetch resources.

## Local development

```sh
cargo fmt --check
cargo clippy --locked --all-targets -- -D warnings
cargo test --locked
docker build -t artemis-math-renderer .
docker run --rm --read-only --cap-drop=ALL --memory=512m --cpus=2 -p 127.0.0.1:8077:8080 artemis-math-renderer
```

In another terminal, at the Artemis root, run the opt-in Java contract test.

```sh
ARTEMIS_MATH_TEST_URL=http://127.0.0.1:8077 ./gradlew test -x webapp --tests '*MathRendererContractTest'
```

## HTTP contract

`GET /health` reports the contract and renderer revision after the embedded glyph smoke test. Submit batches as `application/json` to `POST /v1/render`.

```json
{"theme":"light","items":[{"id":0,"source":"\\frac{a}{b}","display":false},{"id":1,"source":"x^2","display":true}]}
```

On success, `rendererVersion` identifies the RaTeX, font and SVG revisions. Each element of `items` echoes the input `id` and contains either `svg` with `widthEm`, `heightEm` and `depthEm` or one error code. Height includes padding and depth. The dark theme changes default ink to white and preserves explicit colors. A top-level equation number receives a two-em gap.

| Condition | Result |
| --- | --- |
| Unsupported command, invalid input, unresolved glyph or excessive formula | `UNSUPPORTED_COMMAND`, `INVALID_FORMULA`, `MISSING_GLYPH` or `LIMIT` for that ID |
| Invalid envelope, repeated ID, empty batch or more than 64 inputs | HTTP 400 |
| Body exceeds 1 MiB | HTTP 413 |
| Queue full, wait exceeded 250 ms or worker failed | HTTP 503 |
| Two-second worker deadline exceeded | HTTP 504 |

Two batches can run at once. Up to 16 more can wait for a worker for 250 ms. Each batch runs in a child process that is killed on timeout. A source may occupy 8 KiB, an SVG 512 KiB and a response 4 MiB. Keep the service on its private, internal Compose network. Do not log request or response bodies. The image includes the pinned Noto Sans font and KaTeX glyphs. See `notices` for licenses.

## Compatibility checks

The reference run uses the [KaTeX 0.19.1 support table](https://github.com/KaTeX/KaTeX/blob/v0.19.1/docs/support_table.md). Extract the second column delimited by `$` or `$$`, replace `\VERT` with `|`, exclude extension-only examples, deduplicate by exact body and display mode and retain examples accepted by the client version of KaTeX. Use KaTeX only for this offline comparison.

The container produced outlines for 976 of 980 inputs. `\mapsfrom`, `\mathreflectbox` and `\reflectbox` are unsupported. `\char"263a` has no outline in the pinned font. Review actual baselines, spacing, tags and missing glyphs after upgrades. A successful conversion alone does not establish visual equivalence. If the format or fonts change, update the version in the worker and `MathRenderingService` together.

### Visual reference

Use the linear transformations statement in `MathRendererContractTest` with passing feedback for test 11. Request the HTML with `mathMode=SERVER_SVG`, `includeJs=false` and `includeCss=true`. Compare the [light view](../../documentation/docs/student/assets/markdown-support/problem-statement-math.png) and the [dark view](testdata/problem-statement-dark.png) at the same width. Check the baseline of the inline vector, the four matrix entries, the aligned equals signs, the task status and the literal code sample. At 320 CSS pixels each display equation should scroll inside its own line if it needs more space.

# Iris (real-Pyris) e2e stack

This brings up a **real Pyris** (the Iris service from
[`ls1intum/Pyris`](https://github.com/ls1intum/Pyris))
wired into the Artemis e2e setup, with **only the LLM mocked**. It exercises the genuine
Artemis ↔ Pyris wire contract (pipeline run, async status callbacks, health) end to end,
without ever contacting a real model.

```text
 Artemis (host :8080) ──POST /api/v1/pipelines/chat/run──▶ Pyris (container :8000)
        ▲                                                      │  uses mock LLM
        │  POST /api/iris/internal/pipelines/chat/runs/        │  (openai_chat base_url
        │       {token}/status   (Bearer {token})              ▼   = http://mock-llm:8081/v1)
        └──────────────────────────────────────────────  mock-llm (container :8081)
                                                          Weaviate (container :8001/:50051)
```

Components (see `docker-compose.yml`):

| Service     | Image                                             | Purpose                                                            |
| ----------- | ------------------------------------------------- | ------------------------------------------------------------------ |
| `pyris-app` | `pyris-e2e:local` (built, see below)              | Real Pyris. Reads the mounted config; calls back to Artemis on the host. |
| `weaviate`  | `cr.weaviate.io/semitechnologies/weaviate:1.41.3` | Vector DB. Required for Pyris `/health` to be UP and for chat to run. Kept in sync with `WEAVIATE_SERVER_VERSION` in the root `.env`. |
| `mock-llm`  | `iris-mock-llm:local` (built from `../iris-mock-llm`) | Deterministic OpenAI-compatible LLM. Canned reply contains `mock-llm`. |

## Why this is the high-fidelity version

The earlier stub approach faked *Pyris itself*. This stack runs the **real Pyris** and
fakes only the LLM. That means the test verifies the actual contract: endpoint paths,
the `ChatPipelineExecutionDTO` ⇄ `PyrisChatPipelineExecutionDTO` field mapping, the async
202-then-callback flow, the `Authorization: Bearer {token}` callback auth, the stage state
machine, and Pyris's health gating — all against the genuine Pyris code.

## Version compatibility (important)

Use Pyris `main` or a ref that supports the unified chat pipeline
(`POST /api/v1/pipelines/chat/run` and the
`/api/iris/internal/pipelines/chat/runs/{token}/status` callback). This contract was
introduced in [EduTelligence commit `82185b1f`](https://github.com/ls1intum/edutelligence/commit/82185b1f)
(PR #434). Older Pyris checkouts used separate `course-chat` and `lecture-chat` endpoints.

Earlier versions of this stack were tested against EduTelligence commits
[`f63e2337`](https://github.com/ls1intum/edutelligence/commit/f63e2337) and
[`7a9b99383d`](https://github.com/ls1intum/edutelligence/commit/7a9b99383d)
(run-state tracking and streaming answers, see
[#13149](https://github.com/ls1intum/Artemis/pull/13149)).

## 1. Get the Pyris image

From a Pyris checkout at the commit you want to test, pull the image for that exact SHA.

```bash
pyris_sha=$(git rev-parse --verify HEAD)
pyris_image="ghcr.io/ls1intum/pyris:pyris-main-${pyris_sha}"
docker pull "$pyris_image" && docker tag "$pyris_image" pyris-e2e:local
```

Check the published image's revision label with `docker image inspect`.

```bash
docker image inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}' pyris-e2e:local
```

If the image is unavailable, build from the Pyris repository root. In this example,
replace `main` with the branch, tag, or commit you want to test.

```bash
git clone https://github.com/ls1intum/Pyris.git
cd Pyris
git checkout main
docker build -f Dockerfile -t pyris-e2e:local .
```

Override the tag the stack uses with `PYRIS_IMAGE` if you build/pull it under another name.

## 2. Configuration

Two files in this directory are mounted into the Pyris container:

- `application.local.yml` → `/config/application.yml`
- `llm_config.local.yml`  → `/config/llm_config.yml`

Key choices, and why:

- `api_keys[0].token: "iris-e2e-secret-token"` — the shared secret. It **must equal**
  Artemis `artemis.iris.secret-token` (the runner sets `ARTEMIS_IRIS_SECRETTOKEN` to the
  same value). Pyris raw-compares the incoming `Authorization` header to this token.
- `weaviate.host: "weaviate"` — the compose service name (same docker network).
- `memiris.enabled: false` — only read by Pyris images from before the Memiris removal, which
  refuse to start without the block; newer Pyris ignores it.
- `local_llm_enabled: false` — only the `.cloud` LLM ids must resolve; Artemis sends
  `selection=CLOUD_AI` by default, so only cloud ids are used.
- `llm_configuration` includes the `chat_pipeline` key (the unified pipeline, PIPELINE_ID
  `chat_pipeline`). Every `chat`/`keyword_summary` cloud id resolves to a mock-backed
  `openai_chat` model. Embedding/reranker ids must *exist* (referenced by the retrieval
  dependency pipelines) but are never invoked on an empty course with no ingested content.
- In `llm_config.local.yml`, each `type: openai_chat` model sets `base_url:
  http://mock-llm:8081/v1`, redirecting the OpenAI client to the mock.

## 3. Start / stop the stack manually

```bash
# from the Artemis repo root
docker compose -f src/test/playwright/support/iris-stack/docker-compose.yml up -d

# verify Pyris is healthy (Weaviate UP + chat pipeline valid). Must send the token:
curl -s -H "Authorization: iris-e2e-secret-token" http://localhost:8000/api/v1/health/
# -> {"isHealthy":true, ...}

docker compose -f src/test/playwright/support/iris-stack/docker-compose.yml down -v
```

The mock LLM is published on host port `8091` by default (override `MOCK_LLM_HOST_PORT`)
purely for debugging; Pyris reaches it over the docker network regardless.

> Note: `isHealthy` is `true` even though the `Pipelines` module reports `DEGRADED`
> ("rewriting has no default variant"). Only the `chat` pipeline is CRITICAL for health,
> and it is valid, so the overall status is healthy — which is all Artemis requires.

## 4. Run the e2e tests with Iris enabled

The runner brings up this stack and enables Iris on the Artemis server when `RUN_IRIS=true`:

```bash
RUN_IRIS=true ./supporting_scripts/e2e/run-e2e-tests-local-fast.sh --skip-db --filter "Iris"
```

What `RUN_IRIS=true` does (see `supporting_scripts/e2e/run-e2e-tests-local-fast.sh`):

1. Verifies the `pyris-e2e:local` image exists and brings up this stack, waiting for
   Pyris `/api/v1/health/` to report `isHealthy:true`.
2. Exports the Artemis server config that turns Iris on:
   - `ARTEMIS_IRIS_ENABLED=true` — the single switch; also adds `iris` to
     `management/info` `activeModuleFeatures`, which gates the Iris UI client-side. (There
     is no Spring `iris` profile; enabling is purely this property.)
   - `ARTEMIS_IRIS_URL=http://localhost:8000` — Artemis → Pyris.
   - `ARTEMIS_IRIS_SECRETTOKEN=iris-e2e-secret-token` — must match `api_keys[0].token`.
3. Overrides `server.url` to `http://host.docker.internal:8080` so that the
   `artemisBaseUrl` Artemis hands to Pyris is reachable from inside the container (Pyris
   posts status callbacks there). The Playwright browser uses `BASE_URL`
   (`http://localhost:9000`) independently, and the Iris suite only touches lecture/course
   flows, so this override is safe for the Iris-filtered run.

Course-level Iris settings default to `enabled` for the seed lecture course (9022), and the
spec additionally PUTs `api/iris/courses/9022/iris-settings {enabled:true}` defensively.

`./supporting_scripts/e2e/run-e2e-tests-local-fast.sh --stop` also tears this stack down.

## Networking summary

- **Artemis → Pyris**: `http://localhost:8000` (Pyris host-published port).
- **Pyris → Artemis** (callback): `http://host.docker.internal:8080` (the host; resolves
  inside the container via the `host-gateway` extra_host).
- **Pyris → LLM**: `http://mock-llm:8081/v1` (docker network).
- **Pyris → Weaviate**: `weaviate:8001` (REST) + `weaviate:50051` (gRPC) (docker network).

## Troubleshooting

**Edited `mock_llm.py` but the container still runs the old code.** `docker compose up -d`
only builds the `mock-llm` image the first time; once `iris-mock-llm:local` exists locally,
compose reuses it even though `mock_llm.py` changed underneath it. Confirm with `docker exec
iris-e2e-mock-llm grep <your-change> /app/mock_llm.py`, then force a rebuild:

```bash
docker compose -f src/test/playwright/support/iris-stack/docker-compose.yml down -v
docker rmi iris-mock-llm:local
RUN_IRIS=true ./supporting_scripts/e2e/run-e2e-tests-local-fast.sh --filter "Iris"   # rebuilds mock-llm fresh
```

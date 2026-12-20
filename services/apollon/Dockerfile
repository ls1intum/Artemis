# syntax=docker/dockerfile:1
# Use the upstream headless renderer, model migrations and Inter fonts together.
# This is the merged Apollon #936. Its temporary sha-* images are garbage collected.
ARG NODE=node:26.15.1-slim@sha256:a74d637856659a6f5bb7e8e815a0c9c0be1901711ae0d0279c1e8a53e8d0c27e
FROM ${NODE} AS build
WORKDIR /src
ADD --checksum=sha256:2423d5d7ba11beb9d2f864f5b12932ce7af0f3a4815dce0391bccce252397642 \
    https://codeload.github.com/ls1intum/Apollon/tar.gz/bf486c993992b2d08cadc8f185a62e99eb85c27a /tmp/apollon.tar.gz
RUN tar -xzf /tmp/apollon.tar.gz --strip-components=1 && npm install -g pnpm@12.25.1
RUN --mount=type=cache,target=/pnpm/store \
    pnpm config set store-dir /pnpm/store && \
    pnpm install --frozen-lockfile --ignore-scripts --filter @tumaet/server... && \
    pnpm --filter @tumaet/apollon run build && \
    pnpm --filter @tumaet/server run build && \
    pnpm deploy --filter @tumaet/server --prod /renderer

FROM ${NODE} AS runtime
RUN apt-get update && apt-get install -y --no-install-recommends tini librsvg2-bin fontconfig \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /renderer/node_modules ./node_modules
COPY --from=build /renderer/dist ./dist
COPY --from=build /renderer/package.json /src/LICENSE ./
COPY --from=build /renderer/dist/assets/fonts /usr/local/share/fonts/inter
RUN fc-cache -f && fc-match Inter | grep -q 'Inter-Regular'
ENV NODE_ENV=production CONVERTER_WORKER_PATH=/app/worker.mjs
COPY server.mjs worker.mjs ./
USER node
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=4s --start-period=10s CMD ["node", "-e", "fetch('http://127.0.0.1:8000/health').then(r=>process.exit(r.ok?0:1))"]
ENTRYPOINT ["/usr/bin/tini","--"]
CMD ["node","server.mjs"]

FROM runtime AS test
USER root
RUN apt-get update && apt-get install -y --no-install-recommends poppler-utils && rm -rf /var/lib/apt/lists/*
COPY test ./test
USER node
# Cross-platform builds run Node and the worker pool under QEMU. Give the
# offline tests more time to start workers there. Runtime limits stay unchanged.
ARG BUILDPLATFORM
ARG TARGETPLATFORM
RUN --network=none if [ "$BUILDPLATFORM" != "$TARGETPLATFORM" ]; then \
        export CONVERTER_POOL_MAX=2 CONVERTER_MAX_QUEUE_WAIT_MS=90000 \
            CONVERTER_TIMEOUT_SVG_MS=90000 CONVERTER_TIMEOUT_PDF_MS=90000 \
            TEST_REQUEST_TIMEOUT_MS=180000; \
    fi && node --test test/*.test.mjs && touch /tmp/passed

FROM runtime
COPY --from=test /tmp/passed /app/tested

# syntax=docker/dockerfile:1
FROM golang:1.27.5-alpine@sha256:8a75a689dd0c842764e6df05ff6d8a06fd2c2824f3668352f747bef28e6b39fa AS build
WORKDIR /src
ENV GOTOOLCHAIN=local
COPY go.mod go.sum ./
RUN go mod download
COPY . .
ARG GIT_REVISION=unknown
RUN --mount=type=cache,target=/root/.cache/go-build \
    CGO_ENABLED=0 go build -trimpath -ldflags="-s -w -X main.revision=${GIT_REVISION}" -o /buildagent .

FROM alpine:3.25@sha256:deacde40308b959536d03736c06b3d40e090189155a25fe244ec5c606cf9dc2e
RUN apk add --no-cache ca-certificates git openssh-client tzdata \
    && adduser -D -u 1337 artemis \
    && mkdir -p /opt/artemis/data \
    && chown -R 1337:1337 /opt/artemis
COPY --from=build /buildagent /usr/local/bin/buildagent
WORKDIR /opt/artemis
USER 1337:1337
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=15s \
    CMD wget -q -O /dev/null http://127.0.0.1:${SERVER_PORT:-8080}/management/health/readiness || exit 1
ENTRYPOINT ["/usr/local/bin/buildagent"]

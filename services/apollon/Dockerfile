# syntax=docker/dockerfile:1
ARG GO=golang:1.27.5-alpine@sha256:8a75a689dd0c842764e6df05ff6d8a06fd2c2824f3668352f747bef28e6b39fa
ARG NODE=node:26.15.1-slim@sha256:a74d637856659a6f5bb7e8e815a0c9c0be1901711ae0d0279c1e8a53e8d0c27e
FROM --platform=$BUILDPLATFORM ${GO} AS build
WORKDIR /src
ENV CGO_ENABLED=0 GOTOOLCHAIN=local
COPY go.mod go.sum ./
RUN go mod download && go mod verify
COPY *.go collect-licenses.sh ./
RUN --network=none go test -mod=readonly -count=1 ./... && sh collect-licenses.sh /licenses
ARG TARGETARCH
RUN --network=none GOARCH="$TARGETARCH" go build -mod=readonly -trimpath -ldflags="-s -w" -o /converter .

# Run the HTTP and independent PDF checks on the target architecture. Only the
# tested binary, selected fonts and licenses enter the runtime image.
FROM ${NODE} AS test
RUN apt-get update && apt-get install -y --no-install-recommends poppler-utils fonts-noto-core && \
    mkdir /fonts && cd /usr/share/fonts/truetype/noto && \
    cp NotoSansArabic-Regular.ttf NotoSansHebrew-Regular.ttf NotoSansDevanagari-Regular.ttf \
       NotoSansThai-Regular.ttf NotoSansSymbols2-Regular.ttf NotoSansMath-Regular.ttf /fonts/
WORKDIR /app
COPY --from=build /converter /converter
COPY test ./test
USER 65532:65532
RUN --network=none node --test test/*.test.mjs

FROM scratch
COPY --from=build /licenses /licenses
COPY --from=test /usr/share/doc/fonts-noto-core/copyright /licenses/Noto
COPY --from=test /fonts /fonts
COPY --from=test /converter /converter
USER 65532:65532
ENV GOMEMLIMIT=512MiB
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=4s --start-period=10s CMD ["/converter", "health"]
ENTRYPOINT ["/converter"]

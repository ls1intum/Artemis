FROM --platform=$BUILDPLATFORM golang:1.27.5-alpine@sha256:8a75a689dd0c842764e6df05ff6d8a06fd2c2824f3668352f747bef28e6b39fa AS build
WORKDIR /src
ENV CGO_ENABLED=0 GOTOOLCHAIN=local
COPY go.mod go.sum ./
RUN go mod download
COPY . .
# Run the suite on the build host, including the subprocess renderer, before cross-compiling.
RUN go test -mod=readonly ./... && sh collect-licenses.sh /licenses
ARG TARGETOS TARGETARCH
RUN GOOS=$TARGETOS GOARCH=$TARGETARCH go build -mod=readonly -trimpath -ldflags="-s -w" -o /plantuml .

FROM scratch
COPY --from=build /plantuml /plantuml
COPY --from=build /licenses /usr/share/licenses/plantuml
USER 65532:65532
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=5s CMD ["/plantuml", "healthcheck"]
ENTRYPOINT ["/plantuml"]

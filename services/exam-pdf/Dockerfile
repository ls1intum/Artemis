FROM --platform=$BUILDPLATFORM golang:1.27.5-alpine@sha256:8a75a689dd0c842764e6df05ff6d8a06fd2c2824f3668352f747bef28e6b39fa AS build
# Inspect rendered text and accessibility tags during the build.
RUN apk add --no-cache curl xz unzip poppler-utils qpdf
ARG BUILDARCH TARGETARCH
WORKDIR /assets
COPY assets.sh .
RUN sh assets.sh /assets "$BUILDARCH" "$TARGETARCH"
WORKDIR /src
ENV CGO_ENABLED=0 GOTOOLCHAIN=local
COPY . .
# Run the suite on the build host with the real compiler and the real fonts before cross-compiling.
RUN cp /assets/typst-build /usr/local/bin/typst && FONT_PATH=/assets/fonts go test -mod=readonly ./...
ARG TARGETOS
RUN GOOS=$TARGETOS GOARCH=$TARGETARCH go build -mod=readonly -trimpath -ldflags="-s -w" -o /exam-pdf . \
    && mkdir -p /out/tmp /out/licenses \
    && chmod 1777 /out/tmp \
    && cp notices/* /out/licenses/

FROM scratch
COPY --from=build /exam-pdf /exam-pdf
COPY --from=build /assets/typst-target /typst
COPY --from=build /assets/fonts /fonts
COPY --from=build /out/tmp /tmp
COPY --from=build /out/licenses /usr/share/licenses/exam-pdf
ENV TYPST_BIN=/typst FONT_PATH=/fonts RENDER_TMPDIR=/tmp
USER 65532:65532
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=10s CMD ["/exam-pdf", "healthcheck"]
ENTRYPOINT ["/exam-pdf"]

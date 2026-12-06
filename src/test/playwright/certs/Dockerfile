# Build the latest version of mkcert and provide it inside an alpine image

FROM golang:alpine@sha256:70bd7ddea8b6cbe5d6943cde279d6b67feb10cc924fb9100d1d8757c1575b280 as builder
RUN apk add git
WORKDIR /go/mkcert
RUN git clone https://github.com/FiloSottile/mkcert . && go build -ldflags "-X main.Version=$(git describe --tags)"

FROM alpine:3@sha256:69447917796609cfd4bc55d0e4989e311549510ca3c5ee4eb768e25dce5f78bc
COPY --from=builder /go/mkcert/mkcert /usr/local/bin/mkcert
RUN apk add nss && mkdir /certs
WORKDIR /certs
VOLUME /certs

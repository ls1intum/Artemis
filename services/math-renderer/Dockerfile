FROM rust:1.100.0-slim-bookworm@sha256:bb875b0f8ce726053e259034848c471840e96bfe591fd52556178ae9a05e6126 AS build
WORKDIR /src
COPY Cargo.toml Cargo.lock ./
RUN mkdir src && touch src/lib.rs && cargo fetch --locked
ADD --chmod=644 --checksum=sha256:478c558ea716033cd60c03438f628dfa75694dcf6b5f6d505a2f05fd2b4f3823 https://raw.githubusercontent.com/notofonts/notofonts.github.io/1b7533d520de10deaac4179bd5c4735410868e2f/fonts/NotoSans/hinted/ttf/NotoSans-Regular.ttf /fonts/NotoSans-Regular.ttf
COPY src src
COPY tests tests
ENV RATEX_UNICODE_FONT=/fonts/NotoSans-Regular.ttf
RUN cargo test --release --locked && strip target/release/artemis-math-renderer

FROM debian:bookworm-slim@sha256:8fc23199a66929a35c183c2592c022cd5a99f07fd512fc0e1b9cee4b7329fe2c
COPY --from=build /src/target/release/artemis-math-renderer /math-renderer
COPY --from=build /fonts /fonts
COPY notices /usr/share/licenses/math-renderer
ENV RATEX_UNICODE_FONT=/fonts/NotoSans-Regular.ttf
USER 65532:65532
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=10s CMD ["/math-renderer", "healthcheck"]
ENTRYPOINT ["/math-renderer"]

# syntax=docker/dockerfile:1.7
# Luca Brasi International — Ultra-Lightweight Rust Payment Switch (Razorpay + Juspay/Hyperswitch)
# Runtime footprint: ~10-15 MiB RAM (fits comfortably alongside Spring Boot + Postgres on 4 GiB VM).

FROM rust:1-slim-bookworm AS builder
WORKDIR /build
COPY Cargo.toml ./
COPY src ./src
RUN cargo build --release

FROM debian:bookworm-slim
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates wget \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd -g 10002 lucapay \
    && useradd -u 10002 -g lucapay -m -s /usr/sbin/nologin lucapay

WORKDIR /app
COPY --from=builder --chown=10002:10002 /build/target/release/lucabrasi-payment-gateway-rust /app/payment-gateway

USER 10002:10002
EXPOSE 8090
ENV PORT="8090"

HEALTHCHECK --interval=20s --timeout=5s --start-period=10s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8090/health || exit 1

ENTRYPOINT ["/app/payment-gateway"]

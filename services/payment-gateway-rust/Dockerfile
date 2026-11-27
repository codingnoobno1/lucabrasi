# syntax=docker/dockerfile:1.7
# Luca Brasi International — Ultra-Lightweight Rust Payment Switch (Razorpay + Juspay/Hyperswitch)
# Runtime footprint: ~10-15 MiB RAM (fits comfortably alongside Spring Boot + Postgres on 4 GiB VM).

FROM rust:1.83-alpine AS builder
RUN apk add --no-cache musl-dev
WORKDIR /build
COPY Cargo.toml ./
COPY src ./src
RUN cargo build --release --locked 2>/dev/null || cargo build --release

FROM alpine:3.21
RUN apk add --no-cache ca-certificates wget \
    && addgroup -g 10002 lucapay \
    && adduser -u 10002 -G lucapay -D lucapay

WORKDIR /app
COPY --from=builder --chown=10002:10002 /build/target/release/lucabrasi-payment-gateway-rust /app/payment-gateway

USER 10002:10002
EXPOSE 8090
ENV PORT="8090"

HEALTHCHECK --interval=20s --timeout=5s --start-period=10s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8090/health || exit 1

ENTRYPOINT ["/app/payment-gateway"]

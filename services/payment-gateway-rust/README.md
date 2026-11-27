# Luca Brasi Rust Payment Switch (`payment-gateway-rust`)

Lightweight, memory-safe Rust payment router inspired by Juspay Hyperswitch.
Supports **Razorpay** and **Juspay / Hyperswitch** adapters with constant-time HMAC-SHA256 verification and ~10–15 MiB runtime RAM.

## Endpoints
- `GET /health` — Readiness & active provider status
- `POST /v1/payments/intents` — Create payment order/intent (Razorpay or Juspay/Hyperswitch)
- `POST /v1/payments/verify` — Constant-time HMAC-SHA256 checkout signature verification
- `POST /v1/payments/webhooks/razorpay` — Constant-time Razorpay webhook signature verification
- `POST /v1/payments/webhooks/juspay` — Constant-time Juspay/Hyperswitch webhook verification

## Shifting Production Anytime (Zero Redesign)
1. Keep `PAYMENT_GATEWAY_MODE=embedded` (default) to stay on Spring Boot embedded payments.
2. To shift to Rust payments on the Azure VM, deploy with the Compose overlay:
   ```bash
   docker compose --env-file /etc/lucabrasi/.env.production \
     -f /opt/lucabrasi/deploy/docker-compose.vm.yml \
     -f /opt/lucabrasi/deploy/docker-compose.rust-payments.yml up -d
   ```
   Or trigger the **Kotlin Backend + Rust Payment Gateway CI/CD** workflow manually with `deploy_to_azure=yes`.

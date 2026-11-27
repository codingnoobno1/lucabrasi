mod crypto;
mod providers;

use axum::{
    body::Bytes,
    extract::State,
    http::{HeaderMap, StatusCode},
    routing::{get, post},
    Json, Router,
};
use providers::{create_provider_intent, CreateIntentRequest, GatewayConfig};
use serde::{Deserialize, Serialize};
use std::sync::Arc;
use tracing_subscriber::EnvFilter;

#[derive(Clone)]
struct AppState {
    config: GatewayConfig,
    http: reqwest::Client,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct HealthResponse {
    status: &'static str,
    service: &'static str,
    engine: &'static str,
    active_provider: String,
    razorpay_configured: bool,
    juspay_configured: bool,
    supported_providers: [&'static str; 2],
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct VerifyPaymentRequest {
    razorpay_order_id: String,
    razorpay_payment_id: String,
    razorpay_signature: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct VerifyPaymentResponse {
    verified: bool,
    engine: &'static str,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct WebhookResponse {
    accepted: bool,
    provider: &'static str,
}

fn check_internal_auth(cfg: &GatewayConfig, headers: &HeaderMap) -> Result<(), StatusCode> {
    if cfg.internal_shared_secret.trim().is_empty() {
        return Ok(());
    }
    let supplied = headers
        .get("x-internal-gateway-token")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    if crypto::constant_time_equals(cfg.internal_shared_secret.trim(), supplied.trim()) {
        Ok(())
    } else {
        Err(StatusCode::UNAUTHORIZED)
    }
}

async fn health(State(state): State<Arc<AppState>>) -> Json<HealthResponse> {
    Json(HealthResponse {
        status: "UP",
        service: "lucabrasi-payment-gateway-rust",
        engine: "rust-axum",
        active_provider: state.config.default_provider.clone(),
        razorpay_configured: state.config.razorpay_configured(),
        juspay_configured: state.config.juspay_configured(),
        supported_providers: ["razorpay", "juspay-hyperswitch"],
    })
}

async fn create_intent(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Json(req): Json<CreateIntentRequest>,
) -> Result<Json<providers::CreateIntentResponse>, (StatusCode, Json<serde_json::Value>)> {
    if let Err(code) = check_internal_auth(&state.config, &headers) {
        return Err((code, Json(serde_json::json!({ "error": "Unauthorized internal caller" }))));
    }
    if req.order_code.trim().is_empty() || req.amount_paise <= 0 {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": "orderCode and positive amountPaise are required" })),
        ));
    }

    create_provider_intent(&state.http, &state.config, &req)
        .await
        .map(Json)
        .map_err(|msg| (StatusCode::BAD_GATEWAY, Json(serde_json::json!({ "error": msg }))))
}

async fn verify_payment(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Json(req): Json<VerifyPaymentRequest>,
) -> Result<Json<VerifyPaymentResponse>, StatusCode> {
    check_internal_auth(&state.config, &headers)?;
    let data = format!("{}|{}", req.razorpay_order_id.trim(), req.razorpay_payment_id.trim());
    let verified = crypto::verify_hmac_sha256(
        data.as_bytes(),
        &state.config.razorpay_key_secret,
        &req.razorpay_signature,
    );
    Ok(Json(VerifyPaymentResponse {
        verified,
        engine: "rust-constant-time-hmac",
    }))
}

async fn verify_razorpay_webhook(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    body: Bytes,
) -> (StatusCode, Json<WebhookResponse>) {
    let sig = headers
        .get("x-razorpay-signature")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    let ok = crypto::verify_hmac_sha256(&body, &state.config.razorpay_webhook_secret, sig);
    let status = if ok {
        StatusCode::OK
    } else {
        StatusCode::UNAUTHORIZED
    };
    (
        status,
        Json(WebhookResponse {
            accepted: ok,
            provider: "razorpay",
        }),
    )
}

async fn verify_juspay_webhook(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    body: Bytes,
) -> (StatusCode, Json<WebhookResponse>) {
    let sig = headers
        .get("x-juspay-signature")
        .or_else(|| headers.get("x-webhook-signature-512"))
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    let ok = crypto::verify_hmac_sha256(&body, &state.config.juspay_webhook_secret, sig);
    let status = if ok {
        StatusCode::OK
    } else {
        StatusCode::UNAUTHORIZED
    };
    (
        status,
        Json(WebhookResponse {
            accepted: ok,
            provider: "juspay-hyperswitch",
        }),
    )
}

fn build_router(state: Arc<AppState>) -> Router {
    Router::new()
        .route("/health", get(health))
        .route("/v1/payments/intents", post(create_intent))
        .route("/v1/payments/verify", post(verify_payment))
        .route("/v1/payments/webhooks/razorpay", post(verify_razorpay_webhook))
        .route("/v1/payments/webhooks/juspay", post(verify_juspay_webhook))
        .with_state(state)
}

#[tokio::main]
async fn main() {
    tracing_subscriber::fmt()
        .with_env_filter(EnvFilter::from_default_env().add_directive("info".parse().unwrap()))
        .init();

    let port: u16 = std::env::var("PORT")
        .ok()
        .and_then(|p| p.parse().ok())
        .unwrap_or(8090);
    let config = GatewayConfig::from_env();
    let http = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(12))
        .build()
        .expect("reqwest HTTP client");

    let state = Arc::new(AppState { config, http });
    let app = build_router(state);

    let addr = format!("0.0.0.0:{port}");
    let listener = tokio::net::TcpListener::bind(&addr)
        .await
        .expect("bind TCP listener");
    tracing::info!("lucabrasi-payment-gateway-rust listening on {}", addr);

    axum::serve(listener, app)
        .with_graceful_shutdown(shutdown_signal())
        .await
        .expect("axum server");
}

async fn shutdown_signal() {
    let _ = tokio::signal::ctrl_c().await;
    tracing::info!("Shutdown signal received; draining payment gateway gracefully.");
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::Body;
    use axum::http::Request;
    use tower::ServiceExt;

    fn test_state() -> Arc<AppState> {
        Arc::new(AppState {
            config: GatewayConfig {
                default_provider: "razorpay".to_string(),
                razorpay_key_id: String::new(),
                razorpay_key_secret: "rzp_test_secret_123".to_string(),
                razorpay_webhook_secret: "rzp_wh_secret_456".to_string(),
                hyperswitch_base_url: "https://sandbox.hyperswitch.io".to_string(),
                hyperswitch_api_key: String::new(),
                juspay_webhook_secret: "juspay_wh_secret_789".to_string(),
                internal_shared_secret: "internal_token_abc".to_string(),
            },
            http: reqwest::Client::new(),
        })
    }

    #[tokio::test]
    async fn health_endpoint_reports_rust_engine() {
        let app = build_router(test_state());
        let resp = app
            .oneshot(Request::builder().uri("/health").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(resp.status(), StatusCode::OK);
        let bytes = axum::body::to_bytes(resp.into_body(), usize::MAX).await.unwrap();
        let body: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
        assert_eq!(body["status"], "UP");
        assert_eq!(body["engine"], "rust-axum");
    }

    #[tokio::test]
    async fn verify_payment_validates_hmac_and_internal_token() {
        let app = build_router(test_state());
        let sig = crypto::hmac_sha256_hex(b"order_101|pay_202", "rzp_test_secret_123");
        let payload = serde_json::json!({
            "razorpayOrderId": "order_101",
            "razorpayPaymentId": "pay_202",
            "razorpaySignature": sig
        });

        let resp = app
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/v1/payments/verify")
                    .header("content-type", "application/json")
                    .header("x-internal-gateway-token", "internal_token_abc")
                    .body(Body::from(payload.to_string()))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(resp.status(), StatusCode::OK);
        let bytes = axum::body::to_bytes(resp.into_body(), usize::MAX).await.unwrap();
        let body: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
        assert_eq!(body["verified"], true);
    }

    #[tokio::test]
    async fn webhooks_validate_razorpay_and_juspay_signatures() {
        let state = test_state();
        let raw = br#"{"event":"payment.captured","amount":521900}"#;

        let rzp_sig = crypto::hmac_sha256_hex(raw, "rzp_wh_secret_456");
        let ok_resp = build_router(state.clone())
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/v1/payments/webhooks/razorpay")
                    .header("x-razorpay-signature", rzp_sig)
                    .body(Body::from(raw.as_slice()))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(ok_resp.status(), StatusCode::OK);

        let juspay_sig = crypto::hmac_sha256_hex(raw, "juspay_wh_secret_789");
        let jp_ok = build_router(state.clone())
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/v1/payments/webhooks/juspay")
                    .header("x-juspay-signature", juspay_sig)
                    .body(Body::from(raw.as_slice()))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(jp_ok.status(), StatusCode::OK);

        let bad = build_router(state)
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/v1/payments/webhooks/juspay")
                    .header("x-juspay-signature", "bad_sig")
                    .body(Body::from(raw.as_slice()))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(bad.status(), StatusCode::UNAUTHORIZED);
    }
}

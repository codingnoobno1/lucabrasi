use serde::{Deserialize, Serialize};

#[derive(Clone, Debug)]
pub struct GatewayConfig {
    pub default_provider: String,
    pub razorpay_key_id: String,
    pub razorpay_key_secret: String,
    pub razorpay_webhook_secret: String,
    pub hyperswitch_base_url: String,
    pub hyperswitch_api_key: String,
    pub juspay_webhook_secret: String,
    pub internal_shared_secret: String,
}

impl GatewayConfig {
    pub fn from_env() -> Self {
        Self {
            default_provider: std::env::var("PAYMENT_DEFAULT_PROVIDER")
                .unwrap_or_else(|_| "razorpay".to_string())
                .trim()
                .to_ascii_lowercase(),
            razorpay_key_id: std::env::var("RAZORPAY_KEY_ID").unwrap_or_default(),
            razorpay_key_secret: std::env::var("RAZORPAY_KEY_SECRET").unwrap_or_default(),
            razorpay_webhook_secret: std::env::var("RAZORPAY_WEBHOOK_SECRET").unwrap_or_default(),
            hyperswitch_base_url: std::env::var("HYPERSWITCH_BASE_URL")
                .unwrap_or_else(|_| "https://sandbox.hyperswitch.io".to_string()),
            hyperswitch_api_key: std::env::var("HYPERSWITCH_API_KEY").unwrap_or_default(),
            juspay_webhook_secret: std::env::var("JUSPAY_WEBHOOK_SECRET").unwrap_or_default(),
            internal_shared_secret: std::env::var("INTERNAL_SHARED_SECRET").unwrap_or_default(),
        }
    }

    pub fn razorpay_configured(&self) -> bool {
        !self.razorpay_key_id.trim().is_empty() && !self.razorpay_key_secret.trim().is_empty()
    }

    pub fn juspay_configured(&self) -> bool {
        !self.hyperswitch_api_key.trim().is_empty()
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CreateIntentRequest {
    pub order_code: String,
    pub amount_paise: i64,
    #[serde(default = "default_currency")]
    pub currency: String,
    #[serde(default)]
    pub provider: Option<String>,
}

fn default_currency() -> String {
    "INR".to_string()
}

#[derive(Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CreateIntentResponse {
    pub configured: bool,
    pub provider: String,
    pub key_id: String,
    pub provider_order_id: Option<String>,
    pub amount_paise: i64,
    pub currency: String,
    pub message: String,
}

pub async fn create_provider_intent(
    client: &reqwest::Client,
    cfg: &GatewayConfig,
    req: &CreateIntentRequest,
) -> Result<CreateIntentResponse, String> {
    let provider = req
        .provider
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(&cfg.default_provider)
        .to_ascii_lowercase();

    match provider.as_str() {
        "juspay" | "hyperswitch" | "juspay-hyperswitch" => {
            if !cfg.juspay_configured() {
                return Ok(CreateIntentResponse {
                    configured: false,
                    provider: "juspay-hyperswitch".to_string(),
                    key_id: String::new(),
                    provider_order_id: None,
                    amount_paise: req.amount_paise,
                    currency: req.currency.clone(),
                    message: "Juspay/Hyperswitch API key is not configured yet.".to_string(),
                });
            }
            let url = format!("{}/payments", cfg.hyperswitch_base_url.trim_end_matches('/'));
            let body = serde_json::json!({
                "amount": req.amount_paise,
                "currency": req.currency,
                "confirm": false,
                "capture_method": "automatic",
                "metadata": { "order_code": req.order_code }
            });
            let resp = client
                .post(url)
                .header("api-key", &cfg.hyperswitch_api_key)
                .json(&body)
                .send()
                .await
                .map_err(|e| format!("Hyperswitch network error: {e}"))?;

            if !resp.status().is_success() {
                return Err(format!("Hyperswitch rejected intent: HTTP {}", resp.status()));
            }
            let json: serde_json::Value = resp
                .json()
                .await
                .map_err(|e| format!("Invalid Hyperswitch JSON: {e}"))?;
            let payment_id = json
                .get("payment_id")
                .and_then(|v| v.as_str())
                .map(ToOwned::to_owned);
            Ok(CreateIntentResponse {
                configured: true,
                provider: "juspay-hyperswitch".to_string(),
                key_id: String::new(),
                provider_order_id: payment_id,
                amount_paise: req.amount_paise,
                currency: req.currency.clone(),
                message: "Created Juspay/Hyperswitch payment intent.".to_string(),
            })
        }
        _ => {
            if !cfg.razorpay_configured() {
                return Ok(CreateIntentResponse {
                    configured: false,
                    provider: "razorpay".to_string(),
                    key_id: String::new(),
                    provider_order_id: None,
                    amount_paise: req.amount_paise,
                    currency: req.currency.clone(),
                    message: "Razorpay keys are not configured yet.".to_string(),
                });
            }
            let body = serde_json::json!({
                "amount": req.amount_paise,
                "currency": req.currency,
                "receipt": req.order_code,
                "payment_capture": 1
            });
            let resp = client
                .post("https://api.razorpay.com/v1/orders")
                .basic_auth(&cfg.razorpay_key_id, Some(&cfg.razorpay_key_secret))
                .json(&body)
                .send()
                .await
                .map_err(|e| format!("Razorpay network error: {e}"))?;

            if !resp.status().is_success() {
                return Err(format!("Razorpay rejected order: HTTP {}", resp.status()));
            }
            let json: serde_json::Value = resp
                .json()
                .await
                .map_err(|e| format!("Invalid Razorpay JSON: {e}"))?;
            let order_id = json
                .get("id")
                .and_then(|v| v.as_str())
                .map(ToOwned::to_owned);
            Ok(CreateIntentResponse {
                configured: true,
                provider: "razorpay".to_string(),
                key_id: cfg.razorpay_key_id.clone(),
                provider_order_id: order_id,
                amount_paise: req.amount_paise,
                currency: req.currency.clone(),
                message: "Created Razorpay payment order via Rust payment switch.".to_string(),
            })
        }
    }
}

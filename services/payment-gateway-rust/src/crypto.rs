use hmac::{Hmac, Mac};
use sha2::Sha256;
use subtle::ConstantTimeEq;

type HmacSha256 = Hmac<Sha256>;

/// Computes lowercase hex HMAC-SHA256 for Razorpay / Juspay payment and webhook verification.
pub fn hmac_sha256_hex(payload: &[u8], secret: &str) -> String {
    let mut mac =
        HmacSha256::new_from_slice(secret.as_bytes()).expect("HMAC accepts keys of any length");
    mac.update(payload);
    hex::encode(mac.finalize().into_bytes())
}

/// Constant-time comparison of two UTF-8 strings (resists timing side-channel attacks).
pub fn constant_time_equals(expected: &str, supplied: &str) -> bool {
    if expected.len() != supplied.len() {
        return false;
    }
    bool::from(expected.as_bytes().ct_eq(supplied.as_bytes()))
}

/// Verifies a hex HMAC-SHA256 signature in constant time (case-insensitive hex).
pub fn verify_hmac_sha256(payload: &[u8], secret: &str, supplied_signature: &str) -> bool {
    if secret.is_empty() || supplied_signature.trim().is_empty() {
        return false;
    }
    let expected = hmac_sha256_hex(payload, secret);
    let normalized = supplied_signature.trim().to_ascii_lowercase();
    constant_time_equals(&expected, &normalized)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn verifies_valid_and_rejects_tampered_hmac() {
        let payload = b"order_ABC123|pay_XYZ789";
        let secret = "test_secret_key";
        let sig = hmac_sha256_hex(payload, secret);
        assert!(verify_hmac_sha256(payload, secret, &sig));
        assert!(verify_hmac_sha256(payload, secret, &sig.to_uppercase()));
        assert!(!verify_hmac_sha256(payload, secret, "deadbeef"));
        assert!(!verify_hmac_sha256(b"tampered", secret, &sig));
        assert!(!verify_hmac_sha256(payload, "", &sig));
    }
}

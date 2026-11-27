package com.lucabrasi.backend.payments

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

data class RustIntentResult(
    val configured: Boolean,
    val provider: String,
    val keyId: String,
    val providerOrderId: String?,
    val amountPaise: Long,
    val currency: String,
    val message: String
)

/**
 * Kotlin client bridging Spring Boot with the standalone Rust Payment Gateway microservice
 * (services/payment-gateway-rust). Flip PAYMENT_GATEWAY_MODE=rust at any time to shift
 * payment order creation and HMAC verification to the Rust engine without changing callers.
 */
@Service
class RustPaymentGatewayClient(
    private val objectMapper: ObjectMapper,
    @Value("\${app.payments.mode:embedded}") private val mode: String,
    @Value("\${app.payments.rust-url:http://payment-gateway-rust:8090}") private val rustBaseUrl: String,
    @Value("\${app.payments.internal-token:}") private val internalToken: String
) {
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    fun isRustMode(): Boolean = mode.trim().equals("rust", ignoreCase = true)

    fun activeModeLabel(): String = if (isRustMode()) "rust-payment-gateway" else "embedded-spring"

    fun checkHealth(): Boolean = runCatching {
        val req = HttpRequest.newBuilder()
            .uri(URI.create("${cleanBaseUrl()}/health"))
            .timeout(Duration.ofSeconds(4))
            .GET()
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
        resp.statusCode() in 200..299 && objectMapper.readTree(resp.body()).path("status").asText() == "UP"
    }.getOrDefault(false)

    fun createIntent(orderCode: String, amountPaise: Long, provider: String? = null): RustIntentResult {
        val payload = linkedMapOf<String, Any>(
            "orderCode" to orderCode,
            "amountPaise" to amountPaise,
            "currency" to "INR"
        )
        if (!provider.isNullOrBlank()) {
            payload["provider"] = provider
        }
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("${cleanBaseUrl()}/v1/payments/intents"))
            .timeout(Duration.ofSeconds(12))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
        applyInternalHeader(builder)

        val resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() !in 200..299) {
            throw IllegalStateException("Rust payment gateway returned HTTP ${resp.statusCode()}")
        }
        val json = objectMapper.readTree(resp.body())
        return RustIntentResult(
            configured = json.path("configured").asBoolean(false),
            provider = json.path("provider").asText("razorpay"),
            keyId = json.path("keyId").asText(""),
            providerOrderId = json.path("providerOrderId").takeIf { !it.isMissingNode && !it.isNull }?.asText(),
            amountPaise = json.path("amountPaise").asLong(amountPaise),
            currency = json.path("currency").asText("INR"),
            message = json.path("message").asText("")
        )
    }

    fun verifyCheckoutSignature(orderId: String, paymentId: String, signature: String): Boolean = runCatching {
        val body = objectMapper.writeValueAsString(
            mapOf(
                "razorpayOrderId" to orderId,
                "razorpayPaymentId" to paymentId,
                "razorpaySignature" to signature
            )
        )
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("${cleanBaseUrl()}/v1/payments/verify"))
            .timeout(Duration.ofSeconds(8))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        applyInternalHeader(builder)

        val resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        resp.statusCode() in 200..299 && objectMapper.readTree(resp.body()).path("verified").asBoolean(false)
    }.getOrDefault(false)

    fun verifyRazorpayWebhook(rawPayload: String, signature: String): Boolean = runCatching {
        val req = HttpRequest.newBuilder()
            .uri(URI.create("${cleanBaseUrl()}/v1/payments/webhooks/razorpay"))
            .timeout(Duration.ofSeconds(8))
            .header("Content-Type", "application/json")
            .header("X-Razorpay-Signature", signature)
            .POST(HttpRequest.BodyPublishers.ofString(rawPayload))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
        resp.statusCode() in 200..299 && objectMapper.readTree(resp.body()).path("accepted").asBoolean(false)
    }.getOrDefault(false)

    private fun cleanBaseUrl(): String = rustBaseUrl.trimEnd('/')

    private fun applyInternalHeader(builder: HttpRequest.Builder) {
        if (internalToken.isNotBlank()) {
            builder.header("X-Internal-Gateway-Token", internalToken.trim())
        }
    }
}

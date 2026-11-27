package com.lucabrasi.backend

import com.fasterxml.jackson.databind.ObjectMapper
import com.lucabrasi.backend.payments.RustPaymentGatewayClient
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress

class RustGatewayClientTest {

    @Test
    fun `kotlin client delegates health, intent, checkout verify, and webhook verify to rust gateway`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/health") { ex ->
                val body = """{"status":"UP","engine":"rust-axum"}""".toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/v1/payments/intents") { ex ->
                val token = ex.requestHeaders.getFirst("X-Internal-Gateway-Token")
                val code = if (token == "secret-token") 200 else 401
                val body = """{"configured":true,"provider":"razorpay","keyId":"rzp_test","providerOrderId":"order_rust_01","amountPaise":521900,"currency":"INR","message":"ok"}""".toByteArray()
                ex.sendResponseHeaders(code, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/v1/payments/verify") { ex ->
                val body = """{"verified":true,"engine":"rust-constant-time-hmac"}""".toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/v1/payments/webhooks/razorpay") { ex ->
                val sig = ex.requestHeaders.getFirst("X-Razorpay-Signature")
                val ok = sig == "valid-sig"
                val body = """{"accepted":$ok,"provider":"razorpay"}""".toByteArray()
                ex.sendResponseHeaders(if (ok) 200 else 401, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.start()

            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = RustPaymentGatewayClient(
                objectMapper = ObjectMapper(),
                mode = "rust",
                rustBaseUrl = baseUrl,
                internalToken = "secret-token"
            )

            assertTrue(client.isRustMode())
            assertEquals("rust-payment-gateway", client.activeModeLabel())
            assertTrue(client.checkHealth())

            val intent = client.createIntent("LBI-2026-TEST01", 521900, "razorpay")
            assertTrue(intent.configured)
            assertEquals("order_rust_01", intent.providerOrderId)

            assertTrue(client.verifyCheckoutSignature("order_rust_01", "pay_01", "abc"))
            assertTrue(client.verifyRazorpayWebhook("""{"event":"payment.captured"}""", "valid-sig"))
            assertFalse(client.verifyRazorpayWebhook("""{"event":"payment.captured"}""", "bad-sig"))
        } finally {
            server.stop(0)
        }
    }
}

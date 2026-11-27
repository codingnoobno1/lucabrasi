package com.lucabrasi.backend.platform

import com.lucabrasi.backend.payments.RustPaymentGatewayClient
import com.lucabrasi.backend.service.RazorpayGatewayService
import com.lucabrasi.backend.service.StoreSettingsService
import org.springframework.stereotype.Service

data class PlatformRuntimeInfo(
    val service: String,
    val brandName: String,
    val ownerName: String,
    val activeThemeId: String,
    val kotlinEnabled: Boolean,
    val kotlinVersion: String,
    val javaVersion: String,
    val paymentGatewayMode: String,
    val razorpayConfigured: Boolean
)

/**
 * First Kotlin Spring service inside lucabrasi-backend.
 * Demonstrates seamless Kotlin <-> Java Spring DI interoperability so all future backend
 * modules can be authored cleanly in src/main/kotlin without rewriting existing Java code.
 */
@Service
class PlatformRuntimeService(
    private val storeSettingsService: StoreSettingsService,
    private val razorpayGatewayService: RazorpayGatewayService,
    private val rustPaymentGatewayClient: RustPaymentGatewayClient
) {
    fun currentRuntime(): PlatformRuntimeInfo {
        val settings = storeSettingsService.get()
        return PlatformRuntimeInfo(
            service = "lucabrasi-backend",
            brandName = settings.brandName ?: "Luca Brasi International",
            ownerName = settings.ownerName ?: "Tarun",
            activeThemeId = settings.activeThemeId ?: "royal-blue-prestige",
            kotlinEnabled = true,
            kotlinVersion = KotlinVersion.CURRENT.toString(),
            javaVersion = System.getProperty("java.version") ?: "21",
            paymentGatewayMode = rustPaymentGatewayClient.activeModeLabel(),
            razorpayConfigured = razorpayGatewayService.isConfigured()
        )
    }
}

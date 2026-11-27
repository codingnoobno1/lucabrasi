package com.lucabrasi.backend

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KotlinInteropTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun `kotlin controller and java service interop work seamlessly`() {
        mockMvc.perform(get("/api/v1/platform/runtime"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.kotlinEnabled").value(true))
            .andExpect(jsonPath("$.ownerName").value("Tarun"))
            .andExpect(jsonPath("$.service").value("lucabrasi-backend"))
            .andExpect(jsonPath("$.paymentGatewayMode").value("embedded-spring"))
    }
}

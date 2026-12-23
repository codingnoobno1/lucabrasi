package com.lucabrasi.backend.mobile;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public final class MobileDtos {
    private MobileDtos() { }

    public record LoginRequest(@NotBlank @Size(max = 180) String email, @NotBlank @Size(max = 200) String password,
                               @Size(max = 80) String deviceName) { }
    public record LoginResponse(String token, Instant expiresAt, String role, String name, String email) { }
    public record Me(String email, String role, String name, String partnerCode, String city, String pinCoverage,
                     Integer cashHeldRupees, Integer cashLimitRupees, Integer commissionPercent, Integer deliveriesCompleted) { }

    public record Item(String name, String size, String colour, int quantity, String image) { }

    /** What a rider needs on the doorstep. Never includes the delivery code or the customer's email. */
    public record Delivery(long id, String orderCode, String deliveryStatus, String fulfillmentStatus, String customerName,
                           String customerPhone, String address, String city, String pincode, String paymentStatus,
                           long cashToCollectRupees, long orderTotalRupees, boolean codeRequired, int codeAttemptsLeft,
                           String note, Instant createdAt, List<Item> items) { }

    public record StatusChange(@NotBlank String action, @Size(max = 500) String note) { }
    public record CompleteDelivery(@NotBlank @Size(min = 4, max = 6) String code,
                                   @Min(0) @Max(1_000_000) Integer cashCollectedRupees, @Size(max = 500) String note) { }

    public record HubOrder(long id, String orderCode, String fulfillmentStatus, String deliveryStatus, String customerName,
                           String city, String pincode, long totalRupees, Instant createdAt, List<Item> items) { }
    public record HubAction(@NotBlank String action) { }

    public record Error(String error, String message) { }
}

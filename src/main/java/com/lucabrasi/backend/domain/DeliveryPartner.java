package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "delivery_partners")
public class DeliveryPartner {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "partner_code", nullable = false, unique = true, length = 32)
    private String partnerCode;

    @Column(name = "full_name", nullable = false, length = 140)
    private String fullName;

    @Column(nullable = false, unique = true, length = 180)
    private String email;

    @Column(nullable = false, length = 30)
    private String phone;

    @Column(name = "vehicle_type", nullable = false, length = 40)
    private String vehicleType = "BIKE";

    @Column(name = "hub_city", nullable = false, length = 100)
    private String hubCity;

    @Column(name = "serviceable_pincodes", length = 500)
    private String serviceablePincodes;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(name = "cod_limit_rupees", nullable = false)
    private Integer codLimitRupees = 25000;

    @Column(name = "cod_collected_rupees", nullable = false)
    private Integer codCollectedRupees = 0;

    @Column(name = "deliveries_completed", nullable = false)
    private Integer deliveriesCompleted = 0;

    @Column(name = "max_active_orders", nullable = false)
    private Integer maxActiveOrders = 5;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getPartnerCode() { return partnerCode; }
    public void setPartnerCode(String partnerCode) { this.partnerCode = partnerCode; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getVehicleType() { return vehicleType; }
    public void setVehicleType(String vehicleType) { this.vehicleType = vehicleType; }
    public String getHubCity() { return hubCity; }
    public void setHubCity(String hubCity) { this.hubCity = hubCity; }
    public String getServiceablePincodes() { return serviceablePincodes; }
    public void setServiceablePincodes(String serviceablePincodes) { this.serviceablePincodes = serviceablePincodes; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public Integer getCodLimitRupees() { return codLimitRupees; }
    public void setCodLimitRupees(Integer codLimitRupees) { this.codLimitRupees = codLimitRupees; }
    public Integer getCodCollectedRupees() { return codCollectedRupees; }
    public void setCodCollectedRupees(Integer codCollectedRupees) { this.codCollectedRupees = codCollectedRupees; }
    public Integer getMaxActiveOrders() { return maxActiveOrders; }
    public void setMaxActiveOrders(Integer maxActiveOrders) { this.maxActiveOrders = maxActiveOrders; }
    public Integer getDeliveriesCompleted() { return deliveriesCompleted; }
    public void setDeliveriesCompleted(Integer deliveriesCompleted) { this.deliveriesCompleted = deliveriesCompleted; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}

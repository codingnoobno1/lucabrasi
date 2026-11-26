package com.lucabrasi.backend.config;

import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String publicBaseUrl = "http://localhost:8080";
    private String storefrontUrl = "http://localhost:3000";
    private String corsOrigins = "http://localhost:3000";
    private Media media = new Media();
    private Admin admin = new Admin();
    private Razorpay razorpay = new Razorpay();

    public List<String> getCorsOriginList() {
        return Arrays.stream(corsOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }
    public String getStorefrontUrl() { return storefrontUrl; }
    public void setStorefrontUrl(String storefrontUrl) { this.storefrontUrl = storefrontUrl; }
    public String getCorsOrigins() { return corsOrigins; }
    public void setCorsOrigins(String corsOrigins) { this.corsOrigins = corsOrigins; }
    public Media getMedia() { return media; }
    public void setMedia(Media media) { this.media = media; }
    public Admin getAdmin() { return admin; }
    public void setAdmin(Admin admin) { this.admin = admin; }
    public Razorpay getRazorpay() { return razorpay; }
    public void setRazorpay(Razorpay razorpay) { this.razorpay = razorpay; }

    public static class Media {
        private String storageDir = "./data/uploads";
        private long maxImageBytes = 10_485_760L;
        private long maxVideoBytes = 52_428_800L;

        public String getStorageDir() { return storageDir; }
        public void setStorageDir(String storageDir) { this.storageDir = storageDir; }
        public long getMaxImageBytes() { return maxImageBytes; }
        public void setMaxImageBytes(long maxImageBytes) { this.maxImageBytes = maxImageBytes; }
        public long getMaxVideoBytes() { return maxVideoBytes; }
        public void setMaxVideoBytes(long maxVideoBytes) { this.maxVideoBytes = maxVideoBytes; }
    }

    public static class Admin {
        private String bootstrapEmail = "admin@lucabrasiinternational.com";
        private String bootstrapName = "Store Administrator";
        private String bootstrapPassword = "ChangeMe@LucaBrasi2026!";

        public String getBootstrapEmail() { return bootstrapEmail; }
        public void setBootstrapEmail(String bootstrapEmail) { this.bootstrapEmail = bootstrapEmail; }
        public String getBootstrapName() { return bootstrapName; }
        public void setBootstrapName(String bootstrapName) { this.bootstrapName = bootstrapName; }
        public String getBootstrapPassword() { return bootstrapPassword; }
        public void setBootstrapPassword(String bootstrapPassword) { this.bootstrapPassword = bootstrapPassword; }
    }

    public static class Razorpay {
        private String keyId = "";
        private String keySecret = "";
        private String webhookSecret = "";

        public boolean isConfigured() {
            return keyId != null && !keyId.isBlank() && keySecret != null && !keySecret.isBlank();
        }

        public String getKeyId() { return keyId; }
        public void setKeyId(String keyId) { this.keyId = keyId; }
        public String getKeySecret() { return keySecret; }
        public void setKeySecret(String keySecret) { this.keySecret = keySecret; }
        public String getWebhookSecret() { return webhookSecret; }
        public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }
    }
}

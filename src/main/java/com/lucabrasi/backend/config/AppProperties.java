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
    private Paytm paytm = new Paytm();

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
    public Paytm getPaytm() { return paytm; }
    public void setPaytm(Paytm paytm) { this.paytm = paytm; }

    public static class Paytm {
        public enum Environment { STAGING, PRODUCTION }
        private boolean enabled;
        private Environment environment = Environment.STAGING;
        private String merchantId = "";
        private String merchantKey = "";
        private String websiteName = "";

        public boolean isConfigured() {
            return enabled && merchantId != null && merchantId.matches("[A-Za-z0-9]{1,64}")
                    && merchantKey != null && merchantKey.length() == 16;
        }
        public String checkoutBaseUrl() {
            return environment == Environment.PRODUCTION
                    ? "https://secure.paytmpayments.com" : "https://securestage.paytmpayments.com";
        }
        public String statusBaseUrl() {
            return environment == Environment.PRODUCTION
                    ? "https://securegw.paytmpayments.in" : "https://securegw-stage.paytmpayments.in";
        }
        public String resolvedWebsiteName() {
            return websiteName == null || websiteName.isBlank()
                    ? (environment == Environment.PRODUCTION ? "DEFAULT" : "WEBSTAGING") : websiteName;
        }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public Environment getEnvironment() { return environment; }
        public void setEnvironment(Environment environment) { this.environment = environment; }
        public String getMerchantId() { return merchantId; }
        public void setMerchantId(String merchantId) { this.merchantId = merchantId; }
        public String getMerchantKey() { return merchantKey; }
        public void setMerchantKey(String merchantKey) { this.merchantKey = merchantKey; }
        public String getWebsiteName() { return websiteName; }
        public void setWebsiteName(String websiteName) { this.websiteName = websiteName; }
    }

    public static class Media {
        private String provider = "local";
        private String storageDir = "./data/uploads";
        private long maxImageBytes = 10_485_760L;
        private long maxVideoBytes = 52_428_800L;
        private AzureBlob azure = new AzureBlob();

        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getStorageDir() { return storageDir; }
        public void setStorageDir(String storageDir) { this.storageDir = storageDir; }
        public long getMaxImageBytes() { return maxImageBytes; }
        public void setMaxImageBytes(long maxImageBytes) { this.maxImageBytes = maxImageBytes; }
        public long getMaxVideoBytes() { return maxVideoBytes; }
        public void setMaxVideoBytes(long maxVideoBytes) { this.maxVideoBytes = maxVideoBytes; }
        public AzureBlob getAzure() { return azure; }
        public void setAzure(AzureBlob azure) { this.azure = azure; }
    }

    public static class AzureBlob {
        private String accountName = "";
        private String endpoint = "";
        private String containerImages = "product-images";
        private String containerVideos = "product-videos";
        private String containerBanners = "promotional-banners";
        private String publicBaseUrl = "";

        public String resolvedEndpoint() {
            if (endpoint != null && !endpoint.isBlank()) return endpoint.replaceAll("/+$", "");
            if (accountName != null && !accountName.isBlank()) {
                return "https://" + accountName.trim() + ".blob.core.windows.net";
            }
            return "";
        }

        public String getAccountName() { return accountName; }
        public void setAccountName(String accountName) { this.accountName = accountName; }
        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
        public String getContainerImages() { return containerImages; }
        public void setContainerImages(String containerImages) { this.containerImages = containerImages; }
        public String getContainerVideos() { return containerVideos; }
        public void setContainerVideos(String containerVideos) { this.containerVideos = containerVideos; }
        public String getContainerBanners() { return containerBanners; }
        public void setContainerBanners(String containerBanners) { this.containerBanners = containerBanners; }
        public String getPublicBaseUrl() { return publicBaseUrl; }
        public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }
    }

    public static class Admin {
        private String bootstrapEmail = "admin@lucabrasiinternational.com";
        private String bootstrapName = "Store Administrator";
        private String bootstrapPassword = "ChangeMe@LucaBrasi2026!";
        private String totpSecret = "";
        private int loginMaxAttempts = 8;
        private int loginWindowMinutes = 15;

        public String getBootstrapEmail() { return bootstrapEmail; }
        public void setBootstrapEmail(String bootstrapEmail) { this.bootstrapEmail = bootstrapEmail; }
        public String getBootstrapName() { return bootstrapName; }
        public void setBootstrapName(String bootstrapName) { this.bootstrapName = bootstrapName; }
        public String getBootstrapPassword() { return bootstrapPassword; }
        public void setBootstrapPassword(String bootstrapPassword) { this.bootstrapPassword = bootstrapPassword; }
        public String getTotpSecret() { return totpSecret; }
        public void setTotpSecret(String totpSecret) { this.totpSecret = totpSecret; }
        public int getLoginMaxAttempts() { return loginMaxAttempts; }
        public void setLoginMaxAttempts(int loginMaxAttempts) { this.loginMaxAttempts = loginMaxAttempts; }
        public int getLoginWindowMinutes() { return loginWindowMinutes; }
        public void setLoginWindowMinutes(int loginWindowMinutes) { this.loginWindowMinutes = loginWindowMinutes; }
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

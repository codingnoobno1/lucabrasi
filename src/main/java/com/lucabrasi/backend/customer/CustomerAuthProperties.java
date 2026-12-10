package com.lucabrasi.backend.customer;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.customer-auth")
public class CustomerAuthProperties {
    private boolean enabled;
    private boolean secureCookie = true;
    private String otpSecret = "";
    private String smtpHost = "smtp.azurecomm.net";
    private int smtpPort = 587;
    private String smtpUsername = "";
    private String smtpPassword = "";
    private String fromAddress = "";
    private int maxEmailsPerHour = 10;
    public int getMaxEmailsPerHour() { return maxEmailsPerHour; }
    public void setMaxEmailsPerHour(int v) { maxEmailsPerHour = v; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { enabled = v; }
    public boolean isSecureCookie() { return secureCookie; }
    public void setSecureCookie(boolean v) { secureCookie = v; }
    public String getOtpSecret() { return otpSecret; }
    public void setOtpSecret(String v) { otpSecret = v; }
    public String getSmtpHost() { return smtpHost; }
    public void setSmtpHost(String v) { smtpHost = v; }
    public int getSmtpPort() { return smtpPort; }
    public void setSmtpPort(int v) { smtpPort = v; }
    public String getSmtpUsername() { return smtpUsername; }
    public void setSmtpUsername(String v) { smtpUsername = v; }
    public String getSmtpPassword() { return smtpPassword; }
    public void setSmtpPassword(String v) { smtpPassword = v; }
    public String getFromAddress() { return fromAddress; }
    public void setFromAddress(String v) { fromAddress = v; }
}

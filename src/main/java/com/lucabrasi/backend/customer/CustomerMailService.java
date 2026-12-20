package com.lucabrasi.backend.customer;

import java.nio.charset.StandardCharsets;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Service
public class CustomerMailService {
    private final CustomerAuthProperties properties;
    private final OutgoingMailBudget budget;
    public CustomerMailService(CustomerAuthProperties properties,OutgoingMailBudget budget) { this.properties = properties; this.budget=budget; }
    private JavaMailSenderImpl smtpSender() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(properties.getSmtpHost());
        sender.setPort(properties.getSmtpPort());
        sender.setUsername(properties.getSmtpUsername());
        sender.setPassword(properties.getSmtpPassword());
        var options = sender.getJavaMailProperties();
        options.setProperty("mail.smtp.auth", "true");
        options.setProperty("mail.smtp.starttls.enable", "true");
        options.setProperty("mail.smtp.starttls.required", "true");
        options.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        options.setProperty("mail.smtp.connectiontimeout", "5000");
        options.setProperty("mail.smtp.timeout", "5000");
        options.setProperty("mail.smtp.writetimeout", "5000");
        return sender;
    }

    public boolean isConfigured() {
        return properties.getSmtpUsername() != null && !properties.getSmtpUsername().isBlank()
                && properties.getFromAddress() != null && !properties.getFromAddress().isBlank();
    }

    /** Plain-text email. Returns false, without throwing or logging details, when it could not be sent. */
    public boolean sendPlain(String email, String subject, String text) {
        if (!isConfigured()) return false;
        if (!budget.acquire(false)) return false;
        try {
            JavaMailSenderImpl sender = smtpSender();
            var mail = sender.createMimeMessage();
            var helper = new MimeMessageHelper(mail, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.getFromAddress(), "Luca Brasi International");
            helper.setTo(email);
            helper.setSubject(subject);
            helper.setText(text);
            sender.send(mail);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    /** Returns false, without throwing, when the code could not be emailed. */
    public boolean sendDeliveryCode(String email, String orderCode, String code) {
        if (properties.getSmtpUsername() == null || properties.getSmtpUsername().isBlank()
                || properties.getFromAddress() == null || properties.getFromAddress().isBlank()) return false;
        if (!budget.acquire(false)) return false;
        try {
            JavaMailSenderImpl sender = smtpSender();
            var mail = sender.createMimeMessage();
            var helper = new MimeMessageHelper(mail, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.getFromAddress(), "Luca Brasi International");
            helper.setTo(email);
            helper.setSubject("Delivery code for order " + orderCode);
            helper.setText("Your delivery code for order " + orderCode + " is " + code
                    + ". Give it to the delivery partner only after you receive your parcel.");
            sender.send(mail);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    public void sendCode(String email, String code) {
        if (!budget.acquire(true)) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Email is busy. Please try again shortly.");
        JavaMailSenderImpl sender = smtpSender();
        try {
            var mail = sender.createMimeMessage();
            var helper = new MimeMessageHelper(mail, true, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.getFromAddress(), "Luca Brasi International");
            helper.setTo(email);
            String requestedAt=java.time.format.DateTimeFormatter.ofPattern("dd MMM uuuu HH:mm:ss 'UTC'",java.util.Locale.ENGLISH)
                    .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now());
            helper.setSubject("Luca Brasi email verification — " + requestedAt);
            helper.setText("Your Luca Brasi verification code is " + code
                    + ". Requested " + requestedAt + ". It expires in 10 minutes. Only the newest requested code works. Do not share this code. If you did not request it, ignore this email.",
                    "<div style='font-family:Arial,sans-serif;max-width:480px;margin:auto;padding:32px;color:#142d50'>"
                    + "<p style='letter-spacing:2px'>LUCA BRASI INTERNATIONAL</p><h1>Verify your email</h1>"
                    + "<p>Use this code to create your account or sign in:</p>"
                    + "<p style='font-family:monospace;font-size:32px;letter-spacing:3px;font-weight:bold'>" + code + "</p>"
                    + "<p>Requested " + requestedAt + ". This code expires in 10 minutes and can be used once. Only your newest requested code works.</p>"
                    + "<p>Never share your code. We will not ask for it by phone or message.</p>"
                    + "<p>If you did not request this, you can safely ignore this email.</p></div>");
            sender.send(mail);
        } catch (Exception ex) {
            // SMTP errors can contain addresses or credentials; never return or log provider details.
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Email could not be sent. Please try again later.");
        }
    }
}

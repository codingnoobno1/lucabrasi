package com.lucabrasi.backend.config;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Lightweight RFC 6238 TOTP (6-digit, 30s window, HMAC-SHA1) helper for optional Admin MFA without paid IdPs.
 */
public final class TotpUtil {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private TotpUtil() {}

    public static boolean verifyCode(String base32Secret, String suppliedCode) {
        if (base32Secret == null || base32Secret.isBlank() || suppliedCode == null || !suppliedCode.matches("^[0-9]{6}$")) {
            return false;
        }
        long step = Instant.now().getEpochSecond() / 30L;
        for (long delta = -1; delta <= 1; delta++) {
            if (generateCode(base32Secret, step + delta).equals(suppliedCode)) {
                return true;
            }
        }
        return false;
    }

    public static String generateCode(String base32Secret, long timeStep) {
        try {
            byte[] key = decodeBase32(base32Secret);
            byte[] data = ByteBuffer.allocate(8).putLong(timeStep).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binary % 1_000_000;
            return String.format("%06d", otp);
        } catch (Exception ex) {
            throw new IllegalStateException("TOTP calculation failed.", ex);
        }
    }

    private static byte[] decodeBase32(String input) {
        String cleaned = input.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z2-7]", "");
        int outLen = cleaned.length() * 5 / 8;
        byte[] out = new byte[outLen];
        int buffer = 0, bitsLeft = 0, idx = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            int val = BASE32_ALPHABET.indexOf(cleaned.charAt(i));
            if (val < 0) continue;
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8 && idx < outLen) {
                bitsLeft -= 8;
                out[idx++] = (byte) ((buffer >> bitsLeft) & 0xFF);
            }
        }
        return out;
    }
}

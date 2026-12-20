package com.lucabrasi.backend.customer;

import jakarta.validation.constraints.*;

public record CustomerRegistration(
        @NotBlank @Size(max=150) String fullName,
        @NotBlank @Pattern(regexp="(?:\\+91 ?)?[6-9][0-9]{9}") String phone,
        @NotBlank @Size(min=12,max=72) String password,
        @NotBlank @Size(max=72) String confirmPassword,
        @NotBlank @Size(min=8,max=500) String address,
        @NotBlank @Size(min=2,max=80) String city,
        @NotBlank @Size(min=2,max=80) String state,
        @NotBlank @Pattern(regexp="[1-9][0-9]{5}") String pincode,
        @Size(max=160) String landmark) {
    // Never expose registration credentials through incidental record logging.
    @Override public String toString() { return "CustomerRegistration[redacted]"; }
}

package com.freeutils.homeautomation.dto;

import jakarta.validation.constraints.NotBlank;

public class LoginRequest {
    /** Accepts the registered phone number or email address (Android sends phone). */
    @NotBlank(message = "Phone number or email is required")
    private String phone;

    @NotBlank(message = "Password is required")
    private String password;

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}

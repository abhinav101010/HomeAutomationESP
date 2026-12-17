package com.freeutils.homeautomation.dto;

public class AuthResponse {
    private String token;
    private Long userId;
    private String name;
    private String phone;
    private String email;

    public AuthResponse(String token, Long userId, String name, String phone, String email) {
        this.token = token;
        this.userId = userId;
        this.name = name;
        this.phone = phone;
        this.email = email;
    }

    public String getToken() { return token; }
    public Long getUserId() { return userId; }
    public String getName() { return name; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }
}

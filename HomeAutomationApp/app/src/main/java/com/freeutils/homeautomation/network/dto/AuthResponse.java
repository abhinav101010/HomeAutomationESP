package com.freeutils.homeautomation.network.dto;

public class AuthResponse {
    private String token;
    private Long userId;
    private String name;
    private String phone;
    private String email;

    public String getToken() { return token; }
    public Long getUserId() { return userId; }
    public String getName() { return name; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }
}

package com.freeutils.homeautomation.network.dto;

public class RegisterRequest {
    private final String name;
    private final String phone;
    private final String email;
    private final String password;

    public RegisterRequest(String name, String phone, String email, String password) {
        this.name = name;
        this.phone = phone;
        this.email = email;
        this.password = password;
    }
}

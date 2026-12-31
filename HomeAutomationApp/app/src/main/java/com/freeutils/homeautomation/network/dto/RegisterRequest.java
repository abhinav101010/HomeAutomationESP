package com.freeutils.homeautomation.network.dto;

import com.google.gson.annotations.SerializedName;

public class RegisterRequest {
    @SerializedName("name")
    private final String name;
    @SerializedName("phone")
    private final String phone;
    @SerializedName("email")
    private final String email;
    @SerializedName("password")
    private final String password;

    public RegisterRequest(String name, String phone, String email, String password) {
        this.name = name;
        this.phone = phone;
        this.email = email;
        this.password = password;
    }
}

package com.freeutils.homeautomation.network.dto;

import com.google.gson.annotations.SerializedName;

public class DeleteAccountRequest {
    @SerializedName("password")
    private final String password;

    public DeleteAccountRequest(String password) {
        this.password = password;
    }

    public String getPassword() { return password; }
}

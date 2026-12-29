package com.freeutils.homeautomation.network.dto;

public class DeleteAccountRequest {
    private final String password;

    public DeleteAccountRequest(String password) {
        this.password = password;
    }

    public String getPassword() { return password; }
}

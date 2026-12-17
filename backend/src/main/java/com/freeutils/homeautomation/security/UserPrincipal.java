package com.freeutils.homeautomation.security;

public class UserPrincipal {
    private final Long id;
    private final String phone;
    private final String name;

    public UserPrincipal(Long id, String phone, String name) {
        this.id = id;
        this.phone = phone;
        this.name = name;
    }

    public Long getId() { return id; }
    public String getPhone() { return phone; }
    public String getName() { return name; }
}

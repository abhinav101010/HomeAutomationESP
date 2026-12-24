package com.freeutils.homeautomation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "hae_users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "u_id")
    private Long id;

    @Column(name = "u_name", nullable = false)
    private String name;

    @Column(name = "u_phone", nullable = false, unique = true)
    private String phone;

    @Column(name = "u_mail", nullable = false, unique = true)
    private String email;

    @Column(name = "u_pass", nullable = false)
    private String password;

    @Column(name = "u_devices", columnDefinition = "TEXT")
    private String devices;

    /** Incremented on logout to invalidate previously issued JWTs. */
    @Column(name = "u_token_version", nullable = false, columnDefinition = "BIGINT DEFAULT 0")
    private Long tokenVersion = 0L;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getDevices() { return devices; }
    public void setDevices(String devices) { this.devices = devices; }
    public Long getTokenVersion() { return tokenVersion; }
    public void setTokenVersion(Long tokenVersion) { this.tokenVersion = tokenVersion; }
}

package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.AuthResponse;
import com.freeutils.homeautomation.dto.DeleteAccountRequest;
import com.freeutils.homeautomation.dto.LoginRequest;
import com.freeutils.homeautomation.dto.RegisterRequest;
import com.freeutils.homeautomation.security.UserPrincipal;
import com.freeutils.homeautomation.service.AccountDeletionService;
import com.freeutils.homeautomation.service.AuthService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AccountDeletionService accountDeletionService;

    public AuthController(AuthService authService, AccountDeletionService accountDeletionService) {
        this.authService = authService;
        this.accountDeletionService = accountDeletionService;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<Void>> register(@Valid @RequestBody RegisterRequest request) {
        authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Registration successful", null));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(ApiResponse.ok("Login successful", response));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new BadCredentialsException("Logout requires authentication");
        }
        authService.logout(principal.getId());
        return ResponseEntity.ok(ApiResponse.ok("Logout successful", null));
    }

    @DeleteMapping("/account")
    public ResponseEntity<ApiResponse<Void>> deleteAccount(@AuthenticationPrincipal UserPrincipal principal,
                                                           @Valid @RequestBody DeleteAccountRequest request) {
        if (principal == null || principal.getId() == null) {
            throw new BadCredentialsException("Authentication required");
        }
        accountDeletionService.deleteAccount(principal.getId(), request.getPassword());
        return ResponseEntity.ok(ApiResponse.ok("Your account and associated data have been permanently deleted.", null));
    }
}

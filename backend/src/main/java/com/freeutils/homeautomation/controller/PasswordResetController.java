package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.ChangePasswordRequest;
import com.freeutils.homeautomation.dto.ForgotPasswordRequest;
import com.freeutils.homeautomation.dto.ResetPasswordRequest;
import com.freeutils.homeautomation.security.UserPrincipal;
import com.freeutils.homeautomation.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request,
                                                            HttpServletRequest httpRequest) {
        passwordResetService.forgotPassword(request, httpRequest);
        // Always generic (no account enumeration).
        return ResponseEntity.ok(ApiResponse.ok(PasswordResetService.genericForgotResponse(), null));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(@Valid @RequestBody ResetPasswordRequest request,
                                                           HttpServletRequest httpRequest) {
        passwordResetService.resetPassword(request, httpRequest);
        return ResponseEntity.ok(ApiResponse.ok("Password has been reset successfully. Please log in with your new password.", null));
    }

    @PostMapping("/change-password")
    public ResponseEntity<ApiResponse<Void>> changePassword(@AuthenticationPrincipal UserPrincipal principal,
                                                            @Valid @RequestBody ChangePasswordRequest request) {
        if (principal == null) {
            throw new BadCredentialsException("Authentication required");
        }
        passwordResetService.changePassword(principal.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok("Password changed successfully. Please log in again.", null));
    }
}

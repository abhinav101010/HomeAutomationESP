package com.freeutils.homeautomation.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the password reset page at a stable URL used by emailed reset links.
 * The actual reset is performed by POST /api/auth/reset-password.
 */
@Controller
public class ResetPasswordPageController {

    @GetMapping("/reset-password")
    public String resetPasswordPage() {
        return "forward:/reset-password.html";
    }
}

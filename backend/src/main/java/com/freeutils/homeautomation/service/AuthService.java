package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.AuthResponse;
import com.freeutils.homeautomation.dto.LoginRequest;
import com.freeutils.homeautomation.dto.RegisterRequest;
import com.freeutils.homeautomation.entity.User;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.repository.UserRepository;
import com.freeutils.homeautomation.security.JwtService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public void register(RegisterRequest request) {
        String phone = request.getPhone().trim();
        String email = request.getEmail().trim().toLowerCase();

        if (userRepository.existsByPhone(phone)) {
            throw new BadRequestException("Phone number is already registered");
        }
        if (userRepository.existsByEmail(email)) {
            throw new BadRequestException("Email is already registered");
        }

        User user = new User();
        user.setName(request.getName().trim());
        user.setPhone(phone);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setDevices("");
        userRepository.save(user);
    }

    public AuthResponse login(LoginRequest request) {
        String identifier = request.getPhone() == null ? "" : request.getPhone().trim();
        // Registered phone number or email; both are unique. Always use the same
        // generic failure for unknown accounts and wrong passwords.
        User user = (identifier.contains("@")
                ? userRepository.findByEmailIgnoreCase(identifier.toLowerCase(Locale.ROOT))
                : userRepository.findByPhone(identifier))
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new BadCredentialsException("Invalid credentials");
        }

        long tokenVersion = user.getTokenVersion() == null ? 0L : user.getTokenVersion();
        String token = jwtService.generateToken(user.getId(), user.getPhone(), tokenVersion);
        return new AuthResponse(token, user.getId(), user.getName(), user.getPhone(), user.getEmail());
    }

    /** Invalidates all previously issued tokens for this user by bumping the token version. */
    @Transactional
    public void logout(Long userId) {
        userRepository.findById(userId).ifPresent(user -> {
            long current = user.getTokenVersion() == null ? 0L : user.getTokenVersion();
            user.setTokenVersion(current + 1);
            userRepository.save(user);
        });
    }
}

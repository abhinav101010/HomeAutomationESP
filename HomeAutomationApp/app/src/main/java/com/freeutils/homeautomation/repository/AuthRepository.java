package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.model.User;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.network.ApiResponse;
import com.freeutils.homeautomation.network.ApiService;
import com.freeutils.homeautomation.network.RetrofitClient;
import com.freeutils.homeautomation.network.dto.AuthResponse;
import com.freeutils.homeautomation.network.dto.LoginRequest;
import com.freeutils.homeautomation.network.dto.RegisterRequest;
import com.freeutils.homeautomation.network.dto.ChangePasswordRequest;
import com.freeutils.homeautomation.network.dto.DeleteAccountRequest;
import com.freeutils.homeautomation.network.dto.ForgotPasswordRequest;
import com.freeutils.homeautomation.network.dto.ResetPasswordRequest;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class AuthRepository {

    private final ApiService apiService;
    private final SessionManager sessionManager;
    private final Gson gson = new Gson();

    public AuthRepository(SessionManager sessionManager) {
        this.sessionManager = sessionManager;
        this.apiService = RetrofitClient.getApiService(sessionManager);
    }

    public void login(String phone, String password, ApiCallback<User> callback) {
        apiService.login(new LoginRequest(phone, password)).enqueue(new Callback<ApiResponse<AuthResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<AuthResponse>> call, Response<ApiResponse<AuthResponse>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<AuthResponse> body = response.body();
                    if (body != null && body.isSuccess() && body.getData() != null) {
                        AuthResponse data = body.getData();
                        String token = data.getToken();
                        if (token == null || token.trim().isEmpty()) {
                            callback.onError("Login failed: missing authentication token.");
                            return;
                        }
                        User user = new User(
                                data.getUserId() != null ? data.getUserId() : -1,
                                safe(data.getName()),
                                safe(data.getPhone()),
                                safe(data.getEmail())
                        );
                        sessionManager.saveSession(token, user);
                        callback.onSuccess(user);
                        return;
                    }
                    callback.onError(messageFromBody(body, "Login failed. Please try again."));
                    return;
                }
                callback.onError(messageFromError(response, "Login failed. Please check your credentials."));
            }

            @Override
            public void onFailure(Call<ApiResponse<AuthResponse>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void register(String name, String phone, String email, String password, ApiCallback<Void> callback) {
        apiService.register(new RegisterRequest(name, phone, email, password)).enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Void> body = response.body();
                    if (body != null && body.isSuccess()) {
                        callback.onSuccess(null);
                    } else {
                        callback.onError(messageFromBody(body, "Registration failed. Please try again."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Registration failed. Please try again."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void forgotPassword(String email, ApiCallback<String> callback) {
        apiService.forgotPassword(new ForgotPasswordRequest(email)).enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Void> body = response.body();
                    callback.onSuccess(messageFromBody(body, "If an account with that email exists, a password reset link has been sent."));
                    return;
                }
                callback.onError(messageFromError(response, "Unable to process request. Please try again."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void resetPassword(String token, String newPassword, String confirmPassword, ApiCallback<String> callback) {
        apiService.resetPassword(new ResetPasswordRequest(token, newPassword, confirmPassword)).enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Void> body = response.body();
                    callback.onSuccess(messageFromBody(body, "Password has been reset successfully. Please log in."));
                    return;
                }
                callback.onError(messageFromError(response, "This password reset link is invalid or has expired."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void changePassword(String currentPassword, String newPassword, String confirmPassword, ApiCallback<String> callback) {
        apiService.changePassword(new ChangePasswordRequest(currentPassword, newPassword, confirmPassword)).enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Void> body = response.body();
                    callback.onSuccess(messageFromBody(body, "Password changed successfully. Please log in again."));
                    return;
                }
                callback.onError(messageFromError(response, "Unable to change password."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void logout() {
        // Best-effort server-side token revocation; local session is cleared regardless.
        try {
            apiService.logout().enqueue(new Callback<ApiResponse<Void>>() {
                @Override
                public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                    // No action needed; local session is already cleared.
                }

                @Override
                public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                    // Offline/failed logout still clears the local session.
                }
            });
        } catch (Exception ignored) {
            // Never block local logout on network/API errors.
        }
        sessionManager.clear();
    }

    /**
     * Permanently deletes the authenticated user's account and all server-side data.
     * Requires the current account password in the request body (never in URL/query).
     * Local session and local caches are only cleared when the server confirms success.
     */
    public void deleteAccount(String currentPassword, ApiCallback<String> callback) {
        apiService.deleteAccount(new DeleteAccountRequest(currentPassword))
                .enqueue(new Callback<ApiResponse<Void>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                        if (response.isSuccessful()) {
                            ApiResponse<Void> body = response.body();
                            if (body != null && body.isSuccess()) {
                                callback.onSuccess(messageFromBody(body,
                                        "Your account and associated data have been permanently deleted."));
                                return;
                            }
                            callback.onError(messageFromBody(body, "Account deletion failed. Please try again."));
                            return;
                        }
                        callback.onError(messageFromError(response, "Account deletion failed. Please try again."));
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                        callback.onError(networkMessage(t));
                    }
                });
    }

    private String messageFromBody(ApiResponse<?> body, String fallback) {
        if (body != null && body.getMessage() != null && !body.getMessage().trim().isEmpty()) {
            return body.getMessage();
        }
        return fallback;
    }

    private String messageFromError(Response<?> response, String fallback) {
        try {
            if (response.errorBody() != null) {
                String errorJson = response.errorBody().string();
                if (errorJson != null && !errorJson.trim().isEmpty()) {
                    ApiResponse<?> errorResponse = gson.fromJson(errorJson, ApiResponse.class);
                    if (errorResponse != null && errorResponse.getMessage() != null
                            && !errorResponse.getMessage().trim().isEmpty()) {
                        return errorResponse.getMessage();
                    }
                }
            }
        } catch (IOException | JsonSyntaxException ignored) {
            // Fall back to a generic message when the error body is missing/malformed.
        }

        if (response.code() == 401) {
            return "Unauthorized. Please login again.";
        }
        if (response.code() == 403) {
            return "Access denied.";
        }
        if (response.code() == 404) {
            return "Requested resource was not found.";
        }
        return fallback;
    }

    private String networkMessage(Throwable t) {
        if (t instanceof IOException) {
            String msg = t.getMessage();
            if (msg != null && msg.toLowerCase().contains("timeout")) {
                return "Request timed out. Please check your connection and try again.";
            }
            return "Network error. Please check your connection.";
        }
        return "Unexpected error. Please try again.";
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}

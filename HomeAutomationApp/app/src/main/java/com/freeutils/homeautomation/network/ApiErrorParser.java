package com.freeutils.homeautomation.network;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.IOException;

import retrofit2.Response;

/**
 * Safe API error/message extraction. Never throws on malformed/empty/non-JSON bodies
 * (including HTML proxy errors) and never logs response bodies or credentials.
 */
public final class ApiErrorParser {

    private ApiErrorParser() {
    }

    public static String messageFromBody(ApiResponse<?> body, String fallback) {
        if (body != null) {
            String message = body.getMessage();
            if (message != null && !message.trim().isEmpty()) {
                return message.trim();
            }
        }
        return fallback;
    }

    public static String messageFromError(Response<?> response, Gson gson, String fallback) {
        return messageFromError(response, gson, fallback, null, null, null);
    }

    public static String messageFromError(Response<?> response, Gson gson, String fallback,
                                          String unauthorizedMessage,
                                          String forbiddenMessage,
                                          String notFoundMessage) {
        ApiResponse<?> parsed = parseErrorBody(response, gson);
        String message = messageFromBody(parsed, null);
        if (message != null) {
            return message;
        }

        int code = response != null ? response.code() : -1;
        if (code == 401 && unauthorizedMessage != null) {
            return unauthorizedMessage;
        }
        if (code == 403 && forbiddenMessage != null) {
            return forbiddenMessage;
        }
        if (code == 404 && notFoundMessage != null) {
            return notFoundMessage;
        }
        if (code == 400) {
            return fallbackForCode(fallback, "Invalid request. Please check your input.");
        }
        if (code == 409) {
            return fallbackForCode(fallback, "Request conflicts with current state.");
        }
        if (code == 429) {
            return "Too many requests. Please wait and try again.";
        }
        if (code >= 500) {
            return "Server error. Please try again later.";
        }
        return fallback;
    }

    public static ApiResponse<?> parseErrorBody(Response<?> response, Gson gson) {
        if (response == null || response.errorBody() == null || gson == null) {
            return null;
        }
        try {
            String errorJson = response.errorBody().string();
            if (errorJson == null) {
                return null;
            }
            String trimmed = errorJson.trim();
            if (trimmed.isEmpty() || !(trimmed.startsWith("{") || trimmed.startsWith("["))) {
                return null;
            }
            Object parsed = gson.fromJson(trimmed, ApiResponse.class);
            if (parsed instanceof ApiResponse) {
                return (ApiResponse<?>) parsed;
            }
            return null;
        } catch (IOException | RuntimeException ignored) {
            // Malformed JSON, HTML error pages, unexpected payloads, or Gson reflection issues.
            return null;
        }
    }

    public static String networkMessage(Throwable t) {
        if (t instanceof java.net.SocketTimeoutException) {
            return "Request timed out. Please check your connection and try again.";
        }
        if (t instanceof java.net.UnknownHostException) {
            return "Cannot reach server. Please check your connection.";
        }
        if (t instanceof javax.net.ssl.SSLException) {
            return "Secure connection failed. Please try again.";
        }
        if (t instanceof IOException) {
            String msg = t.getMessage();
            if (msg != null && msg.toLowerCase().contains("timeout")) {
                return "Request timed out. Please check your connection and try again.";
            }
            return "Network error. Please check your connection.";
        }
        return "Unexpected error. Please try again.";
    }

    private static String fallbackForCode(String fallback, String codeFallback) {
        return (fallback == null || fallback.trim().isEmpty()) ? codeFallback : fallback;
    }
}

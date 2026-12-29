package com.freeutils.homeautomation.network;

import com.freeutils.homeautomation.util.SessionManager;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

public class AuthInterceptor implements Interceptor {

    private final SessionManager sessionManager;

    public AuthInterceptor(SessionManager sessionManager) {
        this.sessionManager = sessionManager;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request original = chain.request();
        String path = original.url().encodedPath();

        // Attach JWT to authenticated auth endpoints (logout, change-password, delete-account),
        // but not to public auth endpoints (login/register/forgot/reset).
        if (path.startsWith("/api/auth/")
                && !path.equals("/api/auth/logout")
                && !path.equals("/api/auth/change-password")
                && !path.equals("/api/auth/account")) {
            return chain.proceed(original);
        }

        String token = sessionManager.getToken();
        if (token == null || token.trim().isEmpty()) {
            return chain.proceed(original);
        }

        Request authenticated = original.newBuilder()
                .header("Authorization", "Bearer " + token)
                .build();
        return chain.proceed(authenticated);
    }
}

package com.freeutils.homeautomation.network;

import com.freeutils.homeautomation.BuildConfig;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public final class RetrofitClient {

    private static volatile ApiService apiService;
    private static volatile String cachedBaseUrl;

    private RetrofitClient() {
    }

    public static ApiService getApiService(SessionManager sessionManager) {
        String baseUrl = normalizeBaseUrl(BuildConfig.BASE_URL);
        if (apiService == null || !baseUrl.equals(cachedBaseUrl)) {
            synchronized (RetrofitClient.class) {
                if (apiService == null || !baseUrl.equals(cachedBaseUrl)) {
                    cachedBaseUrl = baseUrl;
                    apiService = buildRetrofit(baseUrl, sessionManager).create(ApiService.class);
                }
            }
        }
        return apiService;
    }

    private static Retrofit buildRetrofit(String baseUrl, SessionManager sessionManager) {
        HttpLoggingInterceptor loggingInterceptor = new HttpLoggingInterceptor();
        // BASIC never logs request/response bodies (passwords, tokens, device credentials).
        loggingInterceptor.setLevel(BuildConfig.DEBUG
                ? HttpLoggingInterceptor.Level.BASIC
                : HttpLoggingInterceptor.Level.NONE);
        OkHttpClient okHttpClient = new OkHttpClient.Builder()
                .addInterceptor(new AuthInterceptor(sessionManager))
                .addInterceptor(loggingInterceptor)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build();

        Gson gson = new GsonBuilder().create();

        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(okHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();
    }

    private static String normalizeBaseUrl(String configured) {
        String baseUrl = (configured == null || configured.trim().isEmpty())
                ? "http://10.0.2.2:8080/"
                : configured.trim();
        if (!baseUrl.endsWith("/")) {
            baseUrl = baseUrl + "/";
        }
        return baseUrl;
    }
}

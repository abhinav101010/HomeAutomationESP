package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.network.ApiResponse;
import com.freeutils.homeautomation.network.ApiService;
import com.freeutils.homeautomation.network.RetrofitClient;
import com.freeutils.homeautomation.network.dto.OtaStatusResponse;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Owner-facing OTA operations using the existing JWT-backed ApiService. */
public class OtaRepository {

    private final ApiService apiService;
    private final Gson gson = new Gson();

    public OtaRepository(SessionManager sessionManager) {
        this.apiService = RetrofitClient.getApiService(sessionManager);
    }

    public void getUpdates(ApiCallback<List<OtaStatusResponse>> callback) {
        apiService.getOtaUpdates().enqueue(new Callback<ApiResponse<List<OtaStatusResponse>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<OtaStatusResponse>>> call,
                                   Response<ApiResponse<List<OtaStatusResponse>>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<List<OtaStatusResponse>> body = response.body();
                    if (body != null && body.isSuccess()) {
                        List<OtaStatusResponse> updates = body.getData();
                        callback.onSuccess(updates != null ? updates : new ArrayList<>());
                    } else {
                        callback.onError(messageFromBody(body, "Failed to load update information."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to load update information."));
            }

            @Override
            public void onFailure(Call<ApiResponse<List<OtaStatusResponse>>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void approve(long deviceDbId, long jobId, ApiCallback<Void> callback) {
        enqueueAction(apiService.approveOtaUpdate(deviceDbId, jobId), callback, "Failed to approve update.");
    }

    public void postpone(long deviceDbId, long jobId, ApiCallback<Void> callback) {
        enqueueAction(apiService.postponeOtaUpdate(deviceDbId, jobId), callback, "Failed to postpone update.");
    }

    public void cancel(long deviceDbId, long jobId, ApiCallback<Void> callback) {
        enqueueAction(apiService.cancelOtaUpdate(deviceDbId, jobId), callback, "Failed to cancel update.");
    }

    private void enqueueAction(Call<ApiResponse<Void>> call, ApiCallback<Void> callback, String fallback) {
        call.enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Void> body = response.body();
                    if (body != null && body.isSuccess()) {
                        callback.onSuccess(null);
                    } else {
                        callback.onError(messageFromBody(body, fallback));
                    }
                    return;
                }
                callback.onError(messageFromError(response, fallback));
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
                ApiResponse<?> errorResponse = gson.fromJson(errorJson, ApiResponse.class);
                if (errorResponse != null && errorResponse.getMessage() != null
                        && !errorResponse.getMessage().trim().isEmpty()) {
                    return errorResponse.getMessage();
                }
            }
        } catch (IOException | JsonSyntaxException ignored) {
            // Fall through to status-based/default message.
        }
        if (response.code() == 401) return "Unauthorized. Please login again.";
        if (response.code() == 403) return "Access denied.";
        if (response.code() == 404) return "Update not found.";
        return fallback;
    }

    private String networkMessage(Throwable t) {
        if (t instanceof IOException) {
            String message = t.getMessage();
            if (message != null && message.toLowerCase().contains("timeout")) {
                return "Request timed out. Please check your connection and try again.";
            }
            return "Network error. Please check your connection.";
        }
        return "Unexpected error. Please try again.";
    }
}

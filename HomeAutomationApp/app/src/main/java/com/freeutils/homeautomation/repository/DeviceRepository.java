package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.network.ApiResponse;
import com.freeutils.homeautomation.network.ApiService;
import com.freeutils.homeautomation.network.RetrofitClient;
import com.freeutils.homeautomation.network.dto.DeviceRequest;
import com.freeutils.homeautomation.network.dto.DeviceStatusRequest;
import com.freeutils.homeautomation.network.dto.DeviceUpdateRequest;
import com.freeutils.homeautomation.network.dto.RelayCommandResult;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class DeviceRepository {

    private final ApiService apiService;
    private final Gson gson = new Gson();

    public DeviceRepository(SessionManager sessionManager) {
        this.apiService = RetrofitClient.getApiService(sessionManager);
    }

    public void getDevices(ApiCallback<List<Device>> callback) {
        apiService.getDevices().enqueue(new Callback<ApiResponse<List<Device>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<Device>>> call, Response<ApiResponse<List<Device>>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<List<Device>> body = response.body();
                    if (body != null && body.isSuccess()) {
                        List<Device> devices = body.getData();
                        callback.onSuccess(devices != null ? devices : new ArrayList<Device>());
                    } else {
                        callback.onError(messageFromBody(body, "Failed to load devices."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to load devices."));
            }

            @Override
            public void onFailure(Call<ApiResponse<List<Device>>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void addDevice(String name, String uniqueId, String ssid, String password, ApiCallback<Device> callback) {
        apiService.addDevice(new DeviceRequest(name, uniqueId, ssid, password)).enqueue(new Callback<ApiResponse<Device>>() {
            @Override
            public void onResponse(Call<ApiResponse<Device>> call, Response<ApiResponse<Device>> response) {
                handleDeviceResponse(response, callback, "Failed to add device.");
            }

            @Override
            public void onFailure(Call<ApiResponse<Device>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void updateDevice(long id, String name, String uniqueId, String ssid, String password, ApiCallback<Device> callback) {
        apiService.updateDevice(id, new DeviceUpdateRequest(name, uniqueId, ssid, password)).enqueue(new Callback<ApiResponse<Device>>() {
            @Override
            public void onResponse(Call<ApiResponse<Device>> call, Response<ApiResponse<Device>> response) {
                handleDeviceResponse(response, callback, "Failed to update device.");
            }

            @Override
            public void onFailure(Call<ApiResponse<Device>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void updateStatus(long id, String status, ApiCallback<Device> callback) {
        apiService.updateDeviceStatus(id, new DeviceStatusRequest(status)).enqueue(new Callback<ApiResponse<Device>>() {
            @Override
            public void onResponse(Call<ApiResponse<Device>> call, Response<ApiResponse<Device>> response) {
                handleDeviceResponse(response, callback, "Failed to update switch status.");
            }

            @Override
            public void onFailure(Call<ApiResponse<Device>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void sendRelayCommand(long id, int relay1Based, boolean on, ApiCallback<RelayCommandResult> callback) {
        apiService.sendRelayCommand(id, new com.freeutils.homeautomation.network.dto.RelayCommandRequest(relay1Based, on ? "ON" : "OFF"))
                .enqueue(new Callback<ApiResponse<Object>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<Object>> call, Response<ApiResponse<Object>> response) {
                        ApiResponse<Object> body = response.body();
                        ApiResponse<Object> errorBody = null;
                        RelayCommandResult result = toRelayResult(body);

                        // 202/502 carry data in errorBody; backend has already persisted desired status.
                        if (result == null && !response.isSuccessful()) {
                            errorBody = parsedErrorBody(response);
                            result = toRelayResult(errorBody);
                        }

                        // Any response carrying a valid 4-char status is authoritative locally,
                        // even when delivery was unconfirmed (202) or failed (502).
                        if (result != null && response.code() != 401 && response.code() != 403) {
                            callback.onSuccess(result);
                            return;
                        }

                        if (response.isSuccessful()) {
                            callback.onError(messageFromBody(body, "Failed to send relay command."));
                            return;
                        }
                        if (errorBody == null) {
                            errorBody = parsedErrorBody(response);
                        }
                        callback.onError(messageFromError(response, "Failed to send relay command."));
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<Object>> call, Throwable t) {
                        // No HTTP response: no authoritative status; caller should revert locally.
                        callback.onError(networkMessage(t));
                    }
                });
    }

    public void deleteDevice(long id, ApiCallback<Void> callback) {
        apiService.deleteDevice(id).enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Void> body = response.body();
                    if (body != null && body.isSuccess()) {
                        callback.onSuccess(null);
                    } else {
                        callback.onError(messageFromBody(body, "Failed to delete device."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to delete device."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    private void handleDeviceResponse(Response<ApiResponse<Device>> response, ApiCallback<Device> callback, String fallback) {
        if (response.isSuccessful()) {
            ApiResponse<Device> body = response.body();
            if (body != null && body.isSuccess() && body.getData() != null) {
                callback.onSuccess(body.getData());
            } else if (body != null && body.isSuccess()) {
                callback.onError("Server returned an empty response. Please try again.");
            } else {
                callback.onError(messageFromBody(body, fallback));
            }
            return;
        }
        callback.onError(messageFromError(response, fallback));
    }

    private boolean sentFlag(ApiResponse<Object> body) {
        Object data = body.getData();
        if (data instanceof java.util.Map) {
            Object sent = ((java.util.Map<?, ?>) data).get("sent");
            return Boolean.TRUE.equals(sent) || "true".equalsIgnoreCase(String.valueOf(sent));
        }
        return false;
    }

    private String messageForCommandResult(ApiResponse<Object> body, String fallback) {
        Object data = body.getData();
        if (data instanceof java.util.Map) {
            java.util.Map<?, ?> map = (java.util.Map<?, ?>) data;
            boolean queued = asBool(map.get("queued"));
            boolean deviceOnline = asBool(map.get("deviceOnline"));
            boolean sent = asBool(map.get("sent"));
            boolean acknowledged = asBool(map.get("acknowledged"));
            if (queued || !deviceOnline) {
                return "Saved. Device offline — will sync when it reconnects.";
            }
            if (sent && acknowledged) {
                return "Command sent to device.";
            }
            if (sent) {
                return "Command sent but not confirmed yet.";
            }
        }
        return messageFromBody(body, fallback);
    }

    private boolean asBool(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }

    /**
     * Parse the relay-command response payload into a {@link RelayCommandResult}.
     * Returns null when the payload carries no usable status (e.g. a plain
     * error message without device data).
     */
    private RelayCommandResult toRelayResult(ApiResponse<Object> response) {
        if (response == null) return null;
        Object data = response.getData();
        if (!(data instanceof Map)) return null;
        Map<?, ?> map = (Map<?, ?>) data;
        Object status = map.get("status");
        if (!(status instanceof String)) return null;
        String statusStr = String.valueOf(status);
        if (!statusStr.matches("[01]{4}")) return null;
        return new RelayCommandResult(
                response.getMessage(),
                statusStr,
                asBool(map.get("deviceOnline")),
                asBool(map.get("queued")),
                asBool(map.get("sent")),
                asBool(map.get("acknowledged")));
    }

    private ApiResponse<Object> parsedErrorBody(Response<?> response) {
        if (response == null || response.errorBody() == null) return null;
        try {
            String errorJson = response.errorBody().string();
            if (errorJson != null && !errorJson.trim().isEmpty()) {
                return gson.fromJson(errorJson, ApiResponse.class);
            }
        } catch (IOException | JsonSyntaxException ignored) {
            // Fall through to status-based/default message.
        }
        return null;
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
            // Fall through to status-based/default message.
        }

        if (response.code() == 401) {
            return "Unauthorized. Please login again.";
        }
        if (response.code() == 403) {
            return "Access denied.";
        }
        if (response.code() == 404) {
            return "Device not found.";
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
}

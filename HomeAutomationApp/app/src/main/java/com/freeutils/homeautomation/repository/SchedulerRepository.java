package com.freeutils.homeautomation.repository;

import com.freeutils.homeautomation.model.Scheduler;
import com.freeutils.homeautomation.model.SchedulerExecutionHistory;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.network.ApiResponse;
import com.freeutils.homeautomation.network.ApiService;
import com.freeutils.homeautomation.network.RetrofitClient;
import com.freeutils.homeautomation.network.dto.SchedulerReactivateRequest;
import com.freeutils.homeautomation.network.dto.SchedulerRequest;
import com.freeutils.homeautomation.network.dto.SchedulerStatusRequest;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class SchedulerRepository {

    private final ApiService apiService;
    private final Gson gson = new Gson();

    public SchedulerRepository(SessionManager sessionManager) {
        this.apiService = RetrofitClient.getApiService(sessionManager);
    }

    public void getSchedules(ApiCallback<List<Scheduler>> callback) {
        apiService.getSchedulers().enqueue(new Callback<ApiResponse<List<Scheduler>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<Scheduler>>> call,
                                   Response<ApiResponse<List<Scheduler>>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<List<Scheduler>> body = response.body();
                    if (body != null && body.isSuccess()) {
                        List<Scheduler> schedules = body.getData();
                        callback.onSuccess(schedules != null ? schedules : new ArrayList<Scheduler>());
                    } else {
                        callback.onError(messageFromBody(body, "Failed to load schedules."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to load schedules."));
            }

            @Override
            public void onFailure(Call<ApiResponse<List<Scheduler>>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void getScheduler(long id, ApiCallback<Scheduler> callback) {
        apiService.getScheduler(id).enqueue(new Callback<ApiResponse<Scheduler>>() {
            @Override
            public void onResponse(Call<ApiResponse<Scheduler>> call, Response<ApiResponse<Scheduler>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Scheduler> body = response.body();
                    if (body != null && body.isSuccess() && body.getData() != null) {
                        callback.onSuccess(body.getData());
                    } else {
                        callback.onError(messageFromBody(body, "Failed to load schedule."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to load schedule."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Scheduler>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void createScheduler(SchedulerRequest request, ApiCallback<Scheduler> callback) {
        apiService.createScheduler(request).enqueue(new Callback<ApiResponse<Scheduler>>() {
            @Override
            public void onResponse(Call<ApiResponse<Scheduler>> call, Response<ApiResponse<Scheduler>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Scheduler> body = response.body();
                    if (body != null && body.isSuccess() && body.getData() != null) {
                        callback.onSuccess(body.getData());
                    } else {
                        callback.onError(messageFromBody(body, "Failed to create schedule."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to create schedule."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Scheduler>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void updateScheduler(long id, SchedulerRequest request, ApiCallback<Scheduler> callback) {
        apiService.updateScheduler(id, request).enqueue(new Callback<ApiResponse<Scheduler>>() {
            @Override
            public void onResponse(Call<ApiResponse<Scheduler>> call, Response<ApiResponse<Scheduler>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Scheduler> body = response.body();
                    if (body != null && body.isSuccess() && body.getData() != null) {
                        callback.onSuccess(body.getData());
                    } else {
                        callback.onError(messageFromBody(body, "Failed to update schedule."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to update schedule."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Scheduler>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void deleteScheduler(long id, ApiCallback<Void> callback) {
        apiService.deleteScheduler(id).enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<Void> body = response.body();
                    if (body != null && body.isSuccess()) {
                        callback.onSuccess(null);
                    } else {
                        callback.onError(messageFromBody(body, "Failed to delete schedule."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to delete schedule."));
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                callback.onError(networkMessage(t));
            }
        });
    }

    public void setSchedulerEnabled(long id, boolean enabled, ApiCallback<Scheduler> callback) {
        apiService.setSchedulerEnabled(id, new SchedulerStatusRequest(enabled))
                .enqueue(new Callback<ApiResponse<Scheduler>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<Scheduler>> call, Response<ApiResponse<Scheduler>> response) {
                        if (response.isSuccessful()) {
                            ApiResponse<Scheduler> body = response.body();
                            if (body != null && body.isSuccess() && body.getData() != null) {
                                callback.onSuccess(body.getData());
                            } else {
                                callback.onError(messageFromBody(body, "Failed to update schedule."));
                            }
                            return;
                        }
                        callback.onError(messageFromError(response, "Failed to update schedule."));
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<Scheduler>> call, Throwable t) {
                        callback.onError(networkMessage(t));
                    }
                });
    }

    public void reactivateScheduler(long id, String date, String time, String timezone,
                                   ApiCallback<Scheduler> callback) {
        apiService.reactivateScheduler(id, new SchedulerReactivateRequest(date, time, timezone))
                .enqueue(new Callback<ApiResponse<Scheduler>>() {
                    @Override
                    public void onResponse(Call<ApiResponse<Scheduler>> call, Response<ApiResponse<Scheduler>> response) {
                        if (response.isSuccessful()) {
                            ApiResponse<Scheduler> body = response.body();
                            if (body != null && body.isSuccess() && body.getData() != null) {
                                callback.onSuccess(body.getData());
                            } else {
                                callback.onError(messageFromBody(body, "Failed to reactivate schedule."));
                            }
                            return;
                        }
                        callback.onError(messageFromError(response, "Failed to reactivate schedule."));
                    }

                    @Override
                    public void onFailure(Call<ApiResponse<Scheduler>> call, Throwable t) {
                        callback.onError(networkMessage(t));
                    }
                });
    }

    public void getSchedulerHistory(long id, ApiCallback<List<SchedulerExecutionHistory>> callback) {
        apiService.getSchedulerHistory(id).enqueue(new Callback<ApiResponse<List<SchedulerExecutionHistory>>>() {
            @Override
            public void onResponse(Call<ApiResponse<List<SchedulerExecutionHistory>>> call,
                                   Response<ApiResponse<List<SchedulerExecutionHistory>>> response) {
                if (response.isSuccessful()) {
                    ApiResponse<List<SchedulerExecutionHistory>> body = response.body();
                    if (body != null && body.isSuccess()) {
                        List<SchedulerExecutionHistory> history = body.getData();
                        callback.onSuccess(history != null ? history : new ArrayList<SchedulerExecutionHistory>());
                    } else {
                        callback.onError(messageFromBody(body, "Failed to load history."));
                    }
                    return;
                }
                callback.onError(messageFromError(response, "Failed to load history."));
            }

            @Override
            public void onFailure(Call<ApiResponse<List<SchedulerExecutionHistory>>> call, Throwable t) {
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
            // Fall through to status-based/default message.
        }

        if (response.code() == 401) {
            return "Unauthorized. Please login again.";
        }
        if (response.code() == 403) {
            return "Access denied.";
        }
        if (response.code() == 404) {
            return "Schedule not found.";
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
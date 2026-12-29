package com.freeutils.homeautomation.network;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.model.Scheduler;
import com.freeutils.homeautomation.model.SchedulerExecutionHistory;
import com.freeutils.homeautomation.network.dto.AuthResponse;
import com.freeutils.homeautomation.network.dto.DeviceRequest;
import com.freeutils.homeautomation.network.dto.DeviceStatusRequest;
import com.freeutils.homeautomation.network.dto.DeviceUpdateRequest;
import com.freeutils.homeautomation.network.dto.LoginRequest;
import com.freeutils.homeautomation.network.dto.RegisterRequest;
import com.freeutils.homeautomation.network.dto.SchedulerReactivateRequest;
import com.freeutils.homeautomation.network.dto.SchedulerRequest;
import com.freeutils.homeautomation.network.dto.SchedulerStatusRequest;

import com.freeutils.homeautomation.network.dto.ChangePasswordRequest;
import com.freeutils.homeautomation.network.dto.DeleteAccountRequest;
import com.freeutils.homeautomation.network.dto.ForgotPasswordRequest;
import com.freeutils.homeautomation.network.dto.ResetPasswordRequest;

import java.util.List;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.HTTP;
import retrofit2.http.PUT;
import retrofit2.http.Path;

public interface ApiService {

    @POST("api/auth/register")
    Call<ApiResponse<Void>> register(@Body RegisterRequest request);

    @POST("api/auth/login")
    Call<ApiResponse<AuthResponse>> login(@Body LoginRequest request);

    @POST("api/auth/logout")
    Call<ApiResponse<Void>> logout();

    @HTTP(method = "DELETE", path = "api/auth/account", hasBody = true)
    Call<ApiResponse<Void>> deleteAccount(@Body DeleteAccountRequest request);

    @POST("api/auth/forgot-password")
    Call<ApiResponse<Void>> forgotPassword(@Body ForgotPasswordRequest request);

    @POST("api/auth/reset-password")
    Call<ApiResponse<Void>> resetPassword(@Body ResetPasswordRequest request);

    @POST("api/auth/change-password")
    Call<ApiResponse<Void>> changePassword(@Body ChangePasswordRequest request);

    @POST("api/devices")
    Call<ApiResponse<Device>> addDevice(@Body DeviceRequest request);

    @GET("api/devices")
    Call<ApiResponse<List<Device>>> getDevices();

    @GET("api/devices/{id}")
    Call<ApiResponse<Device>> getDevice(@Path("id") long id);

    @PUT("api/devices/{id}")
    Call<ApiResponse<Device>> updateDevice(@Path("id") long id, @Body DeviceUpdateRequest request);

    @DELETE("api/devices/{id}")
    Call<ApiResponse<Void>> deleteDevice(@Path("id") long id);

    @PATCH("api/devices/{id}/status")
    Call<ApiResponse<Device>> updateDeviceStatus(@Path("id") long id, @Body DeviceStatusRequest request);

    @POST("api/devices/{id}/relays")
    Call<ApiResponse<Object>> sendRelayCommand(@Path("id") long id, @Body com.freeutils.homeautomation.network.dto.RelayCommandRequest request);

    // ------------------------------------------------------------------
    // Schedulers
    // ------------------------------------------------------------------

    @GET("api/schedulers")
    Call<ApiResponse<List<Scheduler>>> getSchedulers();

    @GET("api/schedulers/{id}")
    Call<ApiResponse<Scheduler>> getScheduler(@Path("id") long id);

    @POST("api/schedulers")
    Call<ApiResponse<Scheduler>> createScheduler(@Body SchedulerRequest request);

    @PUT("api/schedulers/{id}")
    Call<ApiResponse<Scheduler>> updateScheduler(@Path("id") long id, @Body SchedulerRequest request);

    @DELETE("api/schedulers/{id}")
    Call<ApiResponse<Void>> deleteScheduler(@Path("id") long id);

    @PATCH("api/schedulers/{id}/status")
    Call<ApiResponse<Scheduler>> setSchedulerEnabled(@Path("id") long id, @Body SchedulerStatusRequest request);

    @PATCH("api/schedulers/{id}/reactivate")
    Call<ApiResponse<Scheduler>> reactivateScheduler(@Path("id") long id, @Body SchedulerReactivateRequest request);

    @GET("api/schedulers/{id}/history")
    Call<ApiResponse<List<SchedulerExecutionHistory>>> getSchedulerHistory(@Path("id") long id);
}

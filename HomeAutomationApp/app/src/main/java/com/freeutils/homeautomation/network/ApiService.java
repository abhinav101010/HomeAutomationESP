package com.freeutils.homeautomation.network;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.dto.AuthResponse;
import com.freeutils.homeautomation.network.dto.DeviceRequest;
import com.freeutils.homeautomation.network.dto.DeviceStatusRequest;
import com.freeutils.homeautomation.network.dto.DeviceUpdateRequest;
import com.freeutils.homeautomation.network.dto.LoginRequest;
import com.freeutils.homeautomation.network.dto.RegisterRequest;

import com.freeutils.homeautomation.network.dto.ChangePasswordRequest;
import com.freeutils.homeautomation.network.dto.ForgotPasswordRequest;
import com.freeutils.homeautomation.network.dto.ResetPasswordRequest;

import java.util.List;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Path;

public interface ApiService {

    @POST("api/auth/register")
    Call<ApiResponse<Void>> register(@Body RegisterRequest request);

    @POST("api/auth/login")
    Call<ApiResponse<AuthResponse>> login(@Body LoginRequest request);

    @POST("api/auth/logout")
    Call<ApiResponse<Void>> logout();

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
}

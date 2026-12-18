package com.freeutils.homeautomation.network;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.dto.AuthResponse;
import com.freeutils.homeautomation.network.dto.DeviceRequest;
import com.freeutils.homeautomation.network.dto.DeviceStatusRequest;
import com.freeutils.homeautomation.network.dto.DeviceUpdateRequest;
import com.freeutils.homeautomation.network.dto.LoginRequest;
import com.freeutils.homeautomation.network.dto.OtaStatusResponse;
import com.freeutils.homeautomation.network.dto.RegisterRequest;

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

    @GET("api/ota/updates")
    Call<ApiResponse<List<OtaStatusResponse>>> getOtaUpdates();

    @POST("api/ota/devices/{deviceDbId}/updates/{jobId}/approve")
    Call<ApiResponse<Void>> approveOtaUpdate(@Path("deviceDbId") long deviceDbId, @Path("jobId") long jobId);

    @POST("api/ota/devices/{deviceDbId}/updates/{jobId}/postpone")
    Call<ApiResponse<Void>> postponeOtaUpdate(@Path("deviceDbId") long deviceDbId, @Path("jobId") long jobId);

    @POST("api/ota/devices/{deviceDbId}/updates/{jobId}/cancel")
    Call<ApiResponse<Void>> cancelOtaUpdate(@Path("deviceDbId") long deviceDbId, @Path("jobId") long jobId);
}

package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.SchedulerExecutionHistoryResponse;
import com.freeutils.homeautomation.dto.SchedulerReactivateRequest;
import com.freeutils.homeautomation.dto.SchedulerRequest;
import com.freeutils.homeautomation.dto.SchedulerResponse;
import com.freeutils.homeautomation.dto.SchedulerStatusRequest;
import com.freeutils.homeautomation.security.UserPrincipal;
import com.freeutils.homeautomation.service.SchedulerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Scheduler REST API. All endpoints are JWT-authenticated (SecurityConfig) and
 * derive the user identity from the security context — never from the request
 * body. Every operation enforces ownership and device ownership in the service.
 */
@RestController
@RequestMapping("/api/schedulers")
public class SchedulerController {

    private final SchedulerService schedulerService;

    public SchedulerController(SchedulerService schedulerService) {
        this.schedulerService = schedulerService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<SchedulerResponse>>> list(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok("Schedulers fetched successfully",
                schedulerService.list(principal.getId())));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<SchedulerResponse>> get(@AuthenticationPrincipal UserPrincipal principal,
                                                             @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Scheduler fetched successfully",
                schedulerService.get(principal.getId(), id)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<SchedulerResponse>> create(@AuthenticationPrincipal UserPrincipal principal,
                                                                @Valid @RequestBody SchedulerRequest request) {
        SchedulerResponse created = schedulerService.createWithDevices(
                principal.getId(), request, request.getDeviceIds());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Scheduler created successfully", created));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<SchedulerResponse>> update(@AuthenticationPrincipal UserPrincipal principal,
                                                                @PathVariable Long id,
                                                                @Valid @RequestBody SchedulerRequest request) {
        SchedulerResponse updated = schedulerService.update(
                principal.getId(), id, request, request.getDeviceIds());
        return ResponseEntity.ok(ApiResponse.ok("Scheduler updated successfully", updated));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@AuthenticationPrincipal UserPrincipal principal,
                                                    @PathVariable Long id) {
        schedulerService.delete(principal.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Scheduler deleted successfully", null));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse<SchedulerResponse>> setEnabled(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody SchedulerStatusRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("Scheduler status updated",
                schedulerService.setEnabled(principal.getId(), id, request)));
    }

    @PatchMapping("/{id}/reactivate")
    public ResponseEntity<ApiResponse<SchedulerResponse>> reactivate(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody SchedulerReactivateRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("Scheduler reactivated successfully",
                schedulerService.reactivate(principal.getId(), id, request)));
    }

    @GetMapping("/{id}/history")
    public ResponseEntity<ApiResponse<List<SchedulerExecutionHistoryResponse>>> history(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Execution history fetched successfully",
                schedulerService.history(principal.getId(), id)));
    }
}

package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.DashboardResponse;
import com.thewizecompany.billnova.dto.RecentPaymentResponse;
import com.thewizecompany.billnova.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @GetMapping
    public ResponseEntity<DashboardResponse> getDashboard() {
        return ResponseEntity.ok(
                dashboardService.getDashboard()
        );
    }

    @GetMapping("/payments")
    public ResponseEntity<List<RecentPaymentResponse>> getRecentPayments(
            @RequestParam(defaultValue = "10") int size
    ) {
        return ResponseEntity.ok(
                dashboardService.getRecentPayments(size)
        );
    }
}
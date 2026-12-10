package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.DashboardResponse;
import com.thewizecompany.billnova.dto.RecentPaymentResponse;
import com.thewizecompany.billnova.service.DashboardService;
import com.thewizecompany.billnova.support.MvcSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class DashboardControllerTest {

    @Mock DashboardService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new DashboardController(service));
    }

    @Test
    void dashboard() throws Exception {
        when(service.getDashboard()).thenReturn(DashboardResponse.builder()
                .ongoingProjects(3).completedProjects(1)
                .totalInvoicedAmount(new BigDecimal("500")).totalReceivedAmount(new BigDecimal("200"))
                .totalLostAmount(new BigDecimal("10")).build());

        mvc.perform(get("/api/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ongoingProjects").value(3))
                .andExpect(jsonPath("$.totalReceivedAmount").value(200));
    }

    @Test
    void recentPaymentsDefaultsToTen() throws Exception {
        when(service.getRecentPayments(10)).thenReturn(List.of(RecentPaymentResponse.builder().paymentReference("PAY-1").build()));

        mvc.perform(get("/api/dashboard/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paymentReference").value("PAY-1"));
        verify(service).getRecentPayments(10);
    }

    @Test
    void recentPaymentsAcceptsSize() throws Exception {
        when(service.getRecentPayments(3)).thenReturn(List.of());
        mvc.perform(get("/api/dashboard/payments").param("size", "3")).andExpect(status().isOk());
        verify(service).getRecentPayments(3);
    }
}

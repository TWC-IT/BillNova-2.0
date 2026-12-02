package com.thewizecompany.billnova.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class DashboardResponse {

    private long ongoingProjects;

    private long completedProjects;

    private BigDecimal totalNonInvoicedAmount;

    private BigDecimal totalInvoicedAmount;

    private BigDecimal totalReceivedAmount;
    private BigDecimal totalLostAmount;
}
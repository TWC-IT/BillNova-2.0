package com.thewizecompany.billnova.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Builder
public class RecentPaymentResponse {

    private UUID id;
    private LocalDate paymentDate;
    private String invoiceNumber;
    private String clientName;
    private String projectName;
    private BigDecimal amount;
    private  String paymentReference;
}
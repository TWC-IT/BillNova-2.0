package com.thewizecompany.billnova.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Getter
@Builder
public class PaymentResponse {
    private final UUID id;
    private final String paymentCode;
    private final BigDecimal amount;
    private final LocalDate paymentDate;
    private final String metaData;
    private final BigDecimal unallocatedAmount;   // add this line

    private  final List<InvoicePaymentDetails> invoiceDetails;

    @Getter
    @Builder
    public static class InvoicePaymentDetails {
        private final String invoiceNumber;
        private final String clientName;
        private final String projectName;
        private final BigDecimal allocatedAmount;
    }


}

package com.thewizecompany.billnova.entity;

import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class InvoiceTest {

    private Invoice invoice(InvoiceStatus status) {
        return TestData.invoice(UUID.randomUUID(), UUID.randomUUID(), "1000.00", status, InvoiceType.BASE_CONTRACT);
    }

    @Test
    void remainingAmountIsAmountMinusPaid() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        invoice.setAmountPaid(new BigDecimal("250.00"));
        assertThat(invoice.getRemainingAmount()).isEqualByComparingTo("750.00");
    }

    @Test
    void partialPaymentMarksPartiallyPaid() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        invoice.updateStatus(new BigDecimal("400.00"));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PARTIALLY_PAID);
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("400.00");
    }

    @Test
    void fullPaymentMarksPaid() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        invoice.updateStatus(new BigDecimal("1000.00"));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PAID);
    }

    @Test
    void severalPaymentsAccumulate() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        invoice.updateStatus(new BigDecimal("600.00"));
        invoice.updateStatus(new BigDecimal("400.00"));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(invoice.getRemainingAmount()).isEqualByComparingTo("0");
    }

    @Test
    void reversingFullPaymentGoesBackToIssued() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        invoice.updateStatus(new BigDecimal("1000.00"));
        invoice.reversePayment(new BigDecimal("1000.00"));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ISSUED);
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("0");
    }

    @Test
    void reversingPartOfPaymentGoesBackToPartiallyPaid() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        invoice.updateStatus(new BigDecimal("1000.00"));
        invoice.reversePayment(new BigDecimal("300.00"));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PARTIALLY_PAID);
    }

    @Test
    void reversalNeverGoesBelowZero() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        invoice.reversePayment(new BigDecimal("50.00"));
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("0");
    }

    @Test
    void lostInvoiceStaysLostWhenPaymentIsReversed() {
        Invoice invoice = invoice(InvoiceStatus.PARTIALLY_PAID);
        invoice.setAmountPaid(new BigDecimal("300.00"));
        invoice.setStatus(InvoiceStatus.LOST);

        invoice.reversePayment(new BigDecimal("300.00"));

        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.LOST);
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("0");
    }

    @Test
    void draftInvoiceStaysDraft() {
        Invoice invoice = invoice(InvoiceStatus.DRAFT);
        invoice.updateStatus(new BigDecimal("1000.00"));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.DRAFT);
    }

    @Test
    void newInvoiceHasEmptyAllocationsAndZeroPaid() {
        Invoice invoice = invoice(InvoiceStatus.ISSUED);
        assertThat(invoice.getAllocations()).isEmpty();
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("0");
    }
}

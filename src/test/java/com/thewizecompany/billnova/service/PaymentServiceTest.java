package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.PaymentRequest;
import com.thewizecompany.billnova.dto.PaymentResponse;
import com.thewizecompany.billnova.entity.ChangeOrder;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.Payment;
import com.thewizecompany.billnova.entity.PaymentAllocation;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.enums.SequenceType;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ChangeOrderRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.PaymentRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.responses.PageResponse;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentServiceTest {

    @Mock PaymentRepository paymentRepository;
    @Mock InvoiceRepository invoiceRepository;
    @Mock ProjectRepository projectRepository;
    @Mock ChangeOrderRepository changeOrderRepository;
    @Mock SequenceService sequenceService;
    @InjectMocks PaymentService service;

    private Project project;
    private Invoice invoice;

    @BeforeEach
    void setUp() {
        project = TestData.project(UUID.randomUUID(), UUID.randomUUID(), "1000.00");
        invoice = TestData.invoice(project.getId(), project.getClientId(), "1000.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT);
        when(projectRepository.findByIdAndIsDeletedFalse(project.getId())).thenReturn(Optional.of(project));
        when(invoiceRepository.findByIdAndIsDeletedFalse(invoice.getId())).thenReturn(Optional.of(invoice));
        when(sequenceService.nextSequence(eq(SequenceType.PAYMENT), anyInt())).thenReturn(9);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> {
            Payment p = i.getArgument(0);
            if (p.getId() == null) {
                p.setId(UUID.randomUUID());
            }
            return p;
        });
    }

    private PaymentRequest.Allocations alloc(Invoice target, String amount) {
        PaymentRequest.Allocations a = new PaymentRequest.Allocations();
        a.setInvoiceId(target.getId());
        a.setAllocatedAmount(new BigDecimal(amount));
        return a;
    }

    private PaymentRequest request(String amount, String metaData, PaymentRequest.Allocations... allocations) {
        PaymentRequest r = new PaymentRequest();
        r.setAmount(new BigDecimal(amount));
        r.setMetaData(metaData);
        r.setPaymentDate(LocalDate.of(2026, 2, 1));
        r.setAllocations(List.of(allocations));
        return r;
    }

    private Payment capturedPayment() {
        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void partialPaymentUpdatesInvoiceProjectAndUnallocatedAmount() {
        PaymentResponse response = service.recordPayment(request("500.00", "Cheque 123", alloc(invoice, "300.00")));

        assertThat(response.getPaymentCode()).isEqualTo(String.format("PAY-%d-009", Year.now().getValue()));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PARTIALLY_PAID);
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("300.00");
        // Regression: amountReceived was never updated and unallocatedAmount was never set.
        assertThat(project.getAmountReceived()).isEqualByComparingTo("300.00");
        Payment payment = capturedPayment();
        assertThat(payment.getUnallocatedAmount()).isEqualByComparingTo("200.00");
        assertThat(payment.getMetaData()).isEqualTo("Cheque 123");               // used to be lower-cased
        assertThat(payment.getAllocations()).hasSize(1);
    }

    @Test
    void responseReportsTheUnallocatedAmount() {
        PaymentResponse response = service.recordPayment(request("500.00", null, alloc(invoice, "300.00")));
        assertThat(response.getUnallocatedAmount()).isEqualByComparingTo("200.00");
    }

    @Test
    void allocationsAreComparedAfterRoundingToTwoDecimals() {
        // Regression: 10.004 + 10.004 = 20.008 > 20.00 rejected a payment whose stored figures add up exactly.
        service.recordPayment(request("20.00", null, alloc(invoice, "10.004"), alloc(invoice, "10.004")));
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("20.00");
    }

    @Test
    void fullPaymentMarksInvoicePaid() {
        service.recordPayment(request("1000.00", null, alloc(invoice, "1000.00")));
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(capturedPayment().getMetaData()).isNull();      // null metaData used to NPE
    }

    @Test
    void zeroPaymentWithDifferentScaleIsRejected() {
        // Regression: amount.equals(BigDecimal.ZERO) is false for 0.00, so it slipped through.
        assertThatThrownBy(() -> service.recordPayment(request("0.00", null, alloc(invoice, "0.00"))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.recordPayment(request("-5", null, alloc(invoice, "1"))))
                .isInstanceOf(BusinessException.class);
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void allocationsCannotExceedThePayment() {
        assertThatThrownBy(() -> service.recordPayment(request("100.00", null, alloc(invoice, "100.01"))))
                .isInstanceOf(BusinessException.class).hasMessageContaining("exceeds payment");
    }

    @Test
    void allocationCannotExceedInvoiceBalance() {
        invoice.updateStatus(new BigDecimal("900.00"));
        assertThatThrownBy(() -> service.recordPayment(request("500.00", null, alloc(invoice, "200.00"))))
                .isInstanceOf(BusinessException.class).hasMessageContaining("remaining balance");
    }

    @Test
    void draftAndLostInvoicesCannotReceivePayments() {
        invoice.setStatus(InvoiceStatus.DRAFT);
        assertThatThrownBy(() -> service.recordPayment(request("10", null, alloc(invoice, "10"))))
                .isInstanceOf(BusinessException.class);
        invoice.setStatus(InvoiceStatus.LOST);     // Regression: payments on LOST invoices used to be accepted
        assertThatThrownBy(() -> service.recordPayment(request("10", null, alloc(invoice, "10"))))
                .isInstanceOf(BusinessException.class).hasMessageContaining("lost");
    }

    @Test
    void unknownInvoiceIs404() {
        Invoice ghost = TestData.invoice(project.getId(), UUID.randomUUID(), "10", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT);
        assertThatThrownBy(() -> service.recordPayment(request("10", null, alloc(ghost, "10"))))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void payingAChangeOrderInvoiceInFullMarksTheChangeOrderPaid() {
        ChangeOrder cor = TestData.changeOrder(project.getId(), "400.00", ChangeOrderStatus.ISSUED);
        when(changeOrderRepository.findByIdAndIsDeletedFalse(cor.getId())).thenReturn(Optional.of(cor));
        Invoice corInvoice = TestData.invoice(project.getId(), project.getClientId(), "400.00", InvoiceStatus.ISSUED, InvoiceType.CHANGE_ORDER);
        corInvoice.setCorId(cor.getId());
        when(invoiceRepository.findByIdAndIsDeletedFalse(corInvoice.getId())).thenReturn(Optional.of(corInvoice));

        service.recordPayment(request("400.00", null, alloc(corInvoice, "400.00")));

        assertThat(cor.getReceivedAmount()).isEqualByComparingTo("400.00");
        assertThat(cor.getStatus()).isEqualTo(ChangeOrderStatus.PAID);
    }

    @Test
    void deletingAPaymentReversesEverythingAndSoftDeletesAllocations() {
        service.recordPayment(request("1000.00", null, alloc(invoice, "1000.00")));
        Payment payment = capturedPayment();
        when(paymentRepository.findByIdAndIsDeletedFalse(payment.getId())).thenReturn(Optional.of(payment));

        service.deletePayment(payment.getId());

        assertThat(payment.isDeleted()).isTrue();
        PaymentAllocation allocation = payment.getAllocations().get(0);
        assertThat(allocation.isDeleted()).isTrue();     // soft delete; orphanRemoval would hard-delete and conflict
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.ISSUED);
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("0");
        assertThat(project.getAmountReceived()).isEqualByComparingTo("0");
    }

    @Test
    void deletingAPaymentReopensAPaidChangeOrder() {
        ChangeOrder cor = TestData.changeOrder(project.getId(), "400.00", ChangeOrderStatus.ISSUED);
        when(changeOrderRepository.findByIdAndIsDeletedFalse(cor.getId())).thenReturn(Optional.of(cor));
        Invoice corInvoice = TestData.invoice(project.getId(), project.getClientId(), "400.00", InvoiceStatus.ISSUED, InvoiceType.CHANGE_ORDER);
        corInvoice.setCorId(cor.getId());
        when(invoiceRepository.findByIdAndIsDeletedFalse(corInvoice.getId())).thenReturn(Optional.of(corInvoice));
        service.recordPayment(request("400.00", null, alloc(corInvoice, "400.00")));
        Payment payment = capturedPayment();
        when(paymentRepository.findByIdAndIsDeletedFalse(payment.getId())).thenReturn(Optional.of(payment));

        service.deletePayment(payment.getId());

        assertThat(cor.getStatus()).isEqualTo(ChangeOrderStatus.ISSUED);
        assertThat(cor.getReceivedAmount()).isEqualByComparingTo("0");
    }

    @Test
    void deleteUnknownPaymentIs404() {
        assertThatThrownBy(() -> service.deletePayment(UUID.randomUUID())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getAllMapsPage() {
        Payment p = TestData.withId(Payment.builder().code("PAY-2026-001").amount(new BigDecimal("10")).paymentDate(LocalDate.now()).build());
        when(paymentRepository.findAllByIsDeletedFalseOrderByPaymentDateDesc(any()))
                .thenReturn(new PageImpl<>(List.of(p), PageRequest.of(0, 10), 1));

        PageResponse<PaymentResponse> page = service.getAll(PageRequest.of(0, 10));

        assertThat(page.getContent().get(0).getPaymentCode()).isEqualTo("PAY-2026-001");
        assertThat(page.getTotalElements()).isEqualTo(1);
    }
}

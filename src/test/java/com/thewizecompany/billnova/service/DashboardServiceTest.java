package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.DashboardResponse;
import com.thewizecompany.billnova.dto.RecentPaymentResponse;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.Payment;
import com.thewizecompany.billnova.entity.PaymentAllocation;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.PaymentRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DashboardServiceTest {

    @Mock ProjectRepository projectRepository;
    @Mock InvoiceRepository invoiceRepository;
    @Mock PaymentRepository paymentRepository;
    @Mock ClientRepository clientRepository;
    @Mock ProjectService projectService;
    @InjectMocks DashboardService service;

    @Test
    void dashboardAggregatesCountsAndAmounts() {
        Project live = TestData.project(null, null, "100.00");
        Project deleted = TestData.project(null, null, "100.00");
        deleted.markDeleted();
        Payment p1 = Payment.builder().amount(new BigDecimal("40.00")).build();
        Payment p2 = Payment.builder().amount(new BigDecimal("60.00")).build();
        Payment gone = Payment.builder().amount(new BigDecimal("999.00")).build();
        gone.markDeleted();

        when(projectRepository.countByStatusAndIsDeletedFalse(ProjectStatus.ONGOING)).thenReturn(3L);
        when(projectRepository.countByStatusAndIsDeletedFalse(ProjectStatus.COMPLETED)).thenReturn(2L);
        when(invoiceRepository.getTotalPendingPaymentAmount()).thenReturn(new BigDecimal("10"));
        when(invoiceRepository.getTotalInvoicedAmount()).thenReturn(new BigDecimal("500"));
        when(paymentRepository.findAll()).thenReturn(List.of(p1, p2, gone));
        when(projectRepository.findAll()).thenReturn(List.of(live, deleted));
        when(projectService.getTotalLostAmount(live.getId())).thenReturn(new BigDecimal("25"));

        DashboardResponse dashboard = service.getDashboard();

        assertThat(dashboard.getOngoingProjects()).isEqualTo(3);
        assertThat(dashboard.getCompletedProjects()).isEqualTo(2);
        assertThat(dashboard.getTotalInvoicedAmount()).isEqualByComparingTo("500");
        assertThat(dashboard.getTotalReceivedAmount()).isEqualByComparingTo("100.00");   // reversed payment excluded
        assertThat(dashboard.getTotalLostAmount()).isEqualByComparingTo("25");           // deleted project excluded
    }

    private Payment paymentWithAllocations(Invoice invoice, boolean secondDeleted) {
        Payment payment = TestData.withId(Payment.builder().code("PAY-2026-001")
                .paymentDate(LocalDate.of(2026, 2, 1)).amount(new BigDecimal("100")).build());
        PaymentAllocation live = TestData.withId(PaymentAllocation.builder()
                .allocatedAmount(new BigDecimal("60")).invoice(invoice).payment(payment).build());
        PaymentAllocation reversed = TestData.withId(PaymentAllocation.builder()
                .allocatedAmount(new BigDecimal("40")).invoice(invoice).payment(payment).build());
        if (secondDeleted) {
            reversed.markDeleted();
        }
        payment.addAllocation(live);
        payment.addAllocation(reversed);
        return payment;
    }

    @Test
    void recentPaymentsSkipReversedAllocationsAndFillNames() {
        Clients client = TestData.client();
        Project project = TestData.project(client.getId(), null, "100");
        Invoice invoice = TestData.invoice(project.getId(), client.getId(), "100", InvoiceStatus.PARTIALLY_PAID, InvoiceType.BASE_CONTRACT);
        when(paymentRepository.findAllByIsDeletedFalseOrderByPaymentDateDesc(any()))
                .thenReturn(new PageImpl<>(List.of(paymentWithAllocations(invoice, true))));
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.of(client));
        when(projectRepository.findByIdAndIsDeletedFalse(project.getId())).thenReturn(Optional.of(project));

        List<RecentPaymentResponse> recent = service.getRecentPayments(5);

        assertThat(recent).hasSize(1);
        assertThat(recent.get(0).getAmount()).isEqualByComparingTo("60");
        assertThat(recent.get(0).getClientName()).isEqualTo("Acme");
        assertThat(recent.get(0).getProjectName()).isEqualTo("Tower A");
        assertThat(recent.get(0).getPaymentReference()).isEqualTo("PAY-2026-001");
    }

    @Test
    void recentPaymentsUseDashesWhenClientOrProjectIsGone() {
        Invoice invoice = TestData.invoice(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "100", InvoiceStatus.PAID, InvoiceType.BASE_CONTRACT);
        when(paymentRepository.findAllByIsDeletedFalseOrderByPaymentDateDesc(any()))
                .thenReturn(new PageImpl<>(List.of(paymentWithAllocations(invoice, true))));
        when(clientRepository.findByIdAndIsDeletedFalse(any())).thenReturn(Optional.empty());
        when(projectRepository.findByIdAndIsDeletedFalse(any())).thenReturn(Optional.empty());

        RecentPaymentResponse row = service.getRecentPayments(5).get(0);

        assertThat(row.getClientName()).isEqualTo("-");
        assertThat(row.getProjectName()).isEqualTo("-");
    }

    @Test
    void requestedSizeIsClampedBetween1And50() {
        when(paymentRepository.findAllByIsDeletedFalseOrderByPaymentDateDesc(any())).thenReturn(new PageImpl<>(List.of()));

        service.getRecentPayments(1000);
        service.getRecentPayments(-4);

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(paymentRepository, org.mockito.Mockito.times(2)).findAllByIsDeletedFalseOrderByPaymentDateDesc(captor.capture());
        assertThat(captor.getAllValues()).extracting(Pageable::getPageSize).containsExactly(50, 1);
    }
}

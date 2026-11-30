package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.DashboardResponse;
import com.thewizecompany.billnova.dto.RecentPaymentResponse;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.repository.PaymentRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;

import java.util.List;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final ProjectRepository projectRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;
    private final ClientRepository clientRepository;

    @Transactional(readOnly = true)
    public DashboardResponse getDashboard() {

        return DashboardResponse.builder()
                .ongoingProjects(
                        projectRepository.countByStatusAndIsDeletedFalse(
                                ProjectStatus.ONGOING
                        )
                )
                .completedProjects(
                        projectRepository.countByStatusAndIsDeletedFalse(
                                ProjectStatus.COMPLETED
                        )
                )
                .totalNonInvoicedAmount(
                        invoiceRepository.getTotalPendingPaymentAmount()
                )
                .totalInvoicedAmount(
                        invoiceRepository.getTotalInvoicedAmount()
                )
                .build();
    }

    @Transactional(readOnly = true)
    public List<RecentPaymentResponse> getRecentPayments(int size) {

        var recentPayments =
                paymentRepository.findAllByIsDeletedFalseOrderByPaymentDateDesc(
                        PageRequest.of(0, Math.max(1, Math.min(size, 50)))
                );

        return recentPayments.stream()
                .flatMap(payment -> payment.getAllocations().stream()
                        .map(allocation -> {
                            var invoice = allocation.getInvoice();

                            String clientName = clientRepository
                                    .findByIdAndIsDeletedFalse(invoice.getClientId())
                                    .map(client -> client.getName())
                                    .orElse("-");

                            String projectName = projectRepository
                                    .findByIdAndIsDeletedFalse(invoice.getProjectId())
                                    .map(project -> project.getName())
                                    .orElse("-");

                            return RecentPaymentResponse.builder()
                                    .id(allocation.getId())
                                    .paymentDate(payment.getPaymentDate())
                                    .paymentReference(payment.getCode())
                                    .invoiceNumber(invoice.getCode())
                                    .clientName(clientName)
                                    .projectName(projectName)
                                    .amount(allocation.getAllocatedAmount())
                                    .build();
                        }))
                .toList();
    }
}

package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.DashboardResponse;
import com.thewizecompany.billnova.dto.RecentPaymentResponse;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Payment;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.repository.PaymentRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Comparator;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final ProjectRepository projectRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;
    private final ClientRepository clientRepository;
    private final ProjectService projectService;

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
                .totalReceivedAmount(paymentRepository.findAll().stream().filter(payment -> !payment.isDeleted()).map(Payment::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add))
                .totalLostAmount(projectRepository.findAll().stream()
                        .filter(project -> !project.isDeleted())
                        .map(project -> projectService.getTotalLostAmount(project.getId()))
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .build();
    }

    @Transactional(readOnly = true)
    public List<RecentPaymentResponse> getRecentPayments(int size) {

        var recentPayments =
                paymentRepository.findAllByIsDeletedFalseOrderByPaymentDateDesc(
                        PageRequest.of(0, Math.clamp(size, 1, 50))
                );

        return recentPayments.stream()
                .flatMap(payment -> payment.getAllocations().stream()
                        .filter(allocation -> !allocation.isDeleted())
                        .map(allocation -> {
                            var invoice = allocation.getInvoice();

                            String clientName = clientRepository
                                    .findByIdAndIsDeletedFalse(invoice.getClientId())
                                    .map(Clients::getName)
                                    .orElse("-");

                            String projectName = projectRepository
                                    .findByIdAndIsDeletedFalse(invoice.getProjectId())
                                    .map(Project::getName)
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
                .sorted(Comparator
                        .comparing(RecentPaymentResponse::getPaymentDate, Comparator.nullsLast(Comparator.<LocalDate>reverseOrder()))
                        .thenComparing(RecentPaymentResponse::getPaymentReference, Comparator.nullsLast(Comparator.<String>reverseOrder())))
                .limit(Math.clamp(size, 1, 50))
                .toList();
    }
}

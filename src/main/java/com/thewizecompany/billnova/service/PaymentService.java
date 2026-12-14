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
import com.thewizecompany.billnova.enums.SequenceType;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ChangeOrderRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.PaymentRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.responses.PageResponse;
import com.thewizecompany.billnova.repository.ClientRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Year;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final InvoiceRepository invoiceRepository;
    private final ProjectRepository projectRepository;
    private final ChangeOrderRepository changeOrderRepository;
    private final SequenceService sequenceService;
    private final ClientRepository clientRepository;

    @Transactional
    public PaymentResponse recordPayment(PaymentRequest request){
        // compareTo, not equals(): 0.00 does not equal BigDecimal.ZERO, and negatives must be rejected too.
        if (request.getAmount().compareTo(BigDecimal.ZERO) <= 0){
            throw new BusinessException("Payment amount must be greater than zero.");
        }
        BigDecimal paymentAmount = request.getAmount().setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalAllocated = BigDecimal.ZERO;
        for (PaymentRequest.Allocations allocation : request.getAllocations()) {
            totalAllocated = totalAllocated.add(allocation.getAllocatedAmount());
        }
        if (totalAllocated.compareTo(paymentAmount) > 0){
            throw new BusinessException("Total Allocated amount exceeds payment");
        }

        String metaData = request.getMetaData() == null || request.getMetaData().isBlank()
                ? null : request.getMetaData().trim();

        Payment payment = Payment.builder()
                .code(generateCode())
                .paymentDate(request.getPaymentDate())
                .amount(paymentAmount)
                .unallocatedAmount(paymentAmount.subtract(totalAllocated.setScale(2, RoundingMode.HALF_UP)))
                .metaData(metaData)
                .build();

        for (PaymentRequest.Allocations allocation : request.getAllocations()){
            Invoice invoice = invoiceRepository.findByIdAndIsDeletedFalse(allocation.getInvoiceId())
                    .orElseThrow(() -> new ResourceNotFoundException("Invoice", allocation.getInvoiceId().toString()));

            if (invoice.getStatus().equals(InvoiceStatus.DRAFT)){
                throw new BusinessException("Invoice not issued");
            }
            if (invoice.getStatus().equals(InvoiceStatus.LOST)){
                throw new BusinessException("Cannot record a payment against a lost invoice");
            }

            BigDecimal allocated = allocation.getAllocatedAmount().setScale(2, RoundingMode.HALF_UP);
            if (allocated.compareTo(invoice.getRemainingAmount()) > 0){
                throw new BusinessException("Allocation exceeds remaining balance");
            }

            PaymentAllocation paymentAllocation = PaymentAllocation.builder()
                    .allocatedAmount(allocated)
                    .invoice(invoice)
                    .payment(payment)
                    .build();
            payment.addAllocation(paymentAllocation);
            invoice.getAllocations().add(paymentAllocation);
            invoice.updateStatus(allocated);

            applyReceived(invoice, allocated);
        }

        Payment saved = paymentRepository.save(payment);

        return PaymentResponse.builder()
                .id(saved.getId())
                .paymentCode(saved.getCode())
                .paymentDate(saved.getPaymentDate())
                .amount(saved.getAmount())
                .metaData(saved.getMetaData())
                .build();
    }

    @Transactional
    public void deletePayment(UUID paymentId){
        Payment payment = paymentRepository.findByIdAndIsDeletedFalse(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId.toString()));

        for (PaymentAllocation allocation : payment.getAllocations()){
            if (allocation.isDeleted()) {
                continue;
            }
            Invoice invoice = allocation.getInvoice();
            invoice.reversePayment(allocation.getAllocatedAmount());
            applyReceived(invoice, allocation.getAllocatedAmount().negate());
            // Soft delete: removing the allocation from the collections would hard-delete it through
            // orphanRemoval and conflict with the cascade from the (soft deleted) payment.
            allocation.markDeleted();
        }
        payment.markDeleted();
        paymentRepository.save(payment);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> getAll(Pageable pageable){
        Page<Payment> page = paymentRepository.findAllByIsDeletedFalseOrderByPaymentDateDesc(pageable);
        return PageResponse.from(
                page.map(payment -> PaymentResponse.builder()
                        .id(payment.getId())
                        .paymentCode(payment.getCode())
                        .paymentDate(payment.getPaymentDate())
                        .amount(payment.getAmount())
                        .metaData(payment.getMetaData())
                        .invoiceDetails(payment.getAllocations().stream().map(
                                allocation -> {
                                    Invoice invoice = allocation.getInvoice();

                                    String clientName = clientRepository.findByIdAndIsDeletedFalse(invoice.getClientId())
                                            .map(client -> client.getName())
                                            .orElse("Unknown Client");

                                    String projectName = invoice.getProjectId() == null
                                            ? "No Project"
                                            :projectRepository
                                            .findByIdAndIsDeletedFalse(invoice.getProjectId())
                                            .map(project -> project.getName())
                                            .orElse("Unknown Project");

                                    return PaymentResponse.InvoicePaymentDetails.builder()
                                            .invoiceNumber(invoice.getCode())
                                            .projectName(projectName)
                                            .clientName(clientName)
                                            .allocatedAmount(allocation.getAllocatedAmount())
                                            .build();
                                }).toList()
                        ).build())
        );
    }

    /**
     * Project.amountReceived and ChangeOrder.receivedAmount were never updated, so they stayed 0.
     * {@code delta} is negative when a payment is reversed.
     */
    private void applyReceived(Invoice invoice, BigDecimal delta) {
        Project project = projectRepository.findByIdAndIsDeletedFalse(invoice.getProjectId())
                .orElseThrow(() -> new ResourceNotFoundException("Project", invoice.getProjectId().toString()));
        project.setAmountReceived(nz(project.getAmountReceived()).add(delta).max(BigDecimal.ZERO));
        projectRepository.save(project);

        if (invoice.getCorId() != null) {
            changeOrderRepository.findByIdAndIsDeletedFalse(invoice.getCorId()).ifPresent(cor -> {
                cor.setReceivedAmount(nz(cor.getReceivedAmount()).add(delta).max(BigDecimal.ZERO));
                if (cor.getReceivedAmount().compareTo(cor.getAmount()) >= 0
                        && cor.getStatus() == ChangeOrderStatus.ISSUED) {
                    cor.setStatus(ChangeOrderStatus.PAID);
                } else if (cor.getReceivedAmount().compareTo(cor.getAmount()) < 0
                        && cor.getStatus() == ChangeOrderStatus.PAID) {
                    cor.setStatus(ChangeOrderStatus.ISSUED);
                }
                changeOrderRepository.save(cor);
            });
        }
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String generateCode(){
        int year = Year.now().getValue();
        Integer sequence = sequenceService.nextSequence(
                SequenceType.PAYMENT, year
        );
        return String.format("PAY-%d-%03d", year, sequence);
    }
}

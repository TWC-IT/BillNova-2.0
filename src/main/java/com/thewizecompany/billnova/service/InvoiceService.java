package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.CreateInvoiceRequest;
import com.thewizecompany.billnova.dto.InvoiceResponse;
import com.thewizecompany.billnova.dto.UpdateInvoiceRequest;
import com.thewizecompany.billnova.entity.ChangeOrder;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.enums.*;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ChangeOrderRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.responses.PageResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class InvoiceService {
    private static final Set<InvoiceStatus> INVOICED_STATUSES =
            Set.of(InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.PAID);

    private final InvoiceRepository invoiceRepository;
    private final ClientRepository clientRepository;
    private final ProjectRepository projectRepository;
    private final SequenceService sequenceService;
    private final ChangeOrderRepository changeOrderRepository;

    @Transactional
    public InvoiceResponse create(CreateInvoiceRequest request) {
        Project project = projectRepository.findByIdAndIsDeletedFalse(request.getProjectId())
                .orElseThrow(() -> new ResourceNotFoundException("Project", request.getProjectId().toString()));

        if (project.getStatus() == ProjectStatus.LOST) {
            throw new BusinessException("Cannot invoice a lost project");
        }

        ChangeOrder cor = null;

        if (request.getInvoiceType().equals(InvoiceType.CHANGE_ORDER)) {
            if (request.getChangeOrderId() == null) {
                throw new BusinessException(
                        "Change order Id required for invoice type change order"
                );
            }
            cor = changeOrderRepository.findByIdAndIsDeletedFalse(request.getChangeOrderId())
                    .orElseThrow(() -> new ResourceNotFoundException("Change Order", request.getChangeOrderId().toString()));

            if (!request.getProjectId().equals(cor.getProjectId())) {
                throw new BusinessException("Change order does not belong to the same project");
            }
            if (cor.getStatus().equals(ChangeOrderStatus.DRAFT)) {
                throw new BusinessException("Cannot invoice for draft change orders");
            }
            if (cor.getStatus().equals(ChangeOrderStatus.LOST)) {
                throw new BusinessException("Cannot invoice for lost change orders");
            }
        }
        // Extracting target amount
        BigDecimal targetAmount = extractTargetAmount(project, cor, request.getInvoiceType());
        BigDecimal finalAmount;
        if (request.getPercentage() != null && request.getPercentage().compareTo(BigDecimal.ZERO) > 0) {
            finalAmount = targetAmount.multiply(request.getPercentage()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        } else if (request.getAmount() != null && request.getAmount().compareTo(BigDecimal.ZERO) > 0) {
            finalAmount = request.getAmount().setScale(2, RoundingMode.HALF_UP);
        } else {
            throw new BusinessException("Must provide valid amount or percentage for invoicing");
        }

        BigDecimal alreadyInvoiced = getAlreadyInvoiced(project, request.getInvoiceType(), cor);

        BigDecimal newTotalInvoiced = alreadyInvoiced.add(finalAmount);

        if (newTotalInvoiced.compareTo(targetAmount) > 0) {
            BigDecimal remaining = targetAmount.subtract(alreadyInvoiced);
            throw new BusinessException(
                    "Overbilling, invoice amount cannot exceed Project/Change Order amount. Remaining: " + remaining
            );
        }

        BillingStatus billingStatus = newTotalInvoiced.compareTo(targetAmount) == 0 ?
                BillingStatus.FULL_AND_FINAL : BillingStatus.PARTIAL;


        Invoice invoice = Invoice.builder()
                .projectId(project.getId())
                .code(generateCode())
                .clientId(project.getClientId())
                .invoiceType(request.getInvoiceType())
                .invoiceDate(request.getInvoiceDate() != null ? request.getInvoiceDate() : LocalDate.now())
                .corId(cor != null ? cor.getId() : null)
                .amount(finalAmount)
                .billingStatus(billingStatus)
                .status(request.isDraft() ? InvoiceStatus.DRAFT : InvoiceStatus.ISSUED)
                .build();

        Invoice saved = invoiceRepository.save(invoice);
        syncChangeOrderInvoiced(saved);

        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public InvoiceResponse getById(UUID invoiceId){
        return toResponse(findInvoice(invoiceId));
    }

    @Transactional(readOnly = true)
    public PageResponse<InvoiceResponse> getAll(
            String search, String status, UUID clientId, UUID projectId, Pageable pageable
    ){
        Page<Invoice> page = invoiceRepository.getAll(
                blankToNull(search),
                blankToNull(status),
                clientId != null ? clientId.toString() : null,
                projectId != null ? projectId.toString() : null,
                // Sorting is fixed inside the native query (invoice_date DESC); a Sort here would be appended to the SQL.
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())
        );

        // One lookup per page instead of two per row.
        Map<UUID, String> projectNames = projectRepository
                .findAllById(page.stream().map(Invoice::getProjectId).collect(Collectors.toSet()))
                .stream().filter(p -> !p.isDeleted())
                .collect(Collectors.toMap(Project::getId, Project::getName));
        Map<UUID, String> clientNames = clientRepository
                .findAllById(page.stream().map(Invoice::getClientId).collect(Collectors.toSet()))
                .stream().filter(c -> !c.isDeleted())
                .collect(Collectors.toMap(Clients::getId, Clients::getName));

        return PageResponse.from(
                page.map(invoice -> {
                    InvoiceResponse base = toResponse(invoice);
                    return InvoiceResponse.builder()
                            .id(base.getId())
                            .invoiceDate(base.getInvoiceDate())
                            .invoiceNumber(base.getInvoiceNumber())
                            .amount(base.getAmount())
                            .invoiceType(base.getInvoiceType())
                            .status(base.getStatus())
                            .projectId(base.getProjectId())
                            .projectName(projectNames.getOrDefault(invoice.getProjectId(), "Unnamed Project"))
                            .clientName(clientNames.getOrDefault(invoice.getClientId(), "-"))
                            .build();
                })
        );
    }

    /** Billing already booked against the same target. LOST invoices release their amount. */
    private BigDecimal getAlreadyInvoiced(Project project, InvoiceType invoiceType, ChangeOrder cor){
        return invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId())
                .stream().filter(i -> i.getInvoiceType().equals(invoiceType))
                .filter(i -> i.getStatus() != InvoiceStatus.LOST)
                .filter(i -> {
                    if(invoiceType.equals(InvoiceType.CHANGE_ORDER)){
                        return cor != null && cor.getId() != null && cor.getId().equals(i.getCorId());
                    }
                    return true;
                })
                .map(Invoice::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Transactional
    public InvoiceResponse update(UUID invoiceId, UpdateInvoiceRequest request){
        Invoice invoice = findInvoice(invoiceId);

        if (invoice.getStatus().equals(InvoiceStatus.PAID) || invoice.getStatus().equals(InvoiceStatus.PARTIALLY_PAID)) {
            throw new BusinessException("Invoice have payments, cannot update");
        }

        if(invoice.getStatus().equals(InvoiceStatus.LOST)){
            throw new BusinessException("Cannot update Lost invoices");
        }
        BigDecimal newSubTotal = null;
        if(request.getAmount() != null && request.getAmount().compareTo(BigDecimal.ZERO) > 0){
            newSubTotal = request.getAmount().setScale(2, RoundingMode.HALF_UP);
        } else if(request.getPercentage() != null && request.getPercentage().compareTo(BigDecimal.ZERO) > 0){
            BigDecimal targetAmount = resolveTargetAmount(invoice);
            newSubTotal = targetAmount.multiply(request.getPercentage()).divide(BigDecimal.valueOf(100),2,RoundingMode.HALF_UP);
        }

        if (newSubTotal != null){
            BigDecimal otherInvoicesTotal = invoiceRepository.findByProjectIdAndIsDeletedFalse(
                    invoice.getProjectId()
            ).stream().filter(i -> !i.getId().equals(invoiceId)
                            && i.getInvoiceType() == invoice.getInvoiceType()
                            && i.getStatus() != InvoiceStatus.LOST
                            && isSameTarget(i, invoice))
                    .map(Invoice::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal targetAmount = resolveTargetAmount(invoice);
            BigDecimal newTotal = otherInvoicesTotal.add(newSubTotal);

            if (newTotal.compareTo(targetAmount) > 0){
                throw new BusinessException("Amount exceeding the remaining invoiceable amount.");
            }

            invoice.setAmount(newSubTotal);

            BillingStatus newBillingStatus = newTotal.compareTo(targetAmount) == 0 ? BillingStatus.FULL_AND_FINAL : BillingStatus.PARTIAL;
            invoice.setBillingStatus(newBillingStatus);
            // An edited amount has to be re-issued.
            invoice.setStatus(InvoiceStatus.DRAFT);
        }
        if (request.getInvoiceDate() != null) {
            invoice.setInvoiceDate(request.getInvoiceDate());
        }
        // handle draft to issue
        if(invoice.getStatus().equals(InvoiceStatus.DRAFT) && InvoiceStatus.ISSUED.equals(request.getStatus())){
            invoice.setStatus(InvoiceStatus.ISSUED);
        }

        Invoice saved = invoiceRepository.save(invoice);
        syncChangeOrderInvoiced(saved);

        log.info("Invoice {} updated with status {}",
                saved.getCode(), saved.getStatus());

        return toResponse(saved);
    }

    @Transactional
    public void delete(UUID invoiceId){
        Invoice invoice = findInvoice(invoiceId);

        if (invoice.getStatus().equals(InvoiceStatus.PAID)){
            throw new BusinessException("Invoice already paid cannot delete.");
        }
        if (invoice.getStatus().equals(InvoiceStatus.PARTIALLY_PAID)){
            throw new BusinessException("Invoice has payments, try marking as lost.");
        }

        invoice.markDeleted();
        Invoice saved = invoiceRepository.save(invoice);
        syncChangeOrderInvoiced(saved);
    }

    @Transactional
    public InvoiceResponse markLost(UUID invoiceId){
        Invoice invoice = findInvoice(invoiceId);

        if (invoice.getStatus().equals(InvoiceStatus.PAID)){
            throw new BusinessException("Invoice already paid.");
        }
        if(invoice.getStatus().equals(InvoiceStatus.LOST)){
            throw new BusinessException("Invoice already lost");
        }
        invoice.setStatus(InvoiceStatus.LOST);
        Invoice saved = invoiceRepository.save(invoice);
        syncChangeOrderInvoiced(saved);
        log.info("Invoice {} marked lost", saved.getCode());
        return toResponse(saved);
    }

    // Helpers -----------------------------------------------------------------------------------------------

    private Invoice findInvoice(UUID invoiceId) {
        return invoiceRepository.findByIdAndIsDeletedFalse(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invoiceId.toString()));
    }

    /** ChangeOrder.invoicedAmount used to stay 0 forever; recompute it from the live invoices. */
    private void syncChangeOrderInvoiced(Invoice invoice) {
        if (invoice.getCorId() == null) {
            return;
        }
        changeOrderRepository.findByIdAndIsDeletedFalse(invoice.getCorId()).ifPresent(cor -> {
            BigDecimal invoiced = invoiceRepository.findByProjectIdAndIsDeletedFalse(invoice.getProjectId())
                    .stream()
                    .filter(i -> Objects.equals(i.getCorId(), cor.getId()))
                    .filter(i -> INVOICED_STATUSES.contains(i.getStatus()))
                    .map(Invoice::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            cor.setInvoicedAmount(invoiced);
            changeOrderRepository.save(cor);
        });
    }

    private InvoiceResponse toResponse(Invoice invoice) {
        return InvoiceResponse.builder()
                .id(invoice.getId())
                .invoiceDate(invoice.getInvoiceDate())
                .invoiceNumber(invoice.getCode())
                .amount(invoice.getAmount())
                .invoiceType(invoice.getInvoiceType())
                .status(invoice.getStatus())
                .projectId(invoice.getProjectId())
                .build();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean isSameTarget(Invoice a, Invoice b) {
        if (a.getInvoiceType() == InvoiceType.BASE_CONTRACT) {
            return true;
        }
        /*
         * CHANGE_ORDER: must be the same change order UUID.
         */
        if (a.getCorId() == null
                || b.getCorId() == null) {
            return false;
        }
        return a.getCorId()
                .equals(b.getCorId());
    }

    private BigDecimal resolveTargetAmount(Invoice invoice){
        if (invoice.getInvoiceType().equals(InvoiceType.BASE_CONTRACT)){
            return projectRepository.findByIdAndIsDeletedFalse(
                    invoice.getProjectId()
            ).map(Project::getContractAmount)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Project", invoice.getProjectId().toString()
                    ));
        }

        return changeOrderRepository.findByIdAndIsDeletedFalse(
                invoice.getCorId()
        ).map(ChangeOrder::getAmount)
                .orElseThrow(() -> new ResourceNotFoundException("Change Order", String.valueOf(invoice.getCorId())));
    }

    private BigDecimal extractTargetAmount(Project project, ChangeOrder cor, InvoiceType invoiceType){
        if (invoiceType.equals(InvoiceType.BASE_CONTRACT)){
            if(project.getContractAmount() == null || project.getContractAmount().compareTo(BigDecimal.ZERO) <= 0){
                throw new BusinessException("Project has no contract amount set");
            }
            return project.getContractAmount();
        }
        if(cor == null || cor.getAmount() == null || cor.getAmount().compareTo(BigDecimal.ZERO) <= 0){
            throw new BusinessException("Change order has no contract amount set");
        }

        return  cor.getAmount();
    }
    private String generateCode(){
        int year = Year.now().getValue();
        Integer sequence = sequenceService.nextSequence(
                SequenceType.INVOICE, year
        );
        return String.format("INV-%d-%03d", year, sequence);
    }
}

package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.CreateProjectRequest;
import com.thewizecompany.billnova.dto.ProjectResponse;
import com.thewizecompany.billnova.dto.UpdateProjectRequest;
import com.thewizecompany.billnova.entity.ClientContact;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.PaymentAllocation;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.enums.SequenceType;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ClientContactRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.PaymentAllocationRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.responses.PageResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Year;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectService {
    private final ProjectRepository projectRepository;
    private final ClientRepository clientRepository;
    private final ClientContactRepository clientContactRepository;
    private final SequenceService sequenceService;
    private final InvoiceRepository invoiceRepository;
    private final PaymentAllocationRepository paymentAllocationRepository;

    @Transactional
    public ProjectResponse createProject(CreateProjectRequest request) {
        Clients client = clientRepository.findByIdAndIsDeletedFalse(request.getClientId())
                .orElseThrow(() -> new ResourceNotFoundException("Client", request.getClientId().toString()));

        ClientContact contact = clientContactRepository.findByIdAndIsDeletedFalse(request.getClientContactId())
                .orElseThrow(() -> new ResourceNotFoundException("Client Contact", request.getClientContactId().toString()));

        if (!contact.getClientId().equals(client.getId())) {
            throw new BusinessException("Client Contact Id and Client Id doesn't match");
        }

        Project project = Project.builder()
                .code(generateCode())
                .name(request.getName().trim())
                .status(request.isSaveAsDraft() ? ProjectStatus.DRAFT : ProjectStatus.ONGOING)
                .location(request.getLocation() != null ? request.getLocation().trim() : null)
                .contractAmount(request.getContractAmount())
                .totalAmount(request.getContractAmount())
                .clientId(request.getClientId())
                .clientContactId(request.getClientContactId())
                .build();
        Project saved = projectRepository.save(project);

        return toResponse(saved, client.getName(), contact.getName(), contact.getEmail(), false);
    }

    @Transactional
    public void deleteProject(UUID projectId) {
        Project project = findProject(projectId);

        if(!project.getStatus().equals(ProjectStatus.DRAFT)) {
            throw new BusinessException("Only DRAFT projects can be deleted");
        }
        project.markDeleted();
        projectRepository.save(project);
    }

    @Transactional
    public ProjectResponse updateProject(UUID projectId, UpdateProjectRequest request) {
        Project project = findProject(projectId);

        if (request.getClientContactId() != null) {
            ClientContact contact = clientContactRepository.findByIdAndIsDeletedFalse(request.getClientContactId())
                    .orElseThrow(() -> new ResourceNotFoundException("Client Contact", request.getClientContactId().toString()));
            if(!project.getClientId().equals(contact.getClientId())) {
                throw new BusinessException("Client Contact Id and Client Id doesn't match");
            }
            project.setClientContactId(request.getClientContactId());
        }
        if (request.getLocation() != null) {
            project.setLocation(request.getLocation().trim());
        }
        if (request.getContractAmount() != null) {
            BigDecimal alreadyInvoiced = baseContractBilled(projectId);
            if (request.getContractAmount().compareTo(alreadyInvoiced) < 0) {
                throw new BusinessException("Amount already invoiced for the project. Increase the contract amount value");
            }
            // totalAmount = contract + issued change orders, so it must move with the contract amount.
            BigDecimal delta = request.getContractAmount().subtract(nz(project.getContractAmount()));
            project.setTotalAmount(nz(project.getTotalAmount()).add(delta));
            project.setContractAmount(request.getContractAmount());
        }
        if (request.getName() != null && !request.getName().isBlank()) {
            project.setName(request.getName().trim());
        }
        Project saved = projectRepository.save(project);

        Clients client = clientRepository.findByIdAndIsDeletedFalse(saved.getClientId())
                .orElseThrow(() -> new ResourceNotFoundException("Client", saved.getClientId().toString()));
        ClientContact contact = clientContactRepository.findByIdAndIsDeletedFalse(saved.getClientContactId())
                .orElseThrow(() -> new ResourceNotFoundException("Client Contact", saved.getClientContactId().toString()));

        return toResponse(saved, client.getName(), contact.getName(), contact.getEmail(), true);
    }

    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> getAll(Pageable pageable) {
        Page<Project> page = projectRepository.findAllByIsDeletedFalse(pageable);

        return PageResponse.from(
                page.map(project -> toResponse(
                        project,
                        clientRepository.findByIdAndIsDeletedFalse(project.getClientId()).map(Clients::getName).orElse("-"),
                        clientContactRepository.findByIdAndIsDeletedFalse(project.getClientContactId()).map(ClientContact::getName).orElse("-"),
                        null,
                        true))
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> getAllByClientId(Pageable pageable, UUID clientId) {
        Clients client = clientRepository.findByIdAndIsDeletedFalse(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Client", clientId.toString()));
        Page<Project> page = projectRepository.findAllByClientIdAndIsDeletedFalse(pageable, clientId);

        return PageResponse.from(
                page.map(project -> toResponse(
                        project,
                        client.getName(),
                        clientContactRepository.findByIdAndIsDeletedFalse(project.getClientContactId()).map(ClientContact::getName).orElse("-"),
                        null,
                        true))
        );
    }

    @Transactional
    public void markLost(UUID projectId){
        Project project = findProject(projectId);
        if(project.getStatus().equals(ProjectStatus.LOST)) {
            throw new BusinessException("Project is already lost");
        }
        project.setStatus(ProjectStatus.LOST);
        invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId()).stream()
                .filter(i -> i.getStatus() == InvoiceStatus.ISSUED || i.getStatus() == InvoiceStatus.PARTIALLY_PAID)
                .forEach(i -> i.setStatus(InvoiceStatus.LOST));
        projectRepository.save(project);
    }

    @Transactional(readOnly = true)
    public ProjectResponse getProjectDetails(UUID projectId) {
        Project project = findProject(projectId);

        Clients client = clientRepository.findByIdAndIsDeletedFalse(project.getClientId())
                .orElseThrow(() -> new ResourceNotFoundException("Client", project.getClientId().toString()));

        ClientContact contact = clientContactRepository.findByIdAndIsDeletedFalse(project.getClientContactId())
                .orElseThrow(() -> new ResourceNotFoundException("Client Contact", project.getClientContactId().toString()));

        ProjectResponse.ProjectResponseBuilder builder = toBuilder(project, client.getName(), contact.getName(), contact.getEmail(), true);
        return builder
                .amountReceived(totalAmountReceived(projectId))
                .totalLostAmount(getTotalLostAmount(projectId))
                .build();
    }

    // Helpers ---------------------------------------------------------------------------------------------

    private Project findProject(UUID projectId) {
        return projectRepository.findByIdAndIsDeletedFalse(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Project", projectId.toString()));
    }

    /** Base-contract billing that counts against the contract amount: LOST invoices release their amount. */
    private BigDecimal baseContractBilled(UUID projectId) {
        return invoiceRepository.findByProjectIdAndIsDeletedFalse(projectId).stream()
                .filter(i -> i.getInvoiceType() == InvoiceType.BASE_CONTRACT)
                .filter(i -> i.getStatus() != InvoiceStatus.LOST)
                .map(Invoice::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private ProjectResponse toResponse(Project project, String clientName, String contactName,
                                       String contactEmail, boolean withPending) {
        return toBuilder(project, clientName, contactName, contactEmail, withPending).build();
    }

    private ProjectResponse.ProjectResponseBuilder toBuilder(Project project, String clientName, String contactName,
                                                             String contactEmail, boolean withPending) {
        ProjectResponse.ProjectResponseBuilder builder = ProjectResponse.builder()
                .id(project.getId())
                .code(project.getCode())
                .name(project.getName())
                .status(project.getStatus())
                .location(project.getLocation())
                .contractAmount(project.getContractAmount())
                .invoicedAmount(getTotalInvoicedAmount(project.getId()))
                .totalAmount(project.getTotalAmount())
                .amountReceived(project.getAmountReceived())
                .client(clientName)
                .clientContact(contactName)
                .clientContactEmail(contactEmail);
        if (withPending) {
            builder.pendingPaymentAmount(nz(invoiceRepository.getPendingAmountByProjectId(project.getId())));
        }
        return builder;
    }

    /** Everything that has left DRAFT (lost invoices are reported separately as totalLostAmount). */
    private BigDecimal getTotalInvoicedAmount(UUID projectId) {
        return invoiceRepository.findByProjectIdAndIsDeletedFalse(projectId).stream()
                .filter(invoice -> invoice.getStatus() != InvoiceStatus.DRAFT)
                .map(Invoice::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal allocatedTo(Invoice invoice) {
        return paymentAllocationRepository.findAllByInvoice(invoice).stream()
                .filter(allocation -> !allocation.isDeleted())
                .map(PaymentAllocation::getAllocatedAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal totalAmountReceived(UUID projectId) {
        return invoiceRepository.findByProjectIdAndIsDeletedFalse(projectId).stream()
                .filter(invoice -> invoice.getStatus() == InvoiceStatus.PAID
                        || invoice.getStatus() == InvoiceStatus.PARTIALLY_PAID
                        || invoice.getStatus() == InvoiceStatus.LOST)
                .map(this::allocatedTo)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Value of LOST invoices that was never collected. */
    public BigDecimal getTotalLostAmount(UUID projectId) {
        return invoiceRepository.findByProjectIdAndIsDeletedFalse(projectId).stream()
                .filter(invoice -> invoice.getStatus() == InvoiceStatus.LOST)
                .map(invoice -> nz(invoice.getAmount()).subtract(allocatedTo(invoice)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String generateCode() {
        int year = Year.now().getValue();
        Integer sequence = sequenceService.nextSequence(
                SequenceType.PROJECT, year
        );
        return String.format("J-TWC-%d-%03d", year, sequence);
    }
}

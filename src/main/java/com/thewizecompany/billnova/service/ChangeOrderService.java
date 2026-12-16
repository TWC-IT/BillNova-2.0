package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.ChangeOrderResponse;
import com.thewizecompany.billnova.dto.CreateChangeOrderRequest;
import com.thewizecompany.billnova.dto.UpdateChangeOrderRequest;
import com.thewizecompany.billnova.entity.ChangeOrder;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ChangeOrderRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.responses.PageResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChangeOrderService {
    private final ChangeOrderRepository changeOrderRepository;
    private final ProjectRepository projectRepository;
    private final InvoiceRepository invoiceRepository;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public ChangeOrderResponse create(CreateChangeOrderRequest request) {
        Project project = findProject(request.getProjectId());

        if (project.getStatus().equals(ProjectStatus.LOST)) {
            throw new BusinessException("Project is already lost");
        }
        ChangeOrder changeOrder = ChangeOrder.builder()
                .code(generateCode(project.getCode(), project.getId()))
                .status(ChangeOrderStatus.DRAFT)
                .amount(request.getAmount())
                .projectId(request.getProjectId())
                .metaData(request.getDescription() == null ? null : request.getDescription().trim())
                .build();
        // A DRAFT change order is not part of the project total until it is issued.
        ChangeOrder saved = changeOrderRepository.save(changeOrder);

        return toResponse(saved);
    }

    @Transactional
    public void delete(UUID id) {
        ChangeOrder cor = findChangeOrder(id);
        if (cor.getStatus().equals(ChangeOrderStatus.PAID)) {
            throw new BusinessException("Change Order is already paid");
        }
        if (invoiceRepository.existsByCorIdAndIsDeletedFalse(id)) {
            throw new BusinessException("Change Order has invoices and cannot be deleted");
        }
        // Only issued change orders were ever added to the project total.
        if (cor.getStatus().equals(ChangeOrderStatus.ISSUED)) {
            Project project = findProject(cor.getProjectId());
            project.setTotalAmount(nz(project.getTotalAmount()).subtract(cor.getAmount()));
            projectRepository.save(project);
        }
        // Soft delete only. The previous hard delete() cascaded (FK ON DELETE CASCADE) into invoices and payments.
        cor.markDeleted();
        changeOrderRepository.save(cor);
    }

    @Transactional
    public ChangeOrderResponse update(UUID id, UpdateChangeOrderRequest request){
        ChangeOrder cor = findChangeOrder(id);
        if (cor.getStatus().equals(ChangeOrderStatus.ISSUED) || cor.getStatus().equals(ChangeOrderStatus.PAID)) {
            throw new BusinessException("Change Order is already issued");
        }
        if (cor.getStatus().equals(ChangeOrderStatus.LOST)) {
            throw new BusinessException("Change Order is lost and cannot be updated");
        }
        if (request.getAmount() != null) {
            cor.setAmount(request.getAmount());
        }
        if (request.getDescription() != null && !request.getDescription().isBlank()) {
            cor.setMetaData(request.getDescription().trim());
        }

        // Draft -> issued is the only allowed transition. This is where the amount joins the project total.
        if (request.getStatus() != null && request.getStatus() != cor.getStatus()) {
            if (request.getStatus() != ChangeOrderStatus.ISSUED) {
                throw new BusinessException("Only Draft Change Orders can be issued");
            }
            cor.setStatus(ChangeOrderStatus.ISSUED);
            Project project = findProject(cor.getProjectId());
            project.setTotalAmount(nz(project.getTotalAmount()).add(cor.getAmount()));
            projectRepository.save(project);
        }
        ChangeOrder saved = changeOrderRepository.save(cor);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<ChangeOrderResponse> getAllByProjectId(Pageable pageable, UUID projectId) {
        findProject(projectId);
        Page<ChangeOrder> page = changeOrderRepository.findAllByProjectIdAndIsDeletedFalse(projectId, pageable);
        return PageResponse.from(page.map(this::toResponse));
    }

    private Project findProject(UUID projectId) {
        return projectRepository.findByIdAndIsDeletedFalse(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Project", projectId.toString()));
    }

    private ChangeOrder findChangeOrder(UUID id) {
        return changeOrderRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new ResourceNotFoundException("Change Order", id.toString()));
    }

    private ChangeOrderResponse toResponse(ChangeOrder changeOrder) {
        return ChangeOrderResponse.builder()
                .id(changeOrder.getId())
                .projectId(changeOrder.getProjectId())
                .code(changeOrder.getCode())
                .status(changeOrder.getStatus())
                .description(changeOrder.getMetaData())
                .amount(changeOrder.getAmount())
                .invoicedAmount(changeOrder.getInvoicedAmount())
                .receivedAmount(changeOrder.getReceivedAmount())
                .build();
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String generateCode(String projectCode, UUID projectId) {

        String query = """
                INSERT INTO change_order_sequences (project_id, last_sequence)
                VALUES (?, 1)
                ON CONFLICT (project_id)
                DO UPDATE SET last_sequence = change_order_sequences.last_sequence + 1
                RETURNING last_sequence;
                """;

        Integer nextSequence = jdbcTemplate.queryForObject(query, Integer.class, projectId);

        return String.format("%s-COR-%03d",projectCode, nextSequence);
    }
}

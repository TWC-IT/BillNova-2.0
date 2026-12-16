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
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChangeOrderServiceTest {

    @Mock ChangeOrderRepository changeOrderRepository;
    @Mock ProjectRepository projectRepository;
    @Mock InvoiceRepository invoiceRepository;
    @Mock JdbcTemplate jdbcTemplate;
    @InjectMocks ChangeOrderService service;

    private Project project;

    @BeforeEach
    void setUp() {
        project = TestData.project(UUID.randomUUID(), UUID.randomUUID(), "1000.00");
        when(projectRepository.findByIdAndIsDeletedFalse(project.getId())).thenReturn(Optional.of(project));
        when(changeOrderRepository.save(any(ChangeOrder.class))).thenAnswer(i -> i.getArgument(0));
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq(project.getId()))).thenReturn(3);
    }

    private ChangeOrder stored(String amount, ChangeOrderStatus status) {
        ChangeOrder cor = TestData.changeOrder(project.getId(), amount, status);
        when(changeOrderRepository.findByIdAndIsDeletedFalse(cor.getId())).thenReturn(Optional.of(cor));
        return cor;
    }

    private CreateChangeOrderRequest create(String description, String amount) {
        CreateChangeOrderRequest r = new CreateChangeOrderRequest();
        r.setProjectId(project.getId());
        r.setDescription(description);
        r.setAmount(new BigDecimal(amount));
        return r;
    }

    @Test
    void createMakesDraftWithGeneratedCodeAndDoesNotTouchProjectTotal() {
        ChangeOrderResponse response = service.create(create("  Extra work ", "300.00"));

        assertThat(response.getCode()).isEqualTo("J-TWC-2026-001-COR-003");
        assertThat(response.getStatus()).isEqualTo(ChangeOrderStatus.DRAFT);
        assertThat(response.getDescription()).isEqualTo("Extra work");      // used to be lower-cased
        assertThat(project.getTotalAmount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void createWithoutDescriptionDoesNotNpe() {
        assertThat(service.create(create(null, "10.00")).getDescription()).isNull();
    }

    @Test
    void createRejectsLostAndUnknownProject() {
        project.setStatus(ProjectStatus.LOST);
        assertThatThrownBy(() -> service.create(create("x", "1.00"))).isInstanceOf(BusinessException.class);

        CreateChangeOrderRequest r = create("x", "1.00");
        r.setProjectId(UUID.randomUUID());
        assertThatThrownBy(() -> service.create(r)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void issuingAddsTheAmountToProjectTotalOnce() {
        ChangeOrder cor = stored("300.00", ChangeOrderStatus.DRAFT);
        UpdateChangeOrderRequest r = new UpdateChangeOrderRequest();
        r.setStatus(ChangeOrderStatus.ISSUED);

        service.update(cor.getId(), r);

        assertThat(cor.getStatus()).isEqualTo(ChangeOrderStatus.ISSUED);
        assertThat(project.getTotalAmount()).isEqualByComparingTo("1300.00");
    }

    @Test
    void editingADraftAmountThenIssuingCountsOnlyTheFinalAmount() {
        // Regression: draft edits adjusted the project total (+50), then issuing added the amount again.
        ChangeOrder cor = stored("100.00", ChangeOrderStatus.DRAFT);
        UpdateChangeOrderRequest edit = new UpdateChangeOrderRequest();
        edit.setAmount(new BigDecimal("150.00"));
        service.update(cor.getId(), edit);
        assertThat(project.getTotalAmount()).isEqualByComparingTo("1000.00");

        UpdateChangeOrderRequest issue = new UpdateChangeOrderRequest();
        issue.setStatus(ChangeOrderStatus.ISSUED);
        service.update(cor.getId(), issue);

        assertThat(project.getTotalAmount()).isEqualByComparingTo("1150.00");
    }

    @Test
    void sendingTheCurrentDraftStatusIsANoOp() {
        ChangeOrder cor = stored("100.00", ChangeOrderStatus.DRAFT);
        UpdateChangeOrderRequest r = new UpdateChangeOrderRequest();
        r.setStatus(ChangeOrderStatus.DRAFT);
        r.setDescription(" new text ");

        ChangeOrderResponse response = service.update(cor.getId(), r);

        assertThat(response.getStatus()).isEqualTo(ChangeOrderStatus.DRAFT);
        assertThat(response.getDescription()).isEqualTo("new text");
    }

    @Test
    void issuedPaidAndLostChangeOrdersCannotBeUpdated() {
        for (ChangeOrderStatus status : List.of(ChangeOrderStatus.ISSUED, ChangeOrderStatus.PAID, ChangeOrderStatus.LOST)) {
            ChangeOrder cor = stored("100.00", status);
            assertThatThrownBy(() -> service.update(cor.getId(), new UpdateChangeOrderRequest()))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void draftCanOnlyMoveToIssued() {
        ChangeOrder cor = stored("100.00", ChangeOrderStatus.DRAFT);
        UpdateChangeOrderRequest r = new UpdateChangeOrderRequest();
        r.setStatus(ChangeOrderStatus.PAID);
        assertThatThrownBy(() -> service.update(cor.getId(), r)).isInstanceOf(BusinessException.class);
    }

    @Test
    void deletingADraftSoftDeletesAndLeavesTheTotalAlone() {
        // Regression: the total was reduced even though a draft was never added to it.
        ChangeOrder cor = stored("300.00", ChangeOrderStatus.DRAFT);

        service.delete(cor.getId());

        assertThat(cor.isDeleted()).isTrue();
        assertThat(project.getTotalAmount()).isEqualByComparingTo("1000.00");
        verify(changeOrderRepository, never()).delete(any());    // hard delete cascaded into invoices
        verify(changeOrderRepository).save(cor);
    }

    @Test
    void deletingAnIssuedChangeOrderReducesTheTotal() {
        project.setTotalAmount(new BigDecimal("1300.00"));
        ChangeOrder cor = stored("300.00", ChangeOrderStatus.ISSUED);

        service.delete(cor.getId());

        assertThat(project.getTotalAmount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void deleteIsBlockedForPaidOrInvoicedChangeOrders() {
        ChangeOrder paid = stored("300.00", ChangeOrderStatus.PAID);
        assertThatThrownBy(() -> service.delete(paid.getId())).isInstanceOf(BusinessException.class);

        ChangeOrder invoiced = stored("300.00", ChangeOrderStatus.ISSUED);
        when(invoiceRepository.existsByCorIdAndIsDeletedFalse(invoiced.getId())).thenReturn(true);
        assertThatThrownBy(() -> service.delete(invoiced.getId())).isInstanceOf(BusinessException.class);
        assertThat(invoiced.isDeleted()).isFalse();
    }

    @Test
    void deleteUnknownIs404() {
        assertThatThrownBy(() -> service.delete(UUID.randomUUID())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getAllByProjectMapsPage() {
        ChangeOrder cor = TestData.changeOrder(project.getId(), "10.00", ChangeOrderStatus.DRAFT);
        when(changeOrderRepository.findAllByProjectIdAndIsDeletedFalse(eq(project.getId()), any()))
                .thenReturn(new PageImpl<>(List.of(cor), PageRequest.of(0, 10), 1));

        assertThat(service.getAllByProjectId(PageRequest.of(0, 10), project.getId()).getContent()).hasSize(1);
    }

    @Test
    void getAllByUnknownProjectIs404() {
        assertThatThrownBy(() -> service.getAllByProjectId(PageRequest.of(0, 10), UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}

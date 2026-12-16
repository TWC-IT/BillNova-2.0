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
class ProjectServiceTest {

    @Mock ProjectRepository projectRepository;
    @Mock ClientRepository clientRepository;
    @Mock ClientContactRepository clientContactRepository;
    @Mock SequenceService sequenceService;
    @Mock InvoiceRepository invoiceRepository;
    @Mock PaymentAllocationRepository paymentAllocationRepository;
    @InjectMocks ProjectService service;

    private Clients client;
    private ClientContact contact;
    private Project project;

    @BeforeEach
    void setUp() {
        client = TestData.client();
        contact = TestData.contact(client.getId());
        project = TestData.project(client.getId(), contact.getId(), "1000.00");
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.of(client));
        when(clientContactRepository.findByIdAndIsDeletedFalse(contact.getId())).thenReturn(Optional.of(contact));
        when(projectRepository.findByIdAndIsDeletedFalse(project.getId())).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(i -> i.getArgument(0));
        when(sequenceService.nextSequence(eq(SequenceType.PROJECT), anyInt())).thenReturn(5);
        when(invoiceRepository.findByProjectIdAndIsDeletedFalse(any())).thenReturn(List.of());
        when(invoiceRepository.getPendingAmountByProjectId(any())).thenReturn(BigDecimal.ZERO);
        when(paymentAllocationRepository.findAllByInvoice(any())).thenReturn(List.of());
    }

    private CreateProjectRequest create(boolean draft, UUID clientId, UUID contactId) {
        CreateProjectRequest r = new CreateProjectRequest();
        r.setName("  Tower B ");
        r.setLocation(" Dehradun ");
        r.setContractAmount(new BigDecimal("5000.00"));
        r.setClientId(clientId);
        r.setClientContactId(contactId);
        r.setSaveAsDraft(draft);
        return r;
    }

    // ------------------------------------------------------------------ create

    @Test
    void createBuildsCodeKeepsNameCaseAndStartsOngoing() {
        ProjectResponse response = service.createProject(create(false, client.getId(), contact.getId()));

        ArgumentCaptor<Project> saved = ArgumentCaptor.forClass(Project.class);
        verify(projectRepository).save(saved.capture());
        assertThat(saved.getValue().getCode()).isEqualTo(String.format("J-TWC-%d-005", Year.now().getValue()));
        assertThat(saved.getValue().getName()).isEqualTo("Tower B");        // used to be lower-cased
        assertThat(saved.getValue().getLocation()).isEqualTo("Dehradun");
        assertThat(saved.getValue().getStatus()).isEqualTo(ProjectStatus.ONGOING);
        assertThat(saved.getValue().getTotalAmount()).isEqualByComparingTo("5000.00");
        assertThat(response.getClient()).isEqualTo("Acme");
    }

    @Test
    void createAsDraft() {
        service.createProject(create(true, client.getId(), contact.getId()));
        ArgumentCaptor<Project> saved = ArgumentCaptor.forClass(Project.class);
        verify(projectRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(ProjectStatus.DRAFT);
    }

    @Test
    void createRejectsContactOfAnotherClient() {
        ClientContact other = TestData.contact(UUID.randomUUID());
        when(clientContactRepository.findByIdAndIsDeletedFalse(other.getId())).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service.createProject(create(false, client.getId(), other.getId())))
                .isInstanceOf(BusinessException.class);   // was IllegalArgumentException -> HTTP 500
        verify(projectRepository, never()).save(any());
    }

    @Test
    void createRejectsUnknownClientAndContact() {
        assertThatThrownBy(() -> service.createProject(create(false, UUID.randomUUID(), contact.getId())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.createProject(create(false, client.getId(), UUID.randomUUID())))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ------------------------------------------------------------------ update

    private Invoice invoice(String amount, InvoiceStatus status, InvoiceType type) {
        return TestData.invoice(project.getId(), client.getId(), amount, status, type);
    }

    @Test
    void updateContractAmountAlsoMovesTotalAmount() {
        // total = contract + issued change orders; 1000 contract + 300 CO -> raise contract by 500
        project.setTotalAmount(new BigDecimal("1300.00"));
        UpdateProjectRequest r = new UpdateProjectRequest();
        r.setContractAmount(new BigDecimal("1500.00"));

        service.updateProject(project.getId(), r);

        assertThat(project.getContractAmount()).isEqualByComparingTo("1500.00");
        assertThat(project.getTotalAmount()).isEqualByComparingTo("1800.00");
    }

    @Test
    void updateContractAmountCannotGoBelowBaseContractBilling() {
        when(invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId()))
                .thenReturn(List.of(invoice("600.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT)));
        UpdateProjectRequest r = new UpdateProjectRequest();
        r.setContractAmount(new BigDecimal("500.00"));

        assertThatThrownBy(() -> service.updateProject(project.getId(), r)).isInstanceOf(BusinessException.class);
        assertThat(project.getContractAmount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void changeOrderAndLostInvoicesDoNotCountAgainstTheContractAmount() {
        // Regression: every invoice (incl. change-order and lost ones) was compared with the contract amount.
        when(invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId())).thenReturn(List.of(
                invoice("900.00", InvoiceStatus.ISSUED, InvoiceType.CHANGE_ORDER),
                invoice("800.00", InvoiceStatus.LOST, InvoiceType.BASE_CONTRACT),
                invoice("200.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT)));
        UpdateProjectRequest r = new UpdateProjectRequest();
        r.setContractAmount(new BigDecimal("250.00"));

        service.updateProject(project.getId(), r);

        assertThat(project.getContractAmount()).isEqualByComparingTo("250.00");
    }

    @Test
    void updateChangesNameLocationAndContact() {
        ClientContact other = TestData.contact(client.getId());
        when(clientContactRepository.findByIdAndIsDeletedFalse(other.getId())).thenReturn(Optional.of(other));
        UpdateProjectRequest r = new UpdateProjectRequest();
        r.setName(" Renamed ");
        r.setLocation(" Mussoorie ");
        r.setClientContactId(other.getId());

        service.updateProject(project.getId(), r);

        assertThat(project.getName()).isEqualTo("Renamed");
        assertThat(project.getLocation()).isEqualTo("Mussoorie");
        assertThat(project.getClientContactId()).isEqualTo(other.getId());
    }

    @Test
    void updateRejectsContactFromAnotherClient() {
        ClientContact other = TestData.contact(UUID.randomUUID());
        when(clientContactRepository.findByIdAndIsDeletedFalse(other.getId())).thenReturn(Optional.of(other));
        UpdateProjectRequest r = new UpdateProjectRequest();
        r.setClientContactId(other.getId());
        assertThatThrownBy(() -> service.updateProject(project.getId(), r)).isInstanceOf(BusinessException.class);
    }

    @Test
    void updateUnknownProjectIs404() {
        assertThatThrownBy(() -> service.updateProject(UUID.randomUUID(), new UpdateProjectRequest()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ------------------------------------------------------------------ delete / lost

    @Test
    void onlyDraftProjectsCanBeDeleted() {
        assertThatThrownBy(() -> service.deleteProject(project.getId())).isInstanceOf(BusinessException.class);
        project.setStatus(ProjectStatus.DRAFT);

        service.deleteProject(project.getId());

        assertThat(project.isDeleted()).isTrue();
    }

    @Test
    void markLostMarksOutstandingInvoicesLostButNotPaidOrDraftOnes() {
        Invoice issued = invoice("100", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT);
        Invoice partial = invoice("100", InvoiceStatus.PARTIALLY_PAID, InvoiceType.BASE_CONTRACT);
        Invoice paid = invoice("100", InvoiceStatus.PAID, InvoiceType.BASE_CONTRACT);
        Invoice draft = invoice("100", InvoiceStatus.DRAFT, InvoiceType.BASE_CONTRACT);
        when(invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId())).thenReturn(List.of(issued, partial, paid, draft));

        service.markLost(project.getId());

        assertThat(project.getStatus()).isEqualTo(ProjectStatus.LOST);
        assertThat(issued.getStatus()).isEqualTo(InvoiceStatus.LOST);
        assertThat(partial.getStatus()).isEqualTo(InvoiceStatus.LOST);
        assertThat(paid.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(draft.getStatus()).isEqualTo(InvoiceStatus.DRAFT);
    }

    @Test
    void markLostTwiceIsABusinessError() {
        project.setStatus(ProjectStatus.LOST);
        assertThatThrownBy(() -> service.markLost(project.getId())).isInstanceOf(BusinessException.class);  // was IllegalStateException
    }

    // ------------------------------------------------------------------ reads

    @Test
    void getAllReturnsProjectsEvenWhenClientWasRemoved() {
        // Regression: a missing client turned the whole listing into a 404.
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.empty());
        when(projectRepository.findAllByIsDeletedFalse(any())).thenReturn(new PageImpl<>(List.of(project), PageRequest.of(0, 10), 1));

        PageResponse<ProjectResponse> page = service.getAll(PageRequest.of(0, 10));

        assertThat(page.getContent().get(0).getClient()).isEqualTo("-");
        assertThat(page.getContent().get(0).getId()).isEqualTo(project.getId());
    }

    @Test
    void getAllByClientIncludesProjectIds() {
        // Regression: the id was missing from this endpoint's rows.
        when(projectRepository.findAllByClientIdAndIsDeletedFalse(any(), eq(client.getId())))
                .thenReturn(new PageImpl<>(List.of(project), PageRequest.of(0, 10), 1));

        PageResponse<ProjectResponse> page = service.getAllByClientId(PageRequest.of(0, 10), client.getId());

        assertThat(page.getContent().get(0).getId()).isEqualTo(project.getId());
        assertThat(page.getContent().get(0).getClient()).isEqualTo("Acme");
    }

    @Test
    void getAllByUnknownClientIs404() {
        assertThatThrownBy(() -> service.getAllByClientId(PageRequest.of(0, 10), UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void detailsIncludeInvoicedReceivedAndLostFigures() {
        Invoice draft = invoice("50.00", InvoiceStatus.DRAFT, InvoiceType.BASE_CONTRACT);
        Invoice partial = invoice("400.00", InvoiceStatus.PARTIALLY_PAID, InvoiceType.BASE_CONTRACT);
        Invoice lost = invoice("200.00", InvoiceStatus.LOST, InvoiceType.BASE_CONTRACT);
        when(invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId())).thenReturn(List.of(draft, partial, lost));
        when(paymentAllocationRepository.findAllByInvoice(partial)).thenReturn(List.of(allocation("150.00", false)));
        when(paymentAllocationRepository.findAllByInvoice(lost)).thenReturn(List.of(allocation("60.00", false), allocation("999.00", true)));

        ProjectResponse details = service.getProjectDetails(project.getId());

        assertThat(details.getInvoicedAmount()).isEqualByComparingTo("600.00");     // everything except DRAFT
        assertThat(details.getAmountReceived()).isEqualByComparingTo("210.00");     // reversed allocation ignored
        assertThat(details.getTotalLostAmount()).isEqualByComparingTo("140.00");    // 200 lost - 60 collected
        assertThat(details.getClientContactEmail()).isEqualTo("jane@example.com");
    }

    private PaymentAllocation allocation(String amount, boolean deleted) {
        PaymentAllocation a = TestData.withId(PaymentAllocation.builder().allocatedAmount(new BigDecimal(amount)).build());
        if (deleted) {
            a.markDeleted();
        }
        return a;
    }

    @Test
    void detailsOfUnknownProjectIs404() {
        assertThatThrownBy(() -> service.getProjectDetails(UUID.randomUUID())).isInstanceOf(ResourceNotFoundException.class);
    }
}

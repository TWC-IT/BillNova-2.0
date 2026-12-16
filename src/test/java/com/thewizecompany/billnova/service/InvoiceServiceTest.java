package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.CreateInvoiceRequest;
import com.thewizecompany.billnova.dto.InvoiceResponse;
import com.thewizecompany.billnova.dto.UpdateInvoiceRequest;
import com.thewizecompany.billnova.entity.ChangeOrder;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.PaymentAllocation;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.enums.BillingStatus;
import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.enums.SequenceType;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ChangeOrderRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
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
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InvoiceServiceTest {

    @Mock InvoiceRepository invoiceRepository;
    @Mock ClientRepository clientRepository;
    @Mock ProjectRepository projectRepository;
    @Mock SequenceService sequenceService;
    @Mock ChangeOrderRepository changeOrderRepository;
    @InjectMocks InvoiceService service;

    /** Tiny in-memory stand-in for the invoices table. */
    private final List<Invoice> db = new ArrayList<>();
    private Clients client;
    private Project project;

    @BeforeEach
    void setUp() {
        client = TestData.client();
        project = TestData.project(client.getId(), UUID.randomUUID(), "1000.00");
        when(projectRepository.findByIdAndIsDeletedFalse(project.getId())).thenReturn(Optional.of(project));
        when(sequenceService.nextSequence(eq(SequenceType.INVOICE), anyInt())).thenReturn(12);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(i -> {
            Invoice inv = i.getArgument(0);
            if (inv.getId() == null) {
                inv.setId(UUID.randomUUID());
            }
            if (!db.contains(inv)) {
                db.add(inv);
            }
            return inv;
        });
        when(invoiceRepository.findByProjectIdAndIsDeletedFalse(any()))
                .thenAnswer(i -> db.stream().filter(x -> !x.isDeleted()).toList());
    }

    private Invoice existing(String amount, InvoiceStatus status, InvoiceType type, UUID corId) {
        Invoice inv = TestData.invoice(project.getId(), client.getId(), amount, status, type);
        inv.setCorId(corId);
        db.add(inv);
        when(invoiceRepository.findByIdAndIsDeletedFalse(inv.getId())).thenReturn(Optional.of(inv));
        return inv;
    }

    private ChangeOrder changeOrder(String amount, ChangeOrderStatus status) {
        ChangeOrder cor = TestData.changeOrder(project.getId(), amount, status);
        when(changeOrderRepository.findByIdAndIsDeletedFalse(cor.getId())).thenReturn(Optional.of(cor));
        return cor;
    }

    private CreateInvoiceRequest base(String amount, String percentage) {
        CreateInvoiceRequest r = new CreateInvoiceRequest();
        r.setProjectId(project.getId());
        r.setInvoiceType(InvoiceType.BASE_CONTRACT);
        r.setAmount(amount == null ? null : new BigDecimal(amount));
        r.setPercentage(percentage == null ? null : new BigDecimal(percentage));
        return r;
    }

    // ------------------------------------------------------------------ create

    @Test
    void createByAmountIssuesPartialInvoiceWithGeneratedCode() {
        InvoiceResponse response = service.create(base("250.00", null));

        assertThat(response.getInvoiceNumber()).isEqualTo(String.format("INV-%d-012", Year.now().getValue()));
        assertThat(response.getStatus()).isEqualTo(InvoiceStatus.ISSUED);
        assertThat(response.getAmount()).isEqualByComparingTo("250.00");
        assertThat(db.get(0).getBillingStatus()).isEqualTo(BillingStatus.PARTIAL);
        assertThat(db.get(0).getInvoiceDate()).isEqualTo(LocalDate.now());
    }

    @Test
    void createByPercentageUsesContractAmount() {
        service.create(base(null, "25"));
        assertThat(db.get(0).getAmount()).isEqualByComparingTo("250.00");
    }

    @Test
    void createRoundsAmountToTwoDecimals() {
        service.create(base("10.005", null));
        assertThat(db.get(0).getAmount()).isEqualByComparingTo("10.01");
    }

    @Test
    void createAsDraft() {
        CreateInvoiceRequest r = base("100", null);
        r.setDraft(true);
        assertThat(service.create(r).getStatus()).isEqualTo(InvoiceStatus.DRAFT);
    }

    @Test
    void billingTheWholeContractIsFullAndFinal() {
        service.create(base("1000.00", null));
        assertThat(db.get(0).getBillingStatus()).isEqualTo(BillingStatus.FULL_AND_FINAL);
    }

    @Test
    void overbillingIsRejectedAndReportsTheRemainder() {
        existing("800.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT, null);

        assertThatThrownBy(() -> service.create(base("300.00", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Overbilling")
                .hasMessageContaining("200");
    }

    @Test
    void lostInvoicesReleaseTheirAmountForRebilling() {
        // Regression: LOST invoices still counted, so a lost invoice could never be re-issued.
        existing("900.00", InvoiceStatus.LOST, InvoiceType.BASE_CONTRACT, null);

        InvoiceResponse response = service.create(base("900.00", null));

        assertThat(response.getAmount()).isEqualByComparingTo("900.00");
    }

    @Test
    void createRequiresAmountOrPercentage() {
        assertThatThrownBy(() -> service.create(base(null, null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.create(base("0", "0"))).isInstanceOf(BusinessException.class);
    }

    @Test
    void createRejectsLostProjectAndUnknownProject() {
        project.setStatus(ProjectStatus.LOST);
        assertThatThrownBy(() -> service.create(base("10", null))).isInstanceOf(BusinessException.class);

        CreateInvoiceRequest r = base("10", null);
        r.setProjectId(UUID.randomUUID());
        assertThatThrownBy(() -> service.create(r)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void changeOrderInvoiceNeedsAChangeOrderId() {
        CreateInvoiceRequest r = base("10", null);
        r.setInvoiceType(InvoiceType.CHANGE_ORDER);
        assertThatThrownBy(() -> service.create(r)).isInstanceOf(BusinessException.class);
    }

    @Test
    void changeOrderInvoiceRejectsDraftLostAndForeignChangeOrders() {
        for (ChangeOrderStatus status : List.of(ChangeOrderStatus.DRAFT, ChangeOrderStatus.LOST)) {
            ChangeOrder cor = changeOrder("400.00", status);
            CreateInvoiceRequest r = base("10", null);
            r.setInvoiceType(InvoiceType.CHANGE_ORDER);
            r.setChangeOrderId(cor.getId());
            assertThatThrownBy(() -> service.create(r)).isInstanceOf(BusinessException.class);
        }
        ChangeOrder foreign = TestData.changeOrder(UUID.randomUUID(), "400.00", ChangeOrderStatus.ISSUED);
        when(changeOrderRepository.findByIdAndIsDeletedFalse(foreign.getId())).thenReturn(Optional.of(foreign));
        CreateInvoiceRequest r = base("10", null);
        r.setInvoiceType(InvoiceType.CHANGE_ORDER);
        r.setChangeOrderId(foreign.getId());
        assertThatThrownBy(() -> service.create(r)).isInstanceOf(BusinessException.class);
    }

    @Test
    void changeOrderInvoiceUpdatesTheChangeOrdersInvoicedAmount() {
        // Regression: ChangeOrder.invoicedAmount stayed 0 forever.
        ChangeOrder cor = changeOrder("400.00", ChangeOrderStatus.ISSUED);
        CreateInvoiceRequest r = base("150.00", null);
        r.setInvoiceType(InvoiceType.CHANGE_ORDER);
        r.setChangeOrderId(cor.getId());

        service.create(r);

        assertThat(db.get(0).getCorId()).isEqualTo(cor.getId());
        assertThat(cor.getInvoicedAmount()).isEqualByComparingTo("150.00");
    }

    @Test
    void changeOrderBillingIsTrackedPerChangeOrder() {
        ChangeOrder cor = changeOrder("400.00", ChangeOrderStatus.ISSUED);
        existing("1000.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT, null);   // base contract fully billed
        CreateInvoiceRequest r = base("400.00", null);
        r.setInvoiceType(InvoiceType.CHANGE_ORDER);
        r.setChangeOrderId(cor.getId());

        assertThat(service.create(r).getAmount()).isEqualByComparingTo("400.00");
    }

    // ------------------------------------------------------------------ update

    private UpdateInvoiceRequest update(String amount, String percentage, InvoiceStatus status) {
        UpdateInvoiceRequest r = new UpdateInvoiceRequest();
        r.setAmount(amount == null ? null : new BigDecimal(amount));
        r.setPercentage(percentage == null ? null : new BigDecimal(percentage));
        r.setStatus(status);
        return r;
    }

    @Test
    void updateWithoutStatusDoesNotNpe() {
        // Regression: request.getStatus().equals(...) threw NPE when status was omitted.
        Invoice inv = existing("100.00", InvoiceStatus.DRAFT, InvoiceType.BASE_CONTRACT, null);

        InvoiceResponse response = service.update(inv.getId(), update(null, null, null));

        assertThat(response.getStatus()).isEqualTo(InvoiceStatus.DRAFT);
    }

    @Test
    void changingTheAmountRevertsToDraftAndRecalculatesBillingStatus() {
        Invoice inv = existing("100.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT, null);

        service.update(inv.getId(), update("1000.00", null, null));

        assertThat(inv.getAmount()).isEqualByComparingTo("1000.00");
        assertThat(inv.getStatus()).isEqualTo(InvoiceStatus.DRAFT);
        assertThat(inv.getBillingStatus()).isEqualTo(BillingStatus.FULL_AND_FINAL);
    }

    @Test
    void updateByPercentage() {
        Invoice inv = existing("100.00", InvoiceStatus.DRAFT, InvoiceType.BASE_CONTRACT, null);
        service.update(inv.getId(), update(null, "10", null));
        assertThat(inv.getAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    void draftCanBeIssuedAndAmountChangeAndIssueCombine() {
        Invoice inv = existing("100.00", InvoiceStatus.DRAFT, InvoiceType.BASE_CONTRACT, null);
        assertThat(service.update(inv.getId(), update(null, null, InvoiceStatus.ISSUED)).getStatus())
                .isEqualTo(InvoiceStatus.ISSUED);

        Invoice other = existing("100.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT, null);
        assertThat(service.update(other.getId(), update("120.00", null, InvoiceStatus.ISSUED)).getStatus())
                .isEqualTo(InvoiceStatus.ISSUED);
    }

    @Test
    void updateAppliesInvoiceDate() {
        // Regression: invoiceDate in the request was silently ignored.
        Invoice inv = existing("100.00", InvoiceStatus.DRAFT, InvoiceType.BASE_CONTRACT, null);
        UpdateInvoiceRequest r = update(null, null, null);
        r.setInvoiceDate(LocalDate.of(2026, 3, 1));

        service.update(inv.getId(), r);

        assertThat(inv.getInvoiceDate()).isEqualTo(LocalDate.of(2026, 3, 1));
    }

    @Test
    void updateCannotExceedTheContractAndIgnoresLostInvoices() {
        existing("700.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT, null);
        existing("900.00", InvoiceStatus.LOST, InvoiceType.BASE_CONTRACT, null);
        Invoice inv = existing("100.00", InvoiceStatus.DRAFT, InvoiceType.BASE_CONTRACT, null);

        assertThatThrownBy(() -> service.update(inv.getId(), update("400.00", null, null)))
                .isInstanceOf(BusinessException.class);
        service.update(inv.getId(), update("300.00", null, null));      // 700 + 300 == 1000, lost one ignored
        assertThat(inv.getAmount()).isEqualByComparingTo("300.00");
    }

    @Test
    void paidPartiallyPaidAndLostInvoicesCannotBeUpdated() {
        for (InvoiceStatus status : List.of(InvoiceStatus.PAID, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.LOST)) {
            Invoice inv = existing("100.00", status, InvoiceType.BASE_CONTRACT, null);
            assertThatThrownBy(() -> service.update(inv.getId(), update("50", null, null)))
                    .isInstanceOf(BusinessException.class);   // "Cannot update Lost invoices" was an IllegalArgumentException
        }
    }

    @Test
    void updateUnknownInvoiceIs404() {
        assertThatThrownBy(() -> service.update(UUID.randomUUID(), update("1", null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ------------------------------------------------------------------ delete / lost

    @Test
    void deleteSoftDeletesUnpaidInvoiceAndResyncsChangeOrder() {
        ChangeOrder cor = changeOrder("400.00", ChangeOrderStatus.ISSUED);
        Invoice inv = existing("150.00", InvoiceStatus.ISSUED, InvoiceType.CHANGE_ORDER, cor.getId());
        cor.setInvoicedAmount(new BigDecimal("150.00"));

        service.delete(inv.getId());

        assertThat(inv.isDeleted()).isTrue();
        assertThat(cor.getInvoicedAmount()).isEqualByComparingTo("0");
    }

    @Test
    void paidAndPartiallyPaidInvoicesCannotBeDeleted() {
        Invoice paid = existing("100", InvoiceStatus.PAID, InvoiceType.BASE_CONTRACT, null);
        Invoice partial = existing("100", InvoiceStatus.PARTIALLY_PAID, InvoiceType.BASE_CONTRACT, null);
        assertThatThrownBy(() -> service.delete(paid.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.delete(partial.getId())).isInstanceOf(BusinessException.class)
                .hasMessageContaining("lost");
    }

    @Test
    void markLostWorksForOutstandingInvoicesOnly() {
        Invoice partial = existing("100", InvoiceStatus.PARTIALLY_PAID, InvoiceType.BASE_CONTRACT, null);
        assertThat(service.markLost(partial.getId()).getStatus()).isEqualTo(InvoiceStatus.LOST);

        Invoice paid = existing("100", InvoiceStatus.PAID, InvoiceType.BASE_CONTRACT, null);
        assertThatThrownBy(() -> service.markLost(paid.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.markLost(partial.getId())).isInstanceOf(BusinessException.class);
    }

    @Test
    void markLostReducesChangeOrderInvoicedAmount() {
        ChangeOrder cor = changeOrder("400.00", ChangeOrderStatus.ISSUED);
        Invoice inv = existing("150.00", InvoiceStatus.ISSUED, InvoiceType.CHANGE_ORDER, cor.getId());
        cor.setInvoicedAmount(new BigDecimal("150.00"));

        service.markLost(inv.getId());

        assertThat(cor.getInvoicedAmount()).isEqualByComparingTo("0");
    }

    @Test
    void anInvoiceWithLivePaymentsCannotBeDeletedEvenWhenLost() {
        // Regression: a LOST invoice carrying payments could be deleted, orphaning those payments.
        Invoice inv = existing("100", InvoiceStatus.LOST, InvoiceType.BASE_CONTRACT, null);
        PaymentAllocation allocation = TestData.withId(PaymentAllocation.builder()
                .allocatedAmount(new BigDecimal("40")).invoice(inv).build());
        inv.getAllocations().add(allocation);

        assertThatThrownBy(() -> service.delete(inv.getId()))
                .isInstanceOf(BusinessException.class).hasMessageContaining("payments");
        assertThat(inv.isDeleted()).isFalse();

        allocation.markDeleted();      // the payment was reversed
        service.delete(inv.getId());
        assertThat(inv.isDeleted()).isTrue();
    }

    @Test
    void billingStatusIsRecalculatedWhenASiblingInvoiceIsLost() {
        // Regression: FULL_AND_FINAL was written once and stayed after the other invoice was lost.
        service.create(base("400.00", null));
        service.create(base("600.00", null));
        Invoice first = db.get(0);
        Invoice second = db.get(1);
        when(invoiceRepository.findByIdAndIsDeletedFalse(first.getId())).thenReturn(Optional.of(first));
        assertThat(first.getBillingStatus()).isEqualTo(BillingStatus.PARTIAL);
        assertThat(second.getBillingStatus()).isEqualTo(BillingStatus.FULL_AND_FINAL);

        service.markLost(first.getId());

        assertThat(second.getBillingStatus()).isEqualTo(BillingStatus.PARTIAL);
    }

    // ------------------------------------------------------------------ reads

    @Test
    void getByIdMapsInvoice() {
        Invoice inv = existing("100", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT, null);
        assertThat(service.getById(inv.getId()).getInvoiceNumber()).isEqualTo("INV-2026-001");
    }

    @Test
    void getByIdIncludesPaymentFiguresAndNames() {
        // Regression: the single-invoice response had no paid / remaining amounts and no project or client name.
        Invoice inv = existing("100.00", InvoiceStatus.PARTIALLY_PAID, InvoiceType.BASE_CONTRACT, null);
        inv.setAmountPaid(new BigDecimal("40.00"));
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.of(client));

        InvoiceResponse response = service.getById(inv.getId());

        assertThat(response.getAmountPaid()).isEqualByComparingTo("40.00");
        assertThat(response.getRemainingAmount()).isEqualByComparingTo("60.00");
        assertThat(response.getBillingStatus()).isEqualTo(BillingStatus.PARTIAL);
        assertThat(response.getProjectName()).isEqualTo("Tower A");
        assertThat(response.getClientName()).isEqualTo("Acme");
        assertThat(response.getClientId()).isEqualTo(client.getId());
    }

    @Test
    void searchTextIsTreatedLiterally() {
        // Regression: "%" or "_" typed in the search box matched every invoice.
        when(invoiceRepository.getAll(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        service.getAll("50%_off", null, null, null, PageRequest.of(0, 20));

        ArgumentCaptor<String> search = ArgumentCaptor.forClass(String.class);
        verify(invoiceRepository).getAll(search.capture(), any(), any(), any(), any(Pageable.class));
        assertThat(search.getValue()).isEqualTo("50\\%\\_off");
    }

    @Test
    void getAllFillsNamesWithOneLookupPerPageAndDropsTheSort() {
        Invoice a = existing("100", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT, null);
        Invoice orphan = TestData.invoice(UUID.randomUUID(), UUID.randomUUID(), "5", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT);
        when(invoiceRepository.getAll(any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(a, orphan), PageRequest.of(0, 20), 2));
        when(projectRepository.findAllById(any())).thenReturn(List.of(project));
        when(clientRepository.findAllById(any())).thenReturn(List.of(client));

        PageResponse<InvoiceResponse> page = service.getAll(" ", "ISSUED", null, null,
                PageRequest.of(0, 20, Sort.by("invalid; DROP TABLE")));

        assertThat(page.getContent().get(0).getProjectName()).isEqualTo("Tower A");
        assertThat(page.getContent().get(0).getClientName()).isEqualTo("Acme");
        assertThat(page.getContent().get(1).getProjectName()).isEqualTo("Unnamed Project");
        assertThat(page.getContent().get(1).getClientName()).isEqualTo("-");

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        ArgumentCaptor<String> search = ArgumentCaptor.forClass(String.class);
        verify(invoiceRepository).getAll(search.capture(), eq("ISSUED"), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getSort().isUnsorted()).isTrue();
        assertThat(search.getValue()).isNull();    // blank search is treated as "no filter"
        verify(projectRepository).findAllById(any(Set.class));
    }
}

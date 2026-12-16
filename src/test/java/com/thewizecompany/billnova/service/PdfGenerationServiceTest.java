package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.entity.ChangeOrder;
import com.thewizecompany.billnova.entity.ClientContact;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.entity.Template;
import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ChangeOrderRepository;
import com.thewizecompany.billnova.repository.ClientContactRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.InvoiceRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.repository.TemplateRepository;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PdfGenerationServiceTest {

    private static final String HTML = """
            <html xmlns:th="http://www.thymeleaf.org"><head><meta charset="UTF-8"></head>
            <body>
              <p th:text="${invoiceNumber}">INV</p>
              <p th:text="${clientName}">client</p>
              <p th:text="${companyName}">company</p>
              <p th:each="p : ${payments}" th:text="${p.code}">pay</p>
              <br>
            </body></html>
            """;

    @Mock TemplateRepository templateRepository;
    @Mock InvoiceRepository invoiceRepository;
    @Mock ProjectRepository projectRepository;
    @Mock ClientRepository clientRepository;
    @Mock ClientContactRepository clientContactRepository;
    @Mock ChangeOrderRepository changeOrderRepository;

    private PdfGenerationService service;
    private Clients client;
    private ClientContact contact;
    private Project project;
    private Invoice invoice;
    private Template template;

    @BeforeEach
    void setUp() {
        service = new PdfGenerationService(templateRepository, invoiceRepository, projectRepository, clientRepository,
                clientContactRepository, changeOrderRepository, TestData.props());

        client = TestData.client();
        contact = TestData.contact(client.getId());
        project = TestData.project(client.getId(), contact.getId(), "1000.00");
        invoice = TestData.invoice(project.getId(), client.getId(), "250.00", InvoiceStatus.ISSUED, InvoiceType.BASE_CONTRACT);
        template = TestData.withId(Template.builder().name("t").content(HTML).isDefault(true).build());

        when(invoiceRepository.findByIdAndIsDeletedFalse(invoice.getId())).thenReturn(Optional.of(invoice));
        when(invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId())).thenReturn(List.of(invoice));
        when(templateRepository.findByIdAndIsDeletedFalse(template.getId())).thenReturn(Optional.of(template));
        when(templateRepository.getDefaultTemplateId()).thenReturn(Optional.of(template.getId()));
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.of(client));
        when(clientContactRepository.findByIdAndIsDeletedFalse(contact.getId())).thenReturn(Optional.of(contact));
        when(projectRepository.findByIdAndIsDeletedFalse(project.getId())).thenReturn(Optional.of(project));
    }

    private static void assertPdf(byte[] bytes) {
        assertThat(bytes).hasSizeGreaterThan(300);
        assertThat(new String(bytes, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
    }

    @Test
    void rendersAPdfFromTheChosenTemplate() {
        assertPdf(service.generateInvoicePdf(invoice.getId(), template.getId()));
    }

    @Test
    void fallsBackToTheDefaultTemplate() {
        assertPdf(service.generateInvoicePdf(invoice.getId(), null));
    }

    @Test
    void noTemplateAndNoDefaultIsABusinessError() {
        when(templateRepository.getDefaultTemplateId()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.generateInvoicePdf(invoice.getId(), null)).isInstanceOf(BusinessException.class);
    }

    @Test
    void unknownInvoiceTemplateOrProjectIs404() {
        assertThatThrownBy(() -> service.generateInvoicePdf(UUID.randomUUID(), template.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.generateInvoicePdf(invoice.getId(), UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
        when(projectRepository.findByIdAndIsDeletedFalse(project.getId())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.generateInvoicePdf(invoice.getId(), template.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aRemovedClientDoesNotBreakTheDocument() {
        // Regression: `assert client != null` followed by client.getBillingAddress() -> NPE.
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.empty());
        assertPdf(service.generateInvoicePdf(invoice.getId(), template.getId()));
    }

    @Test
    void baseContractInvoiceDoesNotLookUpAChangeOrder() {
        // Regression: findById(null) was called for every BASE_CONTRACT invoice.
        service.generateInvoicePdf(invoice.getId(), template.getId());
        org.mockito.Mockito.verifyNoInteractions(changeOrderRepository);
    }

    @Test
    void changeOrderInvoiceRendersWithItsChangeOrder() {
        ChangeOrder cor = TestData.changeOrder(project.getId(), "400.00", ChangeOrderStatus.ISSUED);
        invoice.setInvoiceType(InvoiceType.CHANGE_ORDER);
        invoice.setCorId(cor.getId());
        when(changeOrderRepository.findByIdAndIsDeletedFalse(cor.getId())).thenReturn(Optional.of(cor));

        assertPdf(service.generateInvoicePdf(invoice.getId(), template.getId()));
    }

    @Test
    void changeOrderInvoiceWithMissingChangeOrderIs404() {
        invoice.setInvoiceType(InvoiceType.CHANGE_ORDER);
        invoice.setCorId(UUID.randomUUID());
        when(changeOrderRepository.findByIdAndIsDeletedFalse(invoice.getCorId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.generateInvoicePdf(invoice.getId(), template.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}

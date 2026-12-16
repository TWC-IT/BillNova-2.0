package com.thewizecompany.billnova.service;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.thewizecompany.billnova.config.AppProperties;
import com.thewizecompany.billnova.entity.ChangeOrder;
import com.thewizecompany.billnova.entity.ClientContact;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.PaymentAllocation;
import com.thewizecompany.billnova.entity.Project;
import com.thewizecompany.billnova.entity.Template;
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
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
public class PdfGenerationService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final TemplateRepository templateRepository;
    private final InvoiceRepository invoiceRepository;
    private final ProjectRepository projectRepository;
    private final ClientRepository clientRepository;
    private final ClientContactRepository clientContactRepository;
    private final ChangeOrderRepository changeOrderRepository;
    private final AppProperties appProperties;

    /** Built once: creating an engine per request is expensive and leaks template-cache state. */
    private final SpringTemplateEngine inlineTemplateEngine;

    public PdfGenerationService(TemplateRepository templateRepository,
                                InvoiceRepository invoiceRepository,
                                ProjectRepository projectRepository,
                                ClientRepository clientRepository,
                                ClientContactRepository clientContactRepository,
                                ChangeOrderRepository changeOrderRepository,
                                AppProperties appProperties) {
        this.templateRepository = templateRepository;
        this.invoiceRepository = invoiceRepository;
        this.projectRepository = projectRepository;
        this.clientRepository = clientRepository;
        this.clientContactRepository = clientContactRepository;
        this.changeOrderRepository = changeOrderRepository;
        this.appProperties = appProperties;

        // The database HTML is treated as an inline Thymeleaf template.
        StringTemplateResolver resolver = new StringTemplateResolver();
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCacheable(false);
        this.inlineTemplateEngine = new SpringTemplateEngine();
        this.inlineTemplateEngine.setTemplateResolver(resolver);
    }

    @Transactional(readOnly = true)
    public byte[] generateInvoicePdf(
            UUID invoiceId,
            UUID templateId) {

        Invoice invoice = invoiceRepository
                .findByIdAndIsDeletedFalse(invoiceId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Invoice", invoiceId.toString()
                        )
                );

        if (templateId == null){
            templateId = templateRepository.getDefaultTemplateId()
                    .orElseThrow(() -> new BusinessException("Provide template id or set a default template"));
        }

        UUID finalTemplateId = templateId;
        Template template = templateRepository.findByIdAndIsDeletedFalse(templateId)
                .orElseThrow(() -> new ResourceNotFoundException("Template", finalTemplateId.toString()));

        Context ctx = new Context();

        // Invoice fields -------------------------------------------------------------------------------
        ctx.setVariable("companyLogo", loadLogoAsBase64());
        ctx.setVariable("invoiceNumber", invoice.getCode());
        String invoiceDate = invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DATE_FORMAT) : "N/A";
        ctx.setVariable("invoiceDate", invoiceDate);
        ctx.setVariable("dueDate", "N/A");
        ctx.setVariable("targetType", invoice.getInvoiceType().name());
        ctx.setVariable("status", invoice.getStatus().name());
        BigDecimal amount = Objects.requireNonNullElse(invoice.getAmount(), BigDecimal.ZERO);
        BigDecimal remaining = amount.subtract(Objects.requireNonNullElse(invoice.getAmountPaid(), BigDecimal.ZERO));
        ctx.setVariable("subtotal", amount);
        ctx.setVariable("totalAmount", amount);
        ctx.setVariable("amountPaid", Objects.requireNonNullElse(invoice.getAmountPaid(), BigDecimal.ZERO));
        ctx.setVariable("outstandingAmount", remaining);
        ctx.setVariable("paymentStatus", remaining.compareTo(BigDecimal.ZERO) == 0 ? "Full & Final" : "Partial");
        ctx.setVariable("discount", "0");
        ctx.setVariable("shipping", "0");
        ctx.setVariable("taxAmount", "0");
        ctx.setVariable("taxPercentage", "0");

        // Client fields --------------------------------------------------------------------------------
        Clients client = invoice.getClientId() == null ? null
                : clientRepository.findByIdAndIsDeletedFalse(invoice.getClientId()).orElse(null);
        ctx.setVariable("clientName", client != null ? client.getName() : "");
        ctx.setVariable("clientAddress", client != null ? client.getBillingAddress() : "");
        ctx.setVariable("clientEmail", client != null ? client.getEmail() : "");
        ctx.setVariable("clientGst", "N/A");

        // Change order fields --------------------------------------------------------------------------
        ChangeOrder changeOrder = invoice.getCorId() == null
                ? null
                : changeOrderRepository.findByIdAndIsDeletedFalse(invoice.getCorId()).orElse(null);
        ctx.setVariable("changeOrderNumber", changeOrder != null ? changeOrder.getCode() : "");
        ctx.setVariable("changeOrderAmount", changeOrder != null ? changeOrder.getAmount() : BigDecimal.ZERO);

        // Project fields -------------------------------------------------------------------------------
        Project project = projectRepository
                .findByIdAndIsDeletedFalse(invoice.getProjectId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project", invoice.getProjectId().toString()
                ));
        ctx.setVariable("projectNumber", project.getCode());
        ctx.setVariable("projectName", project.getName());
        ctx.setVariable("contractAmount", project.getContractAmount());

        ClientContact contact = clientContactRepository
                .findByIdAndIsDeletedFalse(project.getClientContactId())
                .orElse(null);
        ctx.setVariable("contactName", contact != null ? contact.getName() : "");
        ctx.setVariable("contactEmail", contact != null ? contact.getEmail() : "");

        // Invoice target amount ------------------------------------------------------------------------
        BigDecimal targetAmount;
        if (invoice.getInvoiceType() == InvoiceType.BASE_CONTRACT) {
            targetAmount = project.getContractAmount();
        } else {
            if (changeOrder == null) {
                throw new ResourceNotFoundException(
                        "Change Order",
                        String.valueOf(invoice.getCorId())
                );
            }
            targetAmount = changeOrder.getAmount();
        }
        ctx.setVariable("targetAmount", targetAmount);

        // Previous invoices for the same billing target (LOST ones were never really billed) -----------
        List<Invoice> previousInvoices =
                invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId())
                        .stream()
                        .filter(i -> !i.getId().equals(invoice.getId()))
                        .filter(i -> i.getInvoiceType() == invoice.getInvoiceType())
                        .filter(i -> i.getStatus() != InvoiceStatus.LOST)
                        .filter(i ->
                                invoice.getInvoiceType() != InvoiceType.CHANGE_ORDER
                                        || Objects.equals(i.getCorId(), invoice.getCorId())
                        )
                        .toList();

        BigDecimal previousTotal = previousInvoices.stream()
                .map(Invoice::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal invoicePercentage = BigDecimal.ZERO;
        if (targetAmount != null && targetAmount.compareTo(BigDecimal.ZERO) > 0) {
            invoicePercentage = invoice.getAmount()
                    .multiply(BigDecimal.valueOf(100))
                    .divide(targetAmount, 2, RoundingMode.HALF_UP);
        }

        BigDecimal remainingToInvoice = (targetAmount == null ? BigDecimal.ZERO : targetAmount)
                .subtract(previousTotal)
                .subtract(invoice.getAmount());

        ctx.setVariable("previousInvoices", previousInvoices);
        ctx.setVariable("previousTotal", previousTotal);
        ctx.setVariable("invoicePercentage", invoicePercentage);
        ctx.setVariable("remainingToInvoice", remainingToInvoice);
        ctx.setVariable("totalBilledToDate", previousTotal.add(invoice.getAmount()));
        ctx.setVariable("Due Amount ",project.getTotalAmount().subtract(project.getAmountReceived()));

        // Payments (reversed payments are soft-deleted and must not show up) --------------------------
        var payments = invoice.getAllocations().stream()
                .filter(a -> !a.isDeleted())
                .map(PaymentAllocation::getPayment)
                .filter(p -> !p.isDeleted())
                .toList();
        ctx.setVariable("payments", payments);

        // Company info (app.company.*) ------------------------------------------------------------------
        AppProperties.Company company = appProperties.getCompany();
        ctx.setVariable("companyName", company.getName());
        ctx.setVariable("companyAddress", company.getAddress());
        ctx.setVariable("companyGst", company.getGst());
        ctx.setVariable("companyEmail", company.getEmail());
        ctx.setVariable("companyPhone", company.getPhone());

        return renderToPdf(template.getContent(), ctx);
    }

    private String loadLogoAsBase64() {
        try {
            // Verify if your file is in "static/LOGO_01.png" or "static/images/LOGO_01.png"
            ClassPathResource resource = new ClassPathResource("static/LOGO_01.png");
            if (!resource.exists()) {
                log.error("Company logo not found at {}", resource.getPath());
                return "";
            }
            byte[] imageBytes = resource.getInputStream().readAllBytes();
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(imageBytes);
        } catch (IOException e) {
            log.error("Failed to load company logo", e);
            return "";
        }
    }


    private byte[] renderToPdf(String templateContent, Context context) {
        try {
            String renderedHtml = inlineTemplateEngine.process(templateContent, context);

            // Normalise whatever HTML the template author wrote into well-formed XHTML for the PDF renderer.
            Document document = Jsoup.parse(renderedHtml);
            document.outputSettings()
                    .syntax(Document.OutputSettings.Syntax.xml)
                    .escapeMode(Entities.EscapeMode.xhtml);
            String xhtml = document.html();

            try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
                PdfRendererBuilder builder = new PdfRendererBuilder();
                builder.useFastMode();
                builder.withHtmlContent(xhtml, null);
                builder.toStream(outputStream);
                builder.run();
                return outputStream.toByteArray();
            }
        } catch (Exception e) {
            log.error("PDF generation failed: {}", e.getMessage(), e);
            throw new BusinessException(
                    "Failed to generate PDF: " + e.getMessage()
            );
        }
    }
}

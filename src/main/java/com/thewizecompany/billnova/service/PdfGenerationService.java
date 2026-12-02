package com.thewizecompany.billnova.service;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.thewizecompany.billnova.entity.Invoice;
import com.thewizecompany.billnova.entity.PaymentAllocation;
import com.thewizecompany.billnova.entity.Template;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.*;
import com.thewizecompany.billnova.enums.InvoiceType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.templatemode.TemplateMode;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class PdfGenerationService {

    private final TemplateService templateService;
    private final TemplateRepository templateRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;
    private final ProjectRepository projectRepository;
    private final ClientRepository clientRepository;
    private final ClientContactRepository clientContactRepository;
    private final SpringTemplateEngine templateEngine;
    private final ChangeOrderRepository changeOrderRepository;

    private  static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @Transactional(readOnly = true)
    public byte[] generateInvoicePdf(UUID invoiceId, UUID templateId) {

        Invoice invoice = invoiceRepository
                .findByIdAndIsDeletedFalse(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invoiceId.toString()));

        if (templateId == null) {
            templateId = templateRepository.getDefaultTemplateId()
                    .orElseThrow(() -> new BusinessException("Provide template id or set a default template"));
        }

        UUID finalTemplateId = templateId;
        Template template = templateRepository.findByIdAndIsDeletedFalse(finalTemplateId)
                .orElseThrow(() -> new ResourceNotFoundException("Template not found with id: ", finalTemplateId.toString()));

        Context ctx = new Context();

        // Invoice fields (null-safe)
        BigDecimal amount = Objects.requireNonNullElse(invoice.getAmount(), BigDecimal.ZERO);
        BigDecimal amountPaid = Objects.requireNonNullElse(invoice.getAmountPaid(), BigDecimal.ZERO);
        BigDecimal remainingAmount = Objects.requireNonNullElse(invoice.getRemainingAmount(), BigDecimal.ZERO);

        ctx.setVariable("companyLogo", loadLogoAsBase64());
        ctx.setVariable("invoiceNumber", invoice.getCode());
        ctx.setVariable("invoiceDate", invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DATE_FORMAT) : "N/A");
        ctx.setVariable("dueDate", "N/A");
        ctx.setVariable("targetType", invoice.getInvoiceType() != null ? invoice.getInvoiceType().name() : "");
        ctx.setVariable("status", invoice.getStatus() != null ? invoice.getStatus().name() : "");

        ctx.setVariable("subtotal", amount);
        ctx.setVariable("totalAmount", amount);
        ctx.setVariable("amountPaid", amountPaid);
        ctx.setVariable("outstandingAmount", remainingAmount);
        ctx.setVariable("paymentStatus", remainingAmount.compareTo(BigDecimal.ZERO) == 0 ? "Full & Final" : "Partial");
        ctx.setVariable("discount", "0");
        ctx.setVariable("shipping", "0");

        // Client fields (null-safe)
        var client = invoice.getClientId() != null
                ? clientRepository.findByIdAndIsDeletedFalse(invoice.getClientId()).orElse(null)
                : null;

        ctx.setVariable("clientName", client != null ? client.getName() : "");
        ctx.setVariable("clientAddress", client != null ? client.getBillingAddress() : "");
        ctx.setVariable("clientEmail", client != null ? client.getEmail() : "");
        ctx.setVariable("clientGst", "N/A"); // adjust getter if named differently

        // Change Order fields (null-safe corId)
        var changeOrder = invoice.getCorId() != null
                ? changeOrderRepository.findByIdAndIsDeletedFalse(invoice.getCorId()).orElse(null)
                : null;

        ctx.setVariable("changeOrderNumber", changeOrder != null ? changeOrder.getCode() : "");
        ctx.setVariable("changeOrderAmount", changeOrder != null ? changeOrder.getAmount() : BigDecimal.ZERO);

        // Project fields
        var project = projectRepository
                .findByIdAndIsDeletedFalse(invoice.getProjectId())
                .orElseThrow(() -> new ResourceNotFoundException("Project", invoice.getProjectId().toString()));

        ctx.setVariable("projectNumber", project.getCode());
        ctx.setVariable("projectName", project.getName());
        ctx.setVariable("contractAmount", project.getContractAmount());

        // Target amount
        BigDecimal targetAmount;
        if (invoice.getInvoiceType() == InvoiceType.BASE_CONTRACT) {
            targetAmount = Objects.requireNonNullElse(project.getContractAmount(), BigDecimal.ZERO);
        } else {
            if (changeOrder == null) {
                throw new ResourceNotFoundException("Change Order", String.valueOf(invoice.getCorId()));
            }
            targetAmount = Objects.requireNonNullElse(changeOrder.getAmount(), BigDecimal.ZERO);
        }
        ctx.setVariable("targetAmount", targetAmount);

        // Previous invoices
        List<Invoice> previousInvoices = invoiceRepository.findByProjectIdAndIsDeletedFalse(project.getId())
                .stream()
                .filter(i -> !i.getId().equals(invoice.getId()))
                .filter(i -> i.getInvoiceType() == invoice.getInvoiceType())
                .filter(i -> invoice.getInvoiceType() != InvoiceType.CHANGE_ORDER
                        || Objects.equals(i.getCorId(), invoice.getCorId()))
                .toList();

        BigDecimal previousTotal = previousInvoices.stream()
                .map(Invoice::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal invoicePercentage = BigDecimal.ZERO;
        if (targetAmount.compareTo(BigDecimal.ZERO) > 0) {
            invoicePercentage = amount
                    .multiply(BigDecimal.valueOf(100))
                    .divide(targetAmount, 2, RoundingMode.HALF_UP);
        }

        BigDecimal remainingToInvoice = targetAmount.subtract(previousTotal).subtract(amount);

        ctx.setVariable("previousInvoices", previousInvoices);
        ctx.setVariable("previousTotal", previousTotal);
        ctx.setVariable("invoicePercentage", invoicePercentage);
        ctx.setVariable("remainingToInvoice", remainingToInvoice);
        ctx.setVariable("totalBilledToDate", previousTotal.add(amount));

        // Payments
        var allocations = Objects.requireNonNullElse(invoice.getAllocations(), Collections.<PaymentAllocation>emptyList());
        var payments = allocations.stream().map(PaymentAllocation::getPayment).filter(Objects::nonNull).toList();
        ctx.setVariable("payments", payments);

        // Company info
        ctx.setVariable("companyName", "The Wize Company");
        ctx.setVariable("companyAddress", "House No-54, Lane No. 4, Indraprasth Colony, Dehradun, Uttarakhand - 248001, IN");
        ctx.setVariable("companyGst", "Your GST Number");
        ctx.setVariable("companyEmail", "info@thewizecompany.com");
        ctx.setVariable("companyPhone", "+91 XXXXXXXXXX");

        return renderToPdf(template.getContent(), ctx);
    }

    private String loadLogoAsBase64() {

        try {
            ClassPathResource resource =
                    new ClassPathResource("static/LOGO_01.png");

            if (!resource.exists()) {
                log.error("Company logo not found");
                return "";
            }

            byte[] imageBytes = resource.getInputStream().readAllBytes();

            return Base64.getEncoder()
                    .encodeToString(imageBytes);

        } catch (IOException e) {
            log.error("Failed to load company logo", e);
            return "";
        }
    }

    private byte[] renderToPdf(
            String templateContent,
            Context context) {

        try {
            // STEP 1: Treat database HTML as an inline Thymeleaf template
            StringTemplateResolver resolver = new StringTemplateResolver();
            resolver.setTemplateMode(TemplateMode.HTML);
            resolver.setCacheable(false);

            SpringTemplateEngine inlineTemplateEngine = new SpringTemplateEngine();
            inlineTemplateEngine.setTemplateResolver(resolver);

            String renderedHtml = inlineTemplateEngine.process(templateContent, context);

            Document document = Jsoup.parse(renderedHtml);
            document.outputSettings()
                    .syntax(Document.OutputSettings.Syntax.xml)
                    .escapeMode(org.jsoup.nodes.Entities.EscapeMode.xhtml);

            String xhtml = document.html();
                // Step 2 : rendered HTML to PDF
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

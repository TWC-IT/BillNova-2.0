package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.InvoiceResponse;
import com.thewizecompany.billnova.enums.InvoiceStatus;
import com.thewizecompany.billnova.enums.InvoiceType;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.service.InvoiceService;
import com.thewizecompany.billnova.service.PdfGenerationService;
import com.thewizecompany.billnova.support.MvcSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class InvoiceControllerTest {

    @Mock InvoiceService invoiceService;
    @Mock PdfGenerationService pdfService;
    private MockMvc mvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new InvoiceController(invoiceService, pdfService));
    }

    private InvoiceResponse response() {
        return InvoiceResponse.builder().id(id).invoiceNumber("INV-2026-001").amount(new BigDecimal("100"))
                .status(InvoiceStatus.ISSUED).invoiceType(InvoiceType.BASE_CONTRACT).build();
    }

    @Test
    void create() throws Exception {
        when(invoiceService.create(any())).thenReturn(response());
        mvc.perform(post("/api/v2/invoices").contentType(APPLICATION_JSON)
                        .content("{\"projectId\":\"" + UUID.randomUUID() + "\",\"invoiceType\":\"BASE_CONTRACT\",\"invoiceDate\":\"2026-02-01\",\"amount\":100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.invoiceNumber").value("INV-2026-001"));
    }

    @Test
    void createValidatesBody() throws Exception {
        mvc.perform(post("/api/v2/invoices").contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verify(invoiceService, never()).create(any());
    }

    @Test
    void createBusinessErrorIs422() throws Exception {
        when(invoiceService.create(any())).thenThrow(new BusinessException("Overbilling"));
        mvc.perform(post("/api/v2/invoices").contentType(APPLICATION_JSON)
                        .content("{\"projectId\":\"" + UUID.randomUUID() + "\",\"invoiceType\":\"BASE_CONTRACT\",\"invoiceDate\":\"2026-02-01\",\"amount\":100}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void getById() throws Exception {
        when(invoiceService.getById(id)).thenReturn(response());
        mvc.perform(get("/api/v2/invoices/{id}", id)).andExpect(status().isOk());
    }

    @Test
    void listPassesFiltersAndUsesDefaultPageSizeOf20() throws Exception {
        UUID clientId = UUID.randomUUID();
        when(invoiceService.getAll(any(), any(), any(), any(), any())).thenReturn(MvcSupport.page(List.of(response())));

        mvc.perform(get("/api/v2/invoices").param("search", "tower").param("status", "ISSUED").param("clientId", clientId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].invoiceNumber").value("INV-2026-001"));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(invoiceService).getAll(eq("tower"), eq("ISSUED"), eq(clientId), eq(null), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    }

    @Test
    void update() throws Exception {
        when(invoiceService.update(eq(id), any())).thenReturn(response());
        mvc.perform(patch("/api/v2/invoices/{id}/update", id).contentType(APPLICATION_JSON).content("{\"amount\":50}"))
                .andExpect(status().isOk());
    }

    @Test
    void deleteAndLost() throws Exception {
        when(invoiceService.markLost(id)).thenReturn(response());
        mvc.perform(delete("/api/v2/invoices/{id}", id)).andExpect(status().isOk());
        mvc.perform(patch("/api/v2/invoices/{id}/lost", id)).andExpect(status().isOk());
        verify(invoiceService).delete(id);
        verify(invoiceService).markLost(id);
    }

    @Test
    void pdfIsServedAsAnAttachment() throws Exception {
        byte[] pdf = "%PDF-1.7 fake".getBytes(StandardCharsets.ISO_8859_1);
        when(pdfService.generateInvoicePdf(id, null)).thenReturn(pdf);
        when(invoiceService.getById(id)).thenReturn(response());

        mvc.perform(get("/api/v2/invoices/{id}/pdf", id))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("application/pdf")))
                .andExpect(header().string("Content-Disposition", containsString("INV-2026-001.pdf")))
                .andExpect(content().bytes(pdf));
    }

    @Test
    void pdfPassesTheTemplateId() throws Exception {
        UUID templateId = UUID.randomUUID();
        when(pdfService.generateInvoicePdf(id, templateId)).thenReturn(new byte[]{1});
        when(invoiceService.getById(id)).thenReturn(response());
        mvc.perform(get("/api/v2/invoices/{id}/pdf", id).param("templateId", templateId.toString()))
                .andExpect(status().isOk());
    }
}
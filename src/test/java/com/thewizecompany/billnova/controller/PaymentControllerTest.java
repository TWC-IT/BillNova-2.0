package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.PaymentResponse;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.service.PaymentService;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PaymentControllerTest {

    @Mock PaymentService service;
    private MockMvc mvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new PaymentController(service));
    }

    private PaymentResponse response() {
        return PaymentResponse.builder().id(id).paymentCode("PAY-2026-001").amount(new BigDecimal("100"))
                .paymentDate(LocalDate.of(2026, 2, 1)).build();
    }

    private String body(String amount) {
        return "{\"amount\":" + amount + ",\"paymentDate\":\"2026-02-01\",\"metaData\":\"Cheque\",\"allocations\":"
                + "[{\"invoiceId\":\"" + UUID.randomUUID() + "\",\"allocatedAmount\":50}]}";
    }

    @Test
    void create() throws Exception {
        when(service.recordPayment(any())).thenReturn(response());
        mvc.perform(post("/api/v2/payments").contentType(APPLICATION_JSON).content(body("100")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentCode").value("PAY-2026-001"));
    }

    @Test
    void createWithoutAllocationsIs400() throws Exception {
        mvc.perform(post("/api/v2/payments").contentType(APPLICATION_JSON)
                        .content("{\"amount\":100,\"paymentDate\":\"2026-02-01\",\"allocations\":[]}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).recordPayment(any());
    }

    @Test
    void overlongReferenceIs400NotADatabaseError() throws Exception {
        // Regression: metaData is VARCHAR(255); a longer note failed at the database with a 500.
        mvc.perform(post("/api/v2/payments").contentType(APPLICATION_JSON)
                        .content("{\"amount\":100,\"paymentDate\":\"2026-02-01\",\"metaData\":\"" + "x".repeat(300)
                                + "\",\"allocations\":[{\"invoiceId\":\"" + UUID.randomUUID() + "\",\"allocatedAmount\":50}]}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).recordPayment(any());
    }

    @Test
    void businessRuleViolationIs422() throws Exception {
        when(service.recordPayment(any())).thenThrow(new BusinessException("Allocation exceeds remaining balance"));
        mvc.perform(post("/api/v2/payments").contentType(APPLICATION_JSON).content(body("100")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("Allocation exceeds remaining balance"));
    }

    @Test
    void deleteDelegates() throws Exception {
        mvc.perform(delete("/api/v2/payments/{id}", id)).andExpect(status().isOk());
        verify(service).deletePayment(id);
    }

    @Test
    void listIsPagedAndClamped() throws Exception {
        when(service.getAll(any())).thenReturn(MvcSupport.page(List.of(response())));

        mvc.perform(get("/api/v2/payments").param("size", "5000").param("sortBy", "bogus"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].paymentCode").value("PAY-2026-001"));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(service).getAll(pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
    }
}

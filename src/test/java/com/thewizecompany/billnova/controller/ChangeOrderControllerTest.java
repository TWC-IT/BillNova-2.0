package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.ChangeOrderResponse;
import com.thewizecompany.billnova.enums.ChangeOrderStatus;
import com.thewizecompany.billnova.service.ChangeOrderService;
import com.thewizecompany.billnova.support.MvcSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ChangeOrderControllerTest {

    @Mock ChangeOrderService service;
    private MockMvc mvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new ChangeOrderController(service));
    }

    private ChangeOrderResponse response() {
        return ChangeOrderResponse.builder().id(id).code("COR-1").status(ChangeOrderStatus.DRAFT).amount(new BigDecimal("10")).build();
    }

    @Test
    void create() throws Exception {
        when(service.create(any())).thenReturn(response());
        mvc.perform(post("/api/v2/changeorders").contentType(APPLICATION_JSON)
                        .content("{\"projectId\":\"" + UUID.randomUUID() + "\",\"description\":\"d\",\"amount\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("COR-1"));
    }

    @Test
    void createRequiresPositiveAmount() throws Exception {
        mvc.perform(post("/api/v2/changeorders").contentType(APPLICATION_JSON)
                        .content("{\"projectId\":\"" + UUID.randomUUID() + "\",\"description\":\"d\",\"amount\":0}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).create(any());
    }

    @Test
    void update() throws Exception {
        when(service.update(eq(id), any())).thenReturn(response());
        mvc.perform(patch("/api/v2/changeorders/{id}", id).contentType(APPLICATION_JSON).content("{\"status\":\"ISSUED\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void deleteDelegates() throws Exception {
        mvc.perform(delete("/api/v2/changeorders/{id}", id)).andExpect(status().isOk());
        verify(service).delete(id);
    }

    @Test
    void listByProject() throws Exception {
        when(service.getAllByProjectId(any(), eq(id))).thenReturn(MvcSupport.page(List.of(response())));
        mvc.perform(get("/api/v2/changeorders/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }
}

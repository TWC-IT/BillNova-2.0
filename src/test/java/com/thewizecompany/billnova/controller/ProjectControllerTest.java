package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.ProjectResponse;
import com.thewizecompany.billnova.enums.ProjectStatus;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.service.ProjectService;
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
class ProjectControllerTest {

    @Mock ProjectService service;
    private MockMvc mvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new ProjectController(service));
    }

    private ProjectResponse response() {
        return ProjectResponse.builder().id(id).code("J-TWC-2026-001").name("Tower")
                .status(ProjectStatus.ONGOING).contractAmount(new BigDecimal("1000")).build();
    }

    private String createBody(String amount) {
        return "{\"name\":\"Tower\",\"contractAmount\":" + amount + ",\"clientId\":\"" + UUID.randomUUID()
                + "\",\"clientContactId\":\"" + UUID.randomUUID() + "\"}";
    }

    @Test
    void create() throws Exception {
        when(service.createProject(any())).thenReturn(response());
        mvc.perform(post("/api/v2/projects/create").contentType(APPLICATION_JSON).content(createBody("1000")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Project Created"))
                .andExpect(jsonPath("$.data.code").value("J-TWC-2026-001"));
    }

    @Test
    void createRejectsNegativeContractAmount() throws Exception {
        mvc.perform(post("/api/v2/projects/create").contentType(APPLICATION_JSON).content(createBody("-5")))
                .andExpect(status().isBadRequest());
        verify(service, never()).createProject(any());
    }

    @Test
    void update() throws Exception {
        when(service.updateProject(eq(id), any())).thenReturn(response());
        mvc.perform(patch("/api/v2/projects/{id}/update", id).contentType(APPLICATION_JSON).content("{\"name\":\"X\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void deleteAndBusinessError() throws Exception {
        mvc.perform(delete("/api/v2/projects/{id}/delete", id)).andExpect(status().isOk());
        verify(service).deleteProject(id);

        UUID other = UUID.randomUUID();
        org.mockito.Mockito.doThrow(new BusinessException("Only DRAFT projects can be deleted")).when(service).deleteProject(other);
        mvc.perform(delete("/api/v2/projects/{id}/delete", other)).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void list() throws Exception {
        when(service.getAll(any())).thenReturn(MvcSupport.page(List.of(response())));
        mvc.perform(get("/api/v2/projects"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(id.toString()));
    }

    @Test
    void listByClient() throws Exception {
        UUID clientId = UUID.randomUUID();
        when(service.getAllByClientId(any(), eq(clientId))).thenReturn(MvcSupport.page(List.of(response())));
        mvc.perform(get("/api/v2/projects/{id}", clientId)).andExpect(status().isOk());
    }

    @Test
    void markLost() throws Exception {
        mvc.perform(patch("/api/v2/projects/{id}/lost", id)).andExpect(status().isOk());
        verify(service).markLost(id);
    }

    @Test
    void details() throws Exception {
        when(service.getProjectDetails(id)).thenReturn(response());
        mvc.perform(get("/api/v2/projects/{id}/details", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Tower"));
    }
}

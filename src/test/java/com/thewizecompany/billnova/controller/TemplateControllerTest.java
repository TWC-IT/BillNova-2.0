package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.TemplateResponse;
import com.thewizecompany.billnova.exception.DuplicateResourceException;
import com.thewizecompany.billnova.service.TemplateService;
import com.thewizecompany.billnova.support.MvcSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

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
class TemplateControllerTest {

    @Mock TemplateService service;
    private MockMvc mvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new TemplateController(service));
    }

    private TemplateResponse response() {
        return TemplateResponse.builder().id(id).name("Classic").content("<html/>").isDefault(false).build();
    }

    @Test
    void create() throws Exception {
        when(service.create(any())).thenReturn(response());
        mvc.perform(post("/api/v2/templates").contentType(APPLICATION_JSON)
                        .content("{\"templateName\":\"Classic\",\"content\":\"<html/>\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Classic"));
    }

    @Test
    void createValidatesBody() throws Exception {
        mvc.perform(post("/api/v2/templates").contentType(APPLICATION_JSON).content("{\"templateName\":\"\"}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).create(any());
    }

    @Test
    void duplicateNameIs409() throws Exception {
        when(service.create(any())).thenThrow(new DuplicateResourceException("Template already exists"));
        mvc.perform(post("/api/v2/templates").contentType(APPLICATION_JSON)
                        .content("{\"templateName\":\"Classic\",\"content\":\"<html/>\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void update() throws Exception {
        when(service.update(eq(id), any())).thenReturn(response());
        mvc.perform(patch("/api/v2/templates/{id}", id).contentType(APPLICATION_JSON).content("{\"templateName\":\"New\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void deleteDelegates() throws Exception {
        mvc.perform(delete("/api/v2/templates/{id}", id)).andExpect(status().isOk());
        verify(service).delete(id);
    }

    @Test
    void list() throws Exception {
        when(service.getAll()).thenReturn(List.of(response()));
        mvc.perform(get("/api/v2/templates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("Classic"));
    }
}

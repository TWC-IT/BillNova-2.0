package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.ClientContactResponse;
import com.thewizecompany.billnova.exception.DuplicateResourceException;
import com.thewizecompany.billnova.service.ClientContactService;
import com.thewizecompany.billnova.support.MvcSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientContactControllerTest {

    @Mock ClientContactService service;
    private MockMvc mvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new ClientContactController(service));
    }

    private ClientContactResponse response() {
        return ClientContactResponse.builder().id(id).name("Jane").email("jane@x.com").build();
    }

    @Test
    void create() throws Exception {
        when(service.create(any())).thenReturn(response());
        mvc.perform(post("/api/v2/clientContact").contentType(APPLICATION_JSON)
                        .content("{\"name\":\"Jane\",\"email\":\"jane@x.com\",\"clientId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("jane@x.com"));
    }

    @Test
    void createValidatesBody() throws Exception {
        mvc.perform(post("/api/v2/clientContact").contentType(APPLICATION_JSON).content("{\"email\":\"bad\"}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).create(any());
    }

    @Test
    void duplicateIs409() throws Exception {
        when(service.create(any())).thenThrow(new DuplicateResourceException("Client Contact already exists"));
        mvc.perform(post("/api/v2/clientContact").contentType(APPLICATION_JSON)
                        .content("{\"name\":\"Jane\",\"email\":\"jane@x.com\",\"clientId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void update() throws Exception {
        when(service.update(any(), eq(id))).thenReturn(response());
        mvc.perform(patch("/api/v2/clientContact/{id}/update", id).contentType(APPLICATION_JSON).content("{\"name\":\"Jane\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id.toString()));
    }

    @Test
    void deleteDelegates() throws Exception {
        mvc.perform(delete("/api/v2/clientContact/{id}/delete", id)).andExpect(status().isOk());
        verify(service).delete(id);
    }
}

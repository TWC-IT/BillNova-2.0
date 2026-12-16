package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.ClientContactResponse;
import com.thewizecompany.billnova.dto.ClientResponse;
import com.thewizecompany.billnova.dto.CreateClientRequest;
import com.thewizecompany.billnova.dto.UpdateClientRequest;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.service.ClientService;
import com.thewizecompany.billnova.support.MvcSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
class ClientControllerTest {

    @Mock ClientService clientService;
    private MockMvc mvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MvcSupport.mvc(new ClientController(clientService));
    }

    private ClientResponse response() {
        return ClientResponse.builder().id(id).name("Acme").email("a@b.com").billingAddress("addr").build();
    }

    @Test
    void createReturnsTheClient() throws Exception {
        when(clientService.createClient(any(CreateClientRequest.class))).thenReturn(response());

        mvc.perform(post("/api/v2/clients").contentType(APPLICATION_JSON)
                        .content("{\"name\":\"Acme\",\"email\":\"a@b.com\",\"billingAddress\":\"addr\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(id.toString()))
                .andExpect(jsonPath("$.data.name").value("Acme"));
    }

    @Test
    void createRejectsInvalidBodyWith400AndNeverCallsTheService() throws Exception {
        mvc.perform(post("/api/v2/clients").contentType(APPLICATION_JSON)
                        .content("{\"name\":\"\",\"email\":\"nope\",\"billingAddress\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        verify(clientService, never()).createClient(any());
    }

    @Test
    void updateDelegatesWithPathId() throws Exception {
        when(clientService.updateClient(any(UpdateClientRequest.class), eq(id))).thenReturn(response());

        mvc.perform(patch("/api/v2/clients/{id}/update", id).contentType(APPLICATION_JSON).content("{\"name\":\"New\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id.toString()));
    }

    @Test
    void deleteDelegates() throws Exception {
        mvc.perform(delete("/api/v2/clients/{id}/delete", id)).andExpect(status().isOk());
        verify(clientService).deleteClient(id);
    }

    @Test
    void businessAndNotFoundErrorsAreMappedToProperStatuses() throws Exception {
        org.mockito.Mockito.doThrow(new BusinessException("Client has projects and cannot be deleted"))
                .when(clientService).deleteClient(id);
        mvc.perform(delete("/api/v2/clients/{id}/delete", id))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("Client has projects and cannot be deleted"));

        UUID other = UUID.randomUUID();
        org.mockito.Mockito.doThrow(new ResourceNotFoundException("Client", other.toString()))
                .when(clientService).deleteClient(other);
        mvc.perform(delete("/api/v2/clients/{id}/delete", other)).andExpect(status().isNotFound());
    }

    @Test
    void invalidUuidInPathIs400() throws Exception {
        mvc.perform(delete("/api/v2/clients/not-a-uuid/delete")).andExpect(status().isBadRequest());
    }

    @Test
    void listIsPagedWithClampedSizeAndWhitelistedSort() throws Exception {
        when(clientService.getAll(any())).thenReturn(MvcSupport.page(List.of(response())));

        mvc.perform(get("/api/v2/clients").param("size", "100000").param("page", "-3").param("sortBy", "passwordHash"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].name").value("Acme"));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(clientService).getAll(pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt")).isNotNull();
    }

    @Test
    void contactsEndpointUsesTheClientId() throws Exception {
        ClientContactResponse contact = ClientContactResponse.builder().id(UUID.randomUUID()).name("Jane").email("j@x.com").build();
        when(clientService.getAllContacts(any(), eq(id))).thenReturn(MvcSupport.page(List.of(contact)));

        mvc.perform(get("/api/v2/clients/{id}/contacts", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].email").value("j@x.com"));
    }
}

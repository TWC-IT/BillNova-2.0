package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.ClientContactResponse;
import com.thewizecompany.billnova.dto.ClientResponse;
import com.thewizecompany.billnova.dto.CreateClientRequest;
import com.thewizecompany.billnova.dto.UpdateClientRequest;
import com.thewizecompany.billnova.entity.ClientContact;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.DuplicateResourceException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ClientContactRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.responses.PageResponse;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ClientServiceTest {

    @Mock ClientRepository clientRepository;
    @Mock ClientContactRepository clientContactRepository;
    @Mock ProjectRepository projectRepository;
    @InjectMocks ClientService service;

    private Clients client;

    @BeforeEach
    void setUp() {
        client = TestData.client();
        when(clientRepository.save(any(Clients.class))).thenAnswer(i -> i.getArgument(0));
        when(clientContactRepository.save(any(ClientContact.class))).thenAnswer(i -> i.getArgument(0));
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.of(client));
    }

    private CreateClientRequest create(String name, String email, String address) {
        CreateClientRequest r = new CreateClientRequest();
        r.setName(name);
        r.setEmail(email);
        r.setBillingAddress(address);
        return r;
    }

    @Test
    void createNormalisesEmailButKeepsNameAndAddressAsTyped() {
        ClientResponse response = service.createClient(create("  Acme Corp ", " Billing@ACME.com ", " 1 Main St, Delhi "));

        ArgumentCaptor<Clients> saved = ArgumentCaptor.forClass(Clients.class);
        verify(clientRepository).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("Acme Corp");           // used to be lower-cased
        assertThat(saved.getValue().getEmail()).isEqualTo("billing@acme.com");
        assertThat(saved.getValue().getBillingAddress()).isEqualTo("1 Main St, Delhi");
        assertThat(response.getName()).isEqualTo("Acme Corp");
    }

    @Test
    void createChecksDuplicateUsingTheNormalisedEmail() {
        // Regression: "A@x.com" bypassed the duplicate check and failed on the DB constraint with a 500.
        when(clientRepository.existsByEmailIgnoreCaseAndIsDeletedFalse("a@x.com")).thenReturn(true);

        assertThatThrownBy(() -> service.createClient(create("A", "A@X.com", "addr")))
                .isInstanceOf(DuplicateResourceException.class);
        verify(clientRepository, never()).save(any());
    }

    @Test
    void updateChangesOnlyProvidedFields() {
        UpdateClientRequest r = new UpdateClientRequest();
        r.setName("  New Name ");

        ClientResponse response = service.updateClient(r, client.getId());

        assertThat(response.getName()).isEqualTo("New Name");
        assertThat(response.getEmail()).isEqualTo("acme@example.com");
        assertThat(response.getBillingAddress()).isEqualTo("1 Main St");
    }

    @Test
    void updateRejectsEmailOfAnotherClient() {
        when(clientRepository.existsByEmailIgnoreCaseAndIsDeletedFalseAndIdNot("taken@x.com", client.getId())).thenReturn(true);
        UpdateClientRequest r = new UpdateClientRequest();
        r.setEmail("Taken@x.com");

        assertThatThrownBy(() -> service.updateClient(r, client.getId())).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void updateUnknownClientIs404() {
        assertThatThrownBy(() -> service.updateClient(new UpdateClientRequest(), UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteSoftDeletesClientAndItsContacts() {
        ClientContact contact = TestData.contact(client.getId());
        when(clientContactRepository.findAllByClientIdAndIsDeletedFalse(client.getId())).thenReturn(List.of(contact));

        service.deleteClient(client.getId());

        assertThat(client.isDeleted()).isTrue();
        assertThat(contact.isDeleted()).isTrue();
    }

    @Test
    void deleteIsBlockedWhileClientHasProjects() {
        // Regression: a deleted client made every project listing fail with 404.
        when(projectRepository.existsByClientIdAndIsDeletedFalse(client.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.deleteClient(client.getId())).isInstanceOf(BusinessException.class);
        assertThat(client.isDeleted()).isFalse();
    }

    @Test
    void deleteUnknownClientIs404() {
        assertThatThrownBy(() -> service.deleteClient(UUID.randomUUID())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getAllMapsPage() {
        when(clientRepository.findAllByIsDeletedFalse(any())).thenReturn(new PageImpl<>(List.of(client), PageRequest.of(0, 10), 1));

        PageResponse<ClientResponse> page = service.getAll(PageRequest.of(0, 10));

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getId()).isEqualTo(client.getId());
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void getAllContactsForUnknownClientIs404() {
        assertThatThrownBy(() -> service.getAllContacts(PageRequest.of(0, 10), UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getAllContactsMapsPage() {
        ClientContact contact = TestData.contact(client.getId());
        when(clientContactRepository.findByIsDeletedFalseAndClientId(any(UUID.class), any()))
                .thenReturn(new PageImpl<>(List.of(contact), PageRequest.of(0, 10), 1));

        PageResponse<ClientContactResponse> page = service.getAllContacts(PageRequest.of(0, 10), client.getId());

        assertThat(page.getContent()).extracting(ClientContactResponse::getEmail).containsExactly("jane@example.com");
    }
}

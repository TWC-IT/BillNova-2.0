package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.ClientContactResponse;
import com.thewizecompany.billnova.dto.CreateClientContactRequest;
import com.thewizecompany.billnova.dto.UpdateClientContactRequest;
import com.thewizecompany.billnova.entity.ClientContact;
import com.thewizecompany.billnova.entity.Clients;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.DuplicateResourceException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ClientContactRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ClientContactServiceTest {

    @Mock ClientContactRepository clientContactRepository;
    @Mock ClientRepository clientRepository;
    @Mock ProjectRepository projectRepository;
    @InjectMocks ClientContactService service;

    private Clients client;
    private ClientContact contact;

    @BeforeEach
    void setUp() {
        client = TestData.client();
        contact = TestData.contact(client.getId());
        when(clientRepository.findByIdAndIsDeletedFalse(client.getId())).thenReturn(Optional.of(client));
        when(clientContactRepository.findByIdAndIsDeletedFalse(contact.getId())).thenReturn(Optional.of(contact));
        when(clientContactRepository.save(any(ClientContact.class))).thenAnswer(i -> i.getArgument(0));
    }

    private CreateClientContactRequest create(UUID clientId, String email) {
        CreateClientContactRequest r = new CreateClientContactRequest();
        r.setName(" Jane Doe ");
        r.setEmail(email);
        r.setClientId(clientId);
        return r;
    }

    @Test
    void createStoresNormalisedContact() {
        ClientContactResponse response = service.create(create(client.getId(), " Jane@Example.COM "));

        assertThat(response.getEmail()).isEqualTo("jane@example.com");
        assertThat(response.getName()).isEqualTo("Jane Doe");
    }

    @Test
    void createForUnknownClientIs404NotAForeignKeyError() {
        assertThatThrownBy(() -> service.create(create(UUID.randomUUID(), "a@b.com")))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(clientContactRepository, never()).save(any());
    }

    @Test
    void createRejectsDuplicateEmailCaseInsensitively() {
        when(clientContactRepository.existsByEmailIgnoreCaseAndIsDeletedFalse("jane@example.com")).thenReturn(true);
        assertThatThrownBy(() -> service.create(create(client.getId(), "JANE@example.com")))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void updateChangesNameAndEmail() {
        UpdateClientContactRequest r = new UpdateClientContactRequest();
        r.setName(" New Name ");
        r.setEmail("NEW@Example.com");

        ClientContactResponse response = service.update(r, contact.getId());

        assertThat(response.getName()).isEqualTo("New Name");
        assertThat(response.getEmail()).isEqualTo("new@example.com");
    }

    @Test
    void updateRejectsEmailUsedByAnotherContact() {
        when(clientContactRepository.existsByEmailIgnoreCaseAndIsDeletedFalseAndIdNot("taken@x.com", contact.getId())).thenReturn(true);
        UpdateClientContactRequest r = new UpdateClientContactRequest();
        r.setEmail("taken@x.com");
        assertThatThrownBy(() -> service.update(r, contact.getId())).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void updateUnknownContactIs404() {
        assertThatThrownBy(() -> service.update(new UpdateClientContactRequest(), UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteSoftDeletes() {
        service.delete(contact.getId());
        assertThat(contact.isDeleted()).isTrue();
    }

    @Test
    void deleteBlockedWhenAssignedToProject() {
        when(projectRepository.existsByClientContactIdAndIsDeletedFalse(contact.getId())).thenReturn(true);
        assertThatThrownBy(() -> service.delete(contact.getId())).isInstanceOf(BusinessException.class);
        assertThat(contact.isDeleted()).isFalse();
    }

    @Test
    void deleteUnknownIs404() {
        assertThatThrownBy(() -> service.delete(UUID.randomUUID())).isInstanceOf(ResourceNotFoundException.class);
    }
}

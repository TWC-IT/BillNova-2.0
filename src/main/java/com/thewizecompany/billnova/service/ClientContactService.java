package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.ClientContactResponse;
import com.thewizecompany.billnova.dto.CreateClientContactRequest;
import com.thewizecompany.billnova.dto.UpdateClientContactRequest;
import com.thewizecompany.billnova.entity.ClientContact;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.DuplicateResourceException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.ClientContactRepository;
import com.thewizecompany.billnova.repository.ClientRepository;
import com.thewizecompany.billnova.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClientContactService {

    private final ClientContactRepository clientContactRepository;
    private final ClientRepository clientRepository;
    private final ProjectRepository projectRepository;

    @Transactional
    public ClientContactResponse create(CreateClientContactRequest request){
        // Without this check a bad clientId surfaces as a foreign-key violation (HTTP 500).
        if (clientRepository.findByIdAndIsDeletedFalse(request.getClientId()).isEmpty()) {
            throw new ResourceNotFoundException("Client", request.getClientId().toString());
        }
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        if(clientContactRepository.existsByEmailIgnoreCaseAndIsDeletedFalse(email)){
            throw new DuplicateResourceException("Client Contact already exists");
        }

        ClientContact contact = ClientContact.builder()
                .name(request.getName().trim())
                .email(email)
                .clientId(request.getClientId())
                .build();

        ClientContact saved = clientContactRepository.save(contact);

        return toResponse(saved);
    }

    @Transactional
    public ClientContactResponse update(UpdateClientContactRequest request, UUID clientContactId){
        ClientContact contact = clientContactRepository.findByIdAndIsDeletedFalse(clientContactId)
                .orElseThrow(() -> new ResourceNotFoundException("Client Contact", clientContactId.toString()));

        if (request.getEmail() != null && !request.getEmail().isBlank()){
            String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
            if (clientContactRepository.existsByEmailIgnoreCaseAndIsDeletedFalseAndIdNot(email, clientContactId)) {
                throw new DuplicateResourceException("Client Contact already exists");
            }
            contact.setEmail(email);
        }
        if (request.getName() != null && !request.getName().isBlank()){
            contact.setName(request.getName().trim());
        }

        ClientContact savedContact = clientContactRepository.save(contact);
        return toResponse(savedContact);
    }

    @Transactional
    public void delete(UUID clientContactId){
        ClientContact contact = clientContactRepository.findByIdAndIsDeletedFalse(clientContactId)
                .orElseThrow(() -> new ResourceNotFoundException("Client Contact", clientContactId.toString()));

        if (projectRepository.existsByClientContactIdAndIsDeletedFalse(clientContactId)) {
            throw new BusinessException("Contact is assigned to a project and cannot be deleted");
        }

        contact.markDeleted();
        clientContactRepository.save(contact);
    }

    private ClientContactResponse toResponse(ClientContact contact) {
        return ClientContactResponse.builder()
                .id(contact.getId())
                .name(contact.getName())
                .email(contact.getEmail())
                .build();
    }
}

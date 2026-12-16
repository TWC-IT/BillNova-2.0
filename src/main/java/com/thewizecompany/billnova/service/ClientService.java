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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClientService {

    private final ClientRepository clientRepository;
    private final ClientContactRepository clientContactRepository;
    private final ProjectRepository projectRepository;

    @Transactional
    public ClientResponse createClient(CreateClientRequest request){
        String email = normalizeEmail(request.getEmail());
        if(clientRepository.existsByEmailIgnoreCaseAndIsDeletedFalse(email)){
            throw new DuplicateResourceException("Client with this Email already exists");
        }

        Clients client = Clients.builder()
                .name(request.getName().trim())
                .email(email)
                .billingAddress(request.getBillingAddress().trim())
                .build();

        Clients saved = clientRepository.save(client);
        return toResponse(saved);
    }

    @Transactional
    public ClientResponse updateClient(UpdateClientRequest request, UUID clientId){
        Clients client = clientRepository.findByIdAndIsDeletedFalse(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Client", clientId.toString()));

        if(request.getName() != null && !request.getName().isBlank()){
            client.setName(request.getName().trim());
        }
        if (request.getEmail() != null && !request.getEmail().isBlank()){
            String email = normalizeEmail(request.getEmail());
            if (clientRepository.existsByEmailIgnoreCaseAndIsDeletedFalseAndIdNot(email, clientId)) {
                throw new DuplicateResourceException("Client with this Email already exists");
            }
            client.setEmail(email);
        }
        if(request.getBillingAddress() != null && !request.getBillingAddress().isBlank()){
            client.setBillingAddress(request.getBillingAddress().trim());
        }

        Clients saved = clientRepository.save(client);
        return toResponse(saved);
    }

    @Transactional
    public void deleteClient(UUID clientId){
        Clients client = clientRepository.findByIdAndIsDeletedFalse(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Client", clientId.toString()));

        // A deleted client would leave live projects pointing at nothing and break every project listing.
        if (projectRepository.existsByClientIdAndIsDeletedFalse(clientId)) {
            throw new BusinessException("Client has projects and cannot be deleted");
        }

        for (ClientContact contact : clientContactRepository.findAllByClientIdAndIsDeletedFalse(clientId)) {
            contact.markDeleted();
            clientContactRepository.save(contact);
        }
        client.markDeleted();
        clientRepository.save(client);
    }

    @Transactional(readOnly = true)
    public PageResponse<ClientResponse> getAll(Pageable pageable){
        Page<Clients> page = clientRepository.findAllByIsDeletedFalse(pageable);
        return PageResponse.from(page.map(this::toResponse));
    }

    @Transactional(readOnly = true)
    public PageResponse<ClientContactResponse> getAllContacts(Pageable pageable, UUID clientId){
        if(clientRepository.findByIdAndIsDeletedFalse(clientId).isEmpty()){
            throw new ResourceNotFoundException("Client", clientId.toString());
        }
        Page<ClientContact> page = clientContactRepository.findByIsDeletedFalseAndClientId(clientId, pageable);
        return PageResponse.from(
                page.map(clientContact -> ClientContactResponse.builder()
                        .id(clientContact.getId())
                        .name(clientContact.getName())
                        .email(clientContact.getEmail())
                        .build())
        );
    }

    private ClientResponse toResponse(Clients client) {
        return ClientResponse.builder()
                .id(client.getId())
                .name(client.getName())
                .email(client.getEmail())
                .billingAddress(client.getBillingAddress())
                .build();
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}

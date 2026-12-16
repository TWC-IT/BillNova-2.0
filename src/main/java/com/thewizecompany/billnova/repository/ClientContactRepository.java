package com.thewizecompany.billnova.repository;


import com.thewizecompany.billnova.entity.ClientContact;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ClientContactRepository extends JpaRepository<ClientContact, UUID> {

    boolean existsByEmailIgnoreCaseAndIsDeletedFalse(String email);

    boolean existsByEmailIgnoreCaseAndIsDeletedFalseAndIdNot(String email, UUID id);

    List<ClientContact> findAllByClientIdAndIsDeletedFalse(UUID clientId);

    Optional<ClientContact> findByIdAndIsDeletedFalse(UUID uuid);

    Page<ClientContact> findByIsDeletedFalseAndClientId(UUID clientId, Pageable pageable);
}

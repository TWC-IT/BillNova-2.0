package com.thewizecompany.billnova.repository;

import com.thewizecompany.billnova.entity.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;
import java.util.List;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByIdAndIsDeletedFalse(UUID paymentId);
    Page<Payment> findAllByIsDeletedFalseOrderByPaymentDateDesc(Pageable pageable);
}

package com.thewizecompany.billnova.repository;

import com.thewizecompany.billnova.entity.Invoice;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.math.BigDecimal;

@Repository
public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    List<Invoice> findByProjectIdAndIsDeletedFalse(UUID projectId);

    Optional<Invoice> findByIdAndIsDeletedFalse(UUID invoiceId);

    boolean existsByCorIdAndIsDeletedFalse(UUID corId);


    @Query(
            value = """
            SELECT * FROM invoices
            WHERE is_deleted = FALSE
            AND (CAST(:search AS VARCHAR) IS NULL
                 OR LOWER(code)
                    LIKE LOWER(CONCAT('%',:search,'%')))
            AND (CAST(:status AS VARCHAR) IS NULL
                 OR status = :status)
            AND (CAST(:clientId AS VARCHAR) IS NULL
                 OR client_id = CAST(:clientId AS UUID))
            AND (CAST(:projectId AS VARCHAR) IS NULL
                 OR project_id = CAST(:projectId AS UUID))
            ORDER BY invoice_date DESC, created_at DESC, id DESC
            """,
            countQuery = """
            SELECT COUNT(*) FROM invoices
            WHERE is_deleted = FALSE
            AND (CAST(:search AS VARCHAR) IS NULL
                 OR LOWER(code)
                    LIKE LOWER(CONCAT('%',:search,'%')))
            AND (CAST(:status AS VARCHAR) IS NULL
                 OR status = :status)
            AND (CAST(:clientId AS VARCHAR) IS NULL
                 OR client_id = CAST(:clientId AS UUID))
            AND (CAST(:projectId AS VARCHAR) IS NULL
                 OR project_id = CAST(:projectId AS UUID))
            """,
            nativeQuery = true
    )
    Page<Invoice> getAll(
            @Param("search") String search,
            @Param("status") String status,
            @Param("clientId") String clientId,
            @Param("projectId") String projectId,
            Pageable pageable
    );
    @Query(value = """
    SELECT COALESCE(SUM(amount - amount_paid), 0)
    FROM invoices
    WHERE is_deleted = FALSE
    AND status IN ('ISSUED', 'PARTIALLY_PAID')
    """, nativeQuery = true)
    BigDecimal getTotalPendingPaymentAmount();

    @Query(value = """
    SELECT COALESCE(SUM(amount), 0)
    FROM invoices
    WHERE is_deleted = FALSE
    AND status IN ('ISSUED', 'PARTIALLY_PAID', 'PAID')
    """, nativeQuery = true)
    BigDecimal getTotalInvoicedAmount();

    @Query(value = """
    SELECT COALESCE(SUM(i.amount - i.amount_paid), 0)
    FROM invoices i
    WHERE i.project_id = :projectId
    AND i.is_deleted = FALSE
    AND i.status IN ('ISSUED', 'PARTIALLY_PAID')
    """, nativeQuery = true)
    BigDecimal getPendingAmountByProjectId(
            @Param("projectId") UUID projectId
    );

    @Query(value = """
    SELECT * FROM invoices WHERE  is_deleted = FALSE  
    AND (CAST (:search AS VARCHAR) IS NULL 
        OR LOWER(code) LIKE LOWER(CONCAT('%', :search, '%')))
    AND (CAST (:status AS VARCHAR  ) IS NULL 
        OR status = :status)
    AND (CAST(:client_id AS VARCHAR  ) IS NULL 
        OR client_id = CAST (:client_id AS UUID))
    AND (CAST (:project_id AS VARCHAR ) IS NULL
        OR project_id = CAST (:project_id AS UUID))
    AND (CAST (:start AS DATE ) IS NULL
        OR invoice_date >= CAST(:start AS DATE))
    AND ( CAST(:end AS DAte ) IS NULL
        OR invoice_date <= CAST(:end AS DATE ))
    ORDER BY invoice_date DESC , code DESC
        """, nativeQuery = true)
    List<Invoice> getAllForExport(
            @Param("search") String search,
            @Param("status") String status,
            @Param("client_id") String clientId,
            @Param("project_id") String projectId,
            @Param("start") LocalDate start,
            @Param("end")LocalDate end
            );

}

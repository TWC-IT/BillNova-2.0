package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.PaymentRequest;
import com.thewizecompany.billnova.dto.PaymentResponse;
import com.thewizecompany.billnova.responses.ApiResponse;
import com.thewizecompany.billnova.responses.PageResponse;
import com.thewizecompany.billnova.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import com.thewizecompany.billnova.util.PageableFactory;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v2/payments")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    @PostMapping
    public ResponseEntity<ApiResponse<PaymentResponse>> create(
            @Valid @RequestBody PaymentRequest request
    ){
        PaymentResponse response = paymentService.recordPayment(request);

        return ResponseEntity.ok(
                ApiResponse.ok(response, "Payment recorded successfully")
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable UUID id
    ){
        paymentService.deletePayment(id);
        return ResponseEntity.ok(
                ApiResponse.ok("Payment deleted successfully")
        );
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<PaymentResponse>>> findAll(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir
    ){
        // The repository method already orders by paymentDate; only paging is taken from the client.
        Pageable pageable = PageableFactory.of(
                page, size, sortBy, sortDir, Set.of("createdAt", "paymentDate", "amount"), "createdAt");

        return ResponseEntity.ok(
                ApiResponse.ok(paymentService.getAll(pageable))
        );
    }
}

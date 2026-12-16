package com.thewizecompany.billnova.controller;


import com.thewizecompany.billnova.dto.CreateInvoiceRequest;
import com.thewizecompany.billnova.dto.InvoiceResponse;
import com.thewizecompany.billnova.dto.UpdateInvoiceRequest;
import com.thewizecompany.billnova.responses.ApiResponse;
import com.thewizecompany.billnova.responses.PageResponse;
import com.thewizecompany.billnova.service.InvoiceService;
import com.thewizecompany.billnova.service.PdfGenerationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import com.thewizecompany.billnova.util.PageableFactory;

import java.time.LocalDate;
import java.util.Set;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.service.annotation.PutExchange;

import java.util.UUID;

@RestController
@RequestMapping("/api/v2/invoices")
@RequiredArgsConstructor
public class InvoiceController {
    private final InvoiceService invoiceService;
    private final PdfGenerationService pdfGenerationService;

    @PostMapping
    public ResponseEntity<ApiResponse<InvoiceResponse>> create(
            @Valid @RequestBody CreateInvoiceRequest request
            ){
        return ResponseEntity.ok(
                ApiResponse.ok(
                        invoiceService.create(request), "Invoice Created"
                )
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<InvoiceResponse>> getById(
            @PathVariable UUID id
    ){
        return ResponseEntity.ok(
                ApiResponse.ok(
                        invoiceService.getById(id)
                )
        );
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<InvoiceResponse>>> getAll(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID clientId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "invoiceDate") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir
    ) {
        Pageable pageable = PageableFactory.of(
                page, size, sortBy, sortDir, Set.of("invoiceDate", "createdAt", "amount", "status"), "invoiceDate");

        return ResponseEntity.ok(
                ApiResponse.ok(
                        invoiceService.getAll(
                                search, status, clientId, projectId, pageable
                        )
                )
        );
    }

    @PatchMapping("/{id}/update")
    public ResponseEntity<ApiResponse<InvoiceResponse>> update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateInvoiceRequest request
    ){
        return ResponseEntity.ok(
                ApiResponse.ok(
                        invoiceService.update(id, request), "Invoice Updated"
                )
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable UUID id
    ){
        invoiceService.delete(id);
        return ResponseEntity.ok(
                ApiResponse.ok("Invoice Deleted")
        );
    }

    @PatchMapping("/{id}/lost")
    public ResponseEntity<ApiResponse<InvoiceResponse>> markLost(
            @PathVariable UUID id
    ){
        return ResponseEntity.ok(
                ApiResponse.ok(
                        invoiceService.markLost(id), "Invoice Status Updated"
                )
        );
    }

    // PDF Generation ----------------------------------------------------------------

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> getPdf(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID templateId
    ){
        byte[] pdf = pdfGenerationService.generateInvoicePdf(id, templateId);
        // Name the download after the invoice number (INV-2026-012.pdf), not its database UUID.
        String number = invoiceService.getById(id).getInvoiceNumber();

        return buildPdfResponse(pdf, (number != null && !number.isBlank() ? number : "INV-" + id) + ".pdf");
    }

    private ResponseEntity<byte[]> buildPdfResponse(byte[] pdf, String fileName) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename(fileName)
                        .build()
        );
        headers.setContentLength(pdf.length);

        return ResponseEntity.ok().headers(headers).body(pdf);
    }
    // -----Export Csv ---------------------------------------------------------------------------------
    @GetMapping(value = "/export", produces = "text/csv")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID clientId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false)@org.springframework.format.annotation.DateTimeFormat
                    (iso = DateTimeFormat.ISO.DATE)LocalDate start,
            @RequestParam(required = false)@org.springframework.format.annotation.DateTimeFormat
                    (iso = DateTimeFormat.ISO.DATE) LocalDate end
            ){
        byte[] csv = invoiceService.exportCsv(search, status, clientId, projectId, start, end);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDisposition(ContentDisposition.attachment().filename("BillNova-invoices.csv").build());

        return ResponseEntity.ok().headers(headers).contentLength(csv.length).body(csv);
    }

}

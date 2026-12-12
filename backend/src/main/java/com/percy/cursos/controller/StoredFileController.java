package com.percy.cursos.controller;

import org.springframework.core.io.Resource;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.service.storage.FileStorageService;
import com.percy.cursos.service.storage.StorageArea;

/**
 * Visualización autenticada de capturas de pago enviadas por clientes.
 * Solo personal (ADMIN, CAJERO, MESERO); nunca se cachean en el navegador ni en proxies.
 * El frontend las descarga con HttpClient (JWT) y las muestra como blob.
 * Base URL: /api/v1/files
 */
@RestController
@RequestMapping("/api/v1/files")
public class StoredFileController {

    private final FileStorageService fileStorageService;

    private final QrOrderPaymentRepository payments;

    private final com.percy.cursos.service.ReservationPayments reservations;

    @GetMapping("/reservation-receipts/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'HOST')")
    public ResponseEntity<Resource> reservationReceipt(@PathVariable Integer id) {
        return ImageResponses.inline(reservations.receipt(id), CacheControl.noStore().cachePrivate());
    }

    public StoredFileController(com.percy.cursos.service.ReservationPayments reservations, FileStorageService fileStorageService, QrOrderPaymentRepository payments) {
        this.reservations = reservations;
        this.payments = payments;
        this.fileStorageService = fileStorageService;
    }

    @GetMapping("/payment-receipts/{fileName}")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'MESERO')")
    public ResponseEntity<Resource> paymentReceipt(@PathVariable String fileName, Authentication operator) {
        if (operator.getAuthorities().stream().anyMatch(a -> "ROLE_MESERO".equals(a.getAuthority()))
                && !payments.canWaiterReadReceipt(fileName, operator.getName())) {
            throw new AccessDeniedException("Este voucher no está asignado a tu mesa.");
        }
        return ImageResponses.inline(fileStorageService.load(StorageArea.PAYMENT_RECEIPT, fileName),
                CacheControl.noStore().cachePrivate());
    }
}

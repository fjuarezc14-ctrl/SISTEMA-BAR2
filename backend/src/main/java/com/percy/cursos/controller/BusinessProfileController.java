package com.percy.cursos.controller;

import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.model.BusinessProfile;
import com.percy.cursos.repository.BusinessProfileRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Datos comerciales del establecimiento para comprobantes e impresión.
 * Lectura: cualquier operador autenticado. Edición: solo Administrador.
 */
@RestController
@RequestMapping("/api/v1/business-profile")
public class BusinessProfileController {

    private final BusinessProfileRepository repository;
    private final AtomicReference<BusinessProfile> cachedProfile = new AtomicReference<>();

    public BusinessProfileController(BusinessProfileRepository repository) {
        this.repository = repository;
    }

    public record UpdateBusinessProfileRequest(
            @NotBlank(message = "El nombre del establecimiento es obligatorio")
            @Size(max = 120) String businessName,
            @NotBlank(message = "El RUC es obligatorio")
            @Size(max = 20) String ruc,
            @NotBlank(message = "La dirección es obligatoria")
            @Size(max = 200) String address,
            @Size(max = 30) String phone,
            @NotBlank(message = "El pie de comprobante es obligatorio")
            @Size(max = 200) String receiptFooter,
            Boolean waiterPersonalShiftEnabled,
            Boolean kitchenEnabled) {}

    @GetMapping
    public ResponseEntity<BusinessProfile> getProfile() {
        BusinessProfile cached = cachedProfile.get();
        if (cached != null) {
            return ResponseEntity.ok(cached);
        }
        BusinessProfile profile = repository.findById(BusinessProfile.SINGLETON_ID)
                .orElseGet(() -> repository.save(new BusinessProfile()));
        cachedProfile.set(profile);
        return ResponseEntity.ok(profile);
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BusinessProfile> updateProfile(@Valid @RequestBody UpdateBusinessProfileRequest req) {
        BusinessProfile profile = repository.findById(BusinessProfile.SINGLETON_ID)
                .orElseGet(BusinessProfile::new);
        profile.setId(BusinessProfile.SINGLETON_ID);
        profile.setBusinessName(req.businessName().trim());
        profile.setRuc(req.ruc().trim());
        profile.setAddress(req.address().trim());
        profile.setPhone(req.phone() != null ? req.phone().trim() : "");
        profile.setReceiptFooter(req.receiptFooter().trim());
        profile.setWaiterPersonalShiftEnabled(Boolean.TRUE.equals(req.waiterPersonalShiftEnabled()));
        profile.setKitchenEnabled(Boolean.TRUE.equals(req.kitchenEnabled()));
        BusinessProfile saved = repository.save(profile);
        cachedProfile.set(saved);
        return ResponseEntity.ok(saved);
    }
}

package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.WaiterShiftRequests;
import com.percy.cursos.dto.WaiterShiftResponse;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.WaiterShiftService;
import com.percy.cursos.service.WaiterShiftClosingService;
import com.percy.cursos.service.WaiterHandoverService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

@RestController
@RequestMapping("/api/v1/waiter-shifts")
public class WaiterShiftController {
    private final WaiterShiftService shifts;
    private final UsuarioRepository users;
    private final WaiterHandoverService handovers;
    private final WaiterShiftClosingService closing;

    public WaiterShiftController(WaiterShiftService shifts, UsuarioRepository users, WaiterHandoverService handovers,
            WaiterShiftClosingService closing) {
        this.closing = closing;
        this.shifts = shifts;
        this.users = users;
        this.handovers = handovers;
    }

    @PostMapping("/open")
    @PreAuthorize("hasAnyRole('MESERO', 'ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public WaiterShiftResponse.Shift open(@Valid @RequestBody WaiterShiftRequests.Open request,
            Authentication authentication) {
        return shifts.open(user(authentication), request);
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('MESERO', 'ADMIN')")
    public WaiterShiftResponse current(Authentication authentication) {
        return shifts.current(user(authentication));
    }

    @PostMapping("/{id}/float")
    @PreAuthorize("hasAnyRole('CAJERO', 'ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void giveFloat(@PathVariable @Positive Integer id, @Valid @RequestBody WaiterShiftRequests.FloatGrant request,
            Authentication authentication) {
        shifts.giveFloat(id, user(authentication), request);
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAnyRole('MESERO', 'ADMIN')")
    public WaiterShiftResponse.Shift close(@PathVariable @Positive Integer id,
            @Valid @RequestBody WaiterShiftRequests.Close request, Authentication authentication) {
        return closing.close(id, user(authentication), request);
    }

    @GetMapping("/pending-handover")
    @PreAuthorize("hasAnyRole('CAJERO', 'ADMIN')")
    public List<WaiterShiftResponse.Pending> pendingHandover() {
        return handovers.pending();
    }

    @PostMapping("/{id}/receive")
    @PreAuthorize("hasAnyRole('CAJERO', 'ADMIN')")
    public WaiterShiftResponse.Shift receive(@PathVariable @Positive Integer id,
            @Valid @RequestBody WaiterShiftRequests.Receive request, Authentication authentication) {
        return handovers.receive(id, user(authentication), request);
    }

    @PostMapping("/{id}/force-close")
    @PreAuthorize("hasRole('ADMIN')")
    public WaiterShiftResponse.Shift forceClose(@PathVariable @Positive Integer id,
            @Valid @RequestBody WaiterShiftRequests.ForceClose request, Authentication authentication) {
        return handovers.forceClose(id, user(authentication), request);
    }

    private Usuario user(Authentication authentication) {
        return users.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado."));
    }
}

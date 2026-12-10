package com.percy.cursos.dto;

import java.time.LocalDateTime;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Solicitud de reserva web con lista nominal de asistentes (cero WhatsApp).
 */
public record PublicReservationRequest(
        @NotBlank(message = "El nombre de contacto es obligatorio")
        @Size(max = 100, message = "El nombre no debe exceder 100 caracteres")
        String contactName,

        @NotBlank(message = "El teléfono de contacto es obligatorio")
        @Size(max = 25, message = "El teléfono no debe exceder 25 caracteres")
        String contactPhone,

        @NotNull(message = "La fecha y hora de reserva son obligatorias")
        LocalDateTime reservationDateTime,

        @NotNull(message = "La cantidad de personas es obligatoria")
        @Min(value = 1, message = "Mínimo 1 persona")
        @Max(value = 40, message = "Máximo 40 personas por reserva")
        Integer partySize,

        Integer mesaId,

        List<Integer> mesaIds,

        @Size(max = 50, message = "La zona preferida no debe exceder 50 caracteres")
        String zonePreference,

        @Size(max = 50, message = "El motivo no debe exceder 50 caracteres")
        String occasion,

        @Size(max = 200, message = "Las notas no deben exceder 200 caracteres")
        String notes,

        @NotEmpty(message = "Debes incluir al menos el nombre del titular en la lista de invitados")
        @Size(max = 40)
        List<@NotNull @Valid GuestInput> guests) {

    public record GuestInput(
            @NotBlank(message = "El nombre del invitado es obligatorio")
            @Size(max = 100, message = "El nombre no debe exceder 100 caracteres")
            String guestName,

            @Size(max = 15, message = "El documento no debe exceder 15 caracteres")
            String documentNumber,

            boolean isHost) {}
}

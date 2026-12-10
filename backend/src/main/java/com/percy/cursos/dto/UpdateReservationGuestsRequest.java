package com.percy.cursos.dto;

import java.util.List;
import com.percy.cursos.dto.PublicReservationRequest.GuestInput;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Solicitud pública para completar o editar la lista de invitados de una reserva existente vía qrToken.
 */
public record UpdateReservationGuestsRequest(
        @NotEmpty(message = "Debes incluir al menos al titular en la lista")
        @Size(max = 40)
        List<@NotNull @Valid GuestInput> guests) {}

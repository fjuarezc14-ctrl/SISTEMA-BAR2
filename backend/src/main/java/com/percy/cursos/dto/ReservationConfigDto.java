package com.percy.cursos.dto;

import java.math.BigDecimal;
import com.percy.cursos.model.*;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * DTOs para la administración de reglas globales, zonas/salones y cierres por fecha de reservas.
 */
public final class ReservationConfigDto {

    private ReservationConfigDto() {}

    public record PolicyView(
            @NotNull @Min(1) @Max(40) Integer autoConfirmMaxPartySize,
            @NotNull @Min(1) @Max(100) Integer maxPartySize,
            @NotNull @Min(5) @Max(180) Integer defaultGraceMinutes,
            @NotBlank @Size(max = 200) String defaultPricingNotice,
            @NotBlank @Size(max = 250) String dressCodeText,
            @NotBlank @Size(max = 250) String entryRulesText,
            @Size(max = 200) String birthdayPerkText,
            @NotEmpty(message = "Selecciona al menos un día de atención") List<String> openDays,
            @NotBlank @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Formato de apertura inválido (HH:mm)") String openingTime,
            @NotBlank @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Formato de hora límite inválido (HH:mm)") String arrivalCutoffTime,
            @Size(max = 250) String noShowPolicyText,
            @Pattern(regexp = "^(?:[1-9][0-9]{7,14})?$") String whatsappContactPhone,
            @Pattern(regexp = "^(?:([01][0-9]|2[0-3]):[0-5][0-9])?$") String bookingCutoffTime,
            @Min(1) @Max(120) Integer paymentHoldMinutes,
            @Min(0) @Max(8760) Integer refundDeadlineHours,
            @Min(0) @Max(180) Integer doorToleranceMinutes,
            @Size(max = 60) String bankName,
            @Size(max = 100) String accountHolder,
            @Pattern(regexp = "^(?:[0-9 -]{6,30})?$") String bankAccount) {}

    public record ZoneRequest(
            @NotBlank(message = "El nombre de la zona es obligatorio")
            @Size(max = 50)
            String name,
            @Size(max = 16)
            String icon,
            @Size(max = 160)
            String description,
            @NotNull @Min(0)
            BigDecimal minConsumption,
            boolean requiresApproval,
            boolean active,
            @NotNull @Min(0)
            Integer displayOrder,
            PaymentMode paymentMode,
            DepositType depositType,
            @Min(0) @jakarta.validation.constraints.Digits(integer = 8, fraction = 2) BigDecimal depositValue,
            @Min(0) @jakarta.validation.constraints.Digits(integer = 8, fraction = 2) BigDecimal tablePrice,
            PaymentKind paymentKind) {}

    public record ZoneView(
            Integer id,
            String name,
            String icon,
            String description,
            BigDecimal minConsumption,
            boolean requiresApproval,
            boolean active,
            Integer displayOrder,
            PaymentMode paymentMode,
            DepositType depositType,
            BigDecimal depositValue,
            BigDecimal tablePrice,
            PaymentKind paymentKind) {}

    public record DateBlockRequest(
            @NotNull(message = "La fecha es obligatoria")
            LocalDate blockDate,
            Integer zoneId,
            @NotBlank(message = "El motivo de cierre es obligatorio")
            @Size(max = 160)
            String reason) {}

    public record DateBlockView(
            Integer id,
            LocalDate blockDate,
            Integer zoneId,
            String zoneName,
            String reason,
            boolean active,
            long affectedReservations) {}
}

package com.percy.cursos.model;

import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.List;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Reglas globales de reservas configurables por el Administrador (registro singleton id=1).
 */
@Entity
@Table(name = "reservation_policies")
public class ReservationPolicy {

    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "auto_confirm_max_party_size", nullable = false)
    private Integer autoConfirmMaxPartySize = 8;

    @Column(name = "max_party_size", nullable = false)
    private Integer maxPartySize = 40;

    @Column(name = "default_grace_minutes", nullable = false)
    private Integer defaultGraceMinutes = 30;

    @Column(name = "default_pricing_notice", nullable = false, length = 200)
    private String defaultPricingNotice = "Reserva sin costo · Solo el consumo que realicen";

    @Column(name = "dress_code_text", nullable = false, length = 250)
    private String dressCodeText = "Sport elegante · No gorras, no sandalias, no shorts ni ropa deportiva";

    @Column(name = "entry_rules_text", nullable = false, length = 250)
    private String entryRulesText = "Portar DNI físico obligatorio (No menores de edad, +18)";

    @Column(name = "birthday_perk_text", length = 200)
    private String birthdayPerkText = "Si celebras un cumpleaños, indícalo para coordinar un detalle especial";

    /** Días de apertura separados por coma (ej. FRIDAY,SATURDAY). */
    @Column(name = "open_days", length = 100)
    private String openDays = "FRIDAY,SATURDAY";

    /** Hora de apertura en formato 24h HH:mm (ej. 21:30). */
    @Column(name = "opening_time", length = 5)
    private String openingTime = "21:30";

    /** Hora límite de llegada en formato 24h HH:mm (ej. 23:00). */
    @Column(name = "arrival_cutoff_time", length = 5)
    private String arrivalCutoffTime = "23:00";

    /** Aviso configurable sobre liberación de mesa tras la hora límite. */
    @Column(name = "no_show_policy_text", length = 250)
    private String noShowPolicyText = "Si no llegan hasta la hora límite, la mesa será liberada para otro cliente.";

    public ReservationPolicy() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Integer getAutoConfirmMaxPartySize() { return autoConfirmMaxPartySize; }
    public void setAutoConfirmMaxPartySize(Integer autoConfirmMaxPartySize) {
        this.autoConfirmMaxPartySize = autoConfirmMaxPartySize;
    }

    public Integer getMaxPartySize() { return maxPartySize; }
    public void setMaxPartySize(Integer maxPartySize) { this.maxPartySize = maxPartySize; }

    public Integer getDefaultGraceMinutes() { return defaultGraceMinutes; }
    public void setDefaultGraceMinutes(Integer defaultGraceMinutes) {
        this.defaultGraceMinutes = defaultGraceMinutes;
    }

    public String getDefaultPricingNotice() { return defaultPricingNotice; }
    public void setDefaultPricingNotice(String defaultPricingNotice) {
        this.defaultPricingNotice = defaultPricingNotice;
    }

    public String getDressCodeText() { return dressCodeText; }
    public void setDressCodeText(String dressCodeText) { this.dressCodeText = dressCodeText; }

    public String getEntryRulesText() { return entryRulesText; }
    public void setEntryRulesText(String entryRulesText) { this.entryRulesText = entryRulesText; }

    public String getBirthdayPerkText() { return birthdayPerkText; }
    public void setBirthdayPerkText(String birthdayPerkText) { this.birthdayPerkText = birthdayPerkText; }

    public String getOpenDays() {
        return (openDays == null || openDays.isBlank()) ? "FRIDAY,SATURDAY" : openDays;
    }

    public void setOpenDays(String openDays) {
        this.openDays = openDays;
    }

    public String getOpeningTime() {
        return (openingTime == null || openingTime.isBlank()) ? "21:30" : openingTime;
    }

    public void setOpeningTime(String openingTime) {
        this.openingTime = openingTime;
    }

    public String getArrivalCutoffTime() {
        return (arrivalCutoffTime == null || arrivalCutoffTime.isBlank()) ? "23:00" : arrivalCutoffTime;
    }

    public void setArrivalCutoffTime(String arrivalCutoffTime) {
        this.arrivalCutoffTime = arrivalCutoffTime;
    }

    @Column(name = "whatsapp_contact_phone", length = 15)
    private String whatsappContactPhone;

    public String getWhatsappContactPhone() {
        return whatsappContactPhone;
    }

    public void setWhatsappContactPhone(String phone) {
        whatsappContactPhone = phone == null || phone.isBlank() ? null : phone;
    }

    public String getNoShowPolicyText() {
        return (noShowPolicyText == null || noShowPolicyText.isBlank())
                ? "Si no llegan hasta la hora límite, la mesa será liberada para otro cliente."
                : noShowPolicyText;
    }

    public void setNoShowPolicyText(String noShowPolicyText) {
        this.noShowPolicyText = noShowPolicyText;
    }

    /** Devuelve los días de atención configurados como lista ordenada de nombres DayOfWeek. */
    public List<String> getOpenDaysList() {
        return Arrays.stream(getOpenDays().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return DayOfWeek.valueOf(s.toUpperCase());
                    } catch (IllegalArgumentException ex) {
                        return null;
                    }
                })
                .filter(java.util.Objects::nonNull)
                .distinct()
                .sorted()
                .map(DayOfWeek::name)
                .toList();
    }
}

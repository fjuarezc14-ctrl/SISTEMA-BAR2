package com.percy.cursos.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Evento del bar con control de aforo máximo y tarifas de entrada.
 */
@Entity
@Table(name = "bar_events")
public class BarEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 250)
    private String description;

    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time")
    private LocalTime endTime;

    @Column(name = "max_capacity", nullable = false)
    private Integer maxCapacity;

    @Column(name = "current_attendance", nullable = false)
    private Integer currentAttendance = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BarEventStatus status = BarEventStatus.ACTIVE;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "theme_badge", length = 60)
    private String themeBadge;

    @Column(name = "theme_subtitle", length = 160)
    private String themeSubtitle;

    @Column(name = "theme_accent_color", length = 20)
    private String themeAccentColor;

    @Column(name = "theme_bg_color", length = 20)
    private String themeBgColor;

    @Column(name = "theme_text_color", length = 20)
    private String themeTextColor;

    @Column(name = "cover_image_url", length = 300)
    private String coverImageUrl;

    @OneToMany(mappedBy = "event", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<TicketTier> tiers = new ArrayList<>();

    @Version
    private Long version;

    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
        if (this.currentAttendance == null) {
            this.currentAttendance = 0;
        }
        if (this.status == null) {
            this.status = BarEventStatus.ACTIVE;
        }
    }

    public BarEvent() {}

    public void addTier(TicketTier tier) {
        tiers.add(tier);
        tier.setEvent(this);
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }

    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }

    public LocalTime getEndTime() { return endTime; }
    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }

    public Integer getMaxCapacity() { return maxCapacity; }
    public void setMaxCapacity(Integer maxCapacity) { this.maxCapacity = maxCapacity; }

    public Integer getCurrentAttendance() { return currentAttendance; }
    public void setCurrentAttendance(Integer currentAttendance) { this.currentAttendance = currentAttendance; }

    public BarEventStatus getStatus() { return status; }
    public void setStatus(BarEventStatus status) { this.status = status; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public List<TicketTier> getTiers() { return tiers; }
    public void setTiers(List<TicketTier> tiers) { this.tiers = tiers; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }

    public String getThemeBadge() { return themeBadge; }
    public void setThemeBadge(String themeBadge) { this.themeBadge = themeBadge; }

    public String getThemeSubtitle() { return themeSubtitle; }
    public void setThemeSubtitle(String themeSubtitle) { this.themeSubtitle = themeSubtitle; }

    public String getThemeAccentColor() { return themeAccentColor; }
    public void setThemeAccentColor(String themeAccentColor) { this.themeAccentColor = themeAccentColor; }

    public String getThemeBgColor() { return themeBgColor; }
    public void setThemeBgColor(String themeBgColor) { this.themeBgColor = themeBgColor; }

    public String getThemeTextColor() { return themeTextColor; }
    public void setThemeTextColor(String themeTextColor) { this.themeTextColor = themeTextColor; }

    public String getCoverImageUrl() { return coverImageUrl; }
    public void setCoverImageUrl(String coverImageUrl) { this.coverImageUrl = coverImageUrl; }
}

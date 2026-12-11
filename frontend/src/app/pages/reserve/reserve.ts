import { EditableNumber } from '../../directives/editable-number';
import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { extraerErrorApi } from '../../models/api-error';
import {
  AvailableTable,
  EventNotice,
  ReservationGuestInput,
  ReservationPolicySummary,
  ReservationResponse,
  ZoneAvailability,
} from '../../models/reservation-door.model';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { TemaService } from '../../services/tema.service';

export interface AvailableDateOption {
  isoDate: string;
  dayName: string;
  dayShort: string;
  dayNumber: number;
  monthShort: string;
  relativeTag: string | null;
}

const DAY_KEY_TO_JS: Record<string, number> = {
  SUNDAY: 0,
  MONDAY: 1,
  TUESDAY: 2,
  WEDNESDAY: 3,
  THURSDAY: 4,
  FRIDAY: 5,
  SATURDAY: 6,
};

const JS_TO_DAY_KEY = ['SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'];
const DAY_NAMES_ES = ['Domingo', 'Lunes', 'Martes', 'Miércoles', 'Jueves', 'Viernes', 'Sábado'];
const DAY_SHORTS_ES = ['Dom', 'Lun', 'Mar', 'Mié', 'Jue', 'Vie', 'Sáb'];
const MONTH_SHORTS_ES = ['Ene', 'Feb', 'Mar', 'Abr', 'May', 'Jun', 'Jul', 'Ago', 'Sep', 'Oct', 'Nov', 'Dic'];

@Component({
  selector: 'app-reserve',
  imports: [EditableNumber, CommonModule, FormsModule],
  templateUrl: './reserve.html',
  styleUrl: './reserve.css',
})
export class Reserve implements OnInit, OnDestroy {
  private service = inject(ReservationDoorService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);
  protected tema = inject(TemaService);

  step = signal<1 | 2 | 3>(1);

  contactName = signal<string>('');
  contactPhone = signal<string>('');
  reservationDateTime = signal<string>(this.defaultDateTime());
  partySize = signal<number>(2);
  selectedMesaId = signal<number | null>(null);
  zonePreference = signal<string>('Salón Principal');
  occasion = signal<string>('');
  notes = signal<string>('');
  completeListLater = signal<boolean>(false);
  bulkListText = signal<string>('');
  showBulkPaste = signal<boolean>(false);
  guests = signal<ReservationGuestInput[]>([
    { guestName: '', documentNumber: '', isHost: true },
    { guestName: '', documentNumber: '', isHost: false },
  ]);

  tables = signal<AvailableTable[]>([]);
  zones = signal<ZoneAvailability[]>([]);
  policy = signal<ReservationPolicySummary | null>(null);
  dateBlocked = signal<boolean>(false);
  blockReason = signal<string | null>(null);
  eventNotice = signal<EventNotice | null>(null);

  private availabilityRequest?: Subscription;
  private hasManualDateSelection = false;
  availabilityError = signal(false);
  qrError = signal(false);
  loadingTables = signal<boolean>(false);
  submitting = signal<boolean>(false);
  errorMsg = signal<string | null>(null);
  copiedNotice = signal<string | null>(null);

  readonly occasions = ['Cumpleaños', 'After Office', 'Aniversario', 'Celebración', 'Salida'];
  readonly partyPresets = [2, 4, 6, 8, 12];

  availableDates = computed<AvailableDateOption[]>(() => {
    const openKeys = this.policy()?.openDays?.length
      ? this.policy()!.openDays
      : ['FRIDAY', 'SATURDAY'];
    const allowedSet = new Set(openKeys.map((k) => DAY_KEY_TO_JS[k]).filter((v) => v !== undefined));
    if (allowedSet.size === 0) return [];

    const pad = (n: number) => String(n).padStart(2, '0');
    const now = new Date();
    const todayIso = `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
    const tomorrow = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
    const tomorrowIso = `${tomorrow.getFullYear()}-${pad(tomorrow.getMonth() + 1)}-${pad(tomorrow.getDate())}`;

    const options: AvailableDateOption[] = [];
    const openTime = this.policy()?.openingTime || '21:30';
    const cutoffTime = this.policy()?.arrivalCutoffTime || '23:00';
    const isPastTodayCutoff = this.isPastCutoffForToday(now, openTime, cutoffTime);

    for (let offset = 0; offset < 45 && options.length < 10; offset++) {
      if (offset === 0 && isPastTodayCutoff) continue;
      const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() + offset);
      if (!allowedSet.has(d.getDay())) continue;
      const isoDate = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
      options.push({
        isoDate,
        dayName: DAY_NAMES_ES[d.getDay()],
        dayShort: DAY_SHORTS_ES[d.getDay()],
        dayNumber: d.getDate(),
        monthShort: MONTH_SHORTS_ES[d.getMonth()],
        relativeTag: isoDate === todayIso ? 'Hoy' : isoDate === tomorrowIso ? 'Mañana' : null,
      });
    }
    return options;
  });

  selectedDateIso = computed(() => this.reservationDateTime().slice(0, 10));

  selectedDateLabel = computed(() => this.formatLongDateEs(this.reservationDateTime()));

  openDaysSummary = computed(() => {
    const keys = this.policy()?.openDays ?? ['FRIDAY', 'SATURDAY'];
    const labels = keys
      .map((k) => DAY_KEY_TO_JS[k])
      .filter((idx) => idx !== undefined)
      .map((idx) => DAY_NAMES_ES[idx]);
    if (labels.length === 0) return 'Consultar días';
    if (labels.length === 1) return labels[0];
    return `${labels.slice(0, -1).join(', ')} y ${labels[labels.length - 1]}`;
  });

  selectedZone = computed(() =>
    this.zones().find((z) => z.name === this.zonePreference()) ?? null
  );

  willRequireApproval = computed(() => {
    const p = this.policy();
    const z = this.selectedZone();
    if (z?.requiresApproval) return true;
    if (p && this.partySize() > p.autoConfirmMaxPartySize) return true;
    return false;
  });

  createdPass = signal<ReservationResponse | null>(null);
  passQrDataUrl = signal<string | null>(null);
  editingPassGuests = signal<boolean>(false);
  confirmingCancel = signal<boolean>(false);

  // Consulta de reserva existente por código + teléfono
  showLookup = signal<boolean>(false);
  lookupCode = signal<string>('');
  lookupPhone = signal<string>('');
  lookupLoading = signal<boolean>(false);
  lookupError = signal<string | null>(null);

  ngOnInit(): void {
    const token = this.route.snapshot.queryParamMap.get('token');
    if (token) {
      this.loadPassByToken(token);
      return;
    }
    this.loadAvailability();
  }

  private loadPassByToken(token: string): void {
    this.service.getPublicPass(token).subscribe({
      next: async (res) => {
        this.createdPass.set(res);
        this.guests.set(
          res.guests.map((g) => ({
            guestName: g.guestName,
            documentNumber: g.documentNumber ?? '',
            isHost: g.isHost,
          }))
        );
        await this.generateQr(res.qrToken);
      },
      error: () => this.loadAvailability(),
    });
  }

  applyOccasion(occ: string): void {
    this.occasion.set(this.occasion() === occ ? '' : occ);
  }

  scrollTo(elementId: string): void {
    document.getElementById(elementId)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  private defaultDateTime(): string {
    const d = new Date(Date.now() + 2 * 60 * 60 * 1000);
    d.setMinutes(0, 0, 0);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:00`;
  }

  ngOnDestroy(): void {
    this.availabilityRequest?.unsubscribe();
  }

  loadAvailability(): void {
    this.availabilityRequest?.unsubscribe();
    this.selectedMesaId.set(null);
    this.availabilityError.set(false);
    this.loadingTables.set(true);
    this.availabilityRequest = this.service
      .getAvailability(this.reservationDateTime(), this.partySize())
      .subscribe({
        next: (res) => {
          this.tables.set(res.tables);
          this.zones.set(res.zones ?? []);
          this.policy.set(res.policy ?? null);
          this.dateBlocked.set(Boolean(res.dateBlocked));
          this.blockReason.set(res.blockReason ?? null);
          this.eventNotice.set(res.eventNotice ?? null);

          // Si el usuario aún no eligió día y la fecha por defecto cae en un día cerrado, ajusta al próximo día abierto
          if (!this.hasManualDateSelection && res.policy?.openDays?.length) {
            const currentDate = new Date(`${this.selectedDateIso()}T12:00:00`);
            const currentKey = JS_TO_DAY_KEY[currentDate.getDay()];
            if (!res.policy.openDays.includes(currentKey)) {
              const firstOpen = this.availableDates()[0];
              if (firstOpen) {
                const openTime = res.policy.openingTime || '21:30';
                this.hasManualDateSelection = true;
                this.reservationDateTime.set(`${firstOpen.isoDate}T${openTime}`);
                this.loadAvailability();
                return;
              }
            } else if (res.policy.openingTime) {
              const expectedDt = `${this.selectedDateIso()}T${res.policy.openingTime}`;
              if (this.reservationDateTime() !== expectedDt) {
                this.reservationDateTime.set(expectedDt);
              }
            }
          }

          const currentZone = this.zones().find((z) => z.name === this.zonePreference() && z.available);
          if (!currentZone) {
            const firstAvailable = this.zones().find((z) => z.available) ?? this.zones()[0];
            if (firstAvailable) this.zonePreference.set(firstAvailable.name);
          }
          this.loadingTables.set(false);
        },
        error: () => {
          this.loadingTables.set(false);
          this.availabilityError.set(true);
        },
      });
  }

  selectDay(isoDate: string): void {
    this.hasManualDateSelection = true;
    const openTime = this.policy()?.openingTime || '21:30';
    this.reservationDateTime.set(`${isoDate}T${openTime}`);
    this.loadAvailability();
  }

  onDateTimeChange(val: string): void {
    this.hasManualDateSelection = true;
    this.reservationDateTime.set(val);
    this.loadAvailability();
  }

  stepPartySize(delta: number): void {
    this.onPartySizeChange(this.partySize() + delta);
  }

  private isPastCutoffForToday(now: Date, openHhmm: string, cutoffHhmm: string): boolean {
    const [oh, om] = openHhmm.split(':').map(Number);
    const [ch, cm] = cutoffHhmm.split(':').map(Number);
    if ([oh, om, ch, cm].some(Number.isNaN)) return false;
    const cutoffDate = new Date(now.getFullYear(), now.getMonth(), now.getDate(), ch, cm, 0, 0);
    if (ch < oh || (ch === oh && cm < om)) {
      cutoffDate.setDate(cutoffDate.getDate() + 1);
    }
    return now.getTime() >= cutoffDate.getTime();
  }

  formatTime12h(hhmm?: string | null): string {
    if (!hhmm || !hhmm.includes(':')) return hhmm ?? '';
    const [hStr, mStr] = hhmm.split(':');
    const h = Number(hStr);
    const m = Number(mStr);
    if (Number.isNaN(h) || Number.isNaN(m)) return hhmm;
    const suffix = h >= 12 ? 'PM' : 'AM';
    const hour12 = h % 12 === 0 ? 12 : h % 12;
    return `${hour12}:${String(m).padStart(2, '0')} ${suffix}`;
  }

  formatLongDateEs(isoDateTime?: string | null): string {
    if (!isoDateTime) return '';
    const datePart = isoDateTime.slice(0, 10);
    const parsed = new Date(`${datePart}T12:00:00`);
    if (Number.isNaN(parsed.getTime())) return datePart;
    const formatted = parsed.toLocaleDateString('es-PE', {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      year: 'numeric',
    });
    return formatted.charAt(0).toUpperCase() + formatted.slice(1);
  }

  onPartySizeChange(raw: number): void {
    const max = this.policy()?.maxPartySize ?? 40;
    const count = Math.max(1, Math.min(max, Number(raw) || 1));
    this.partySize.set(count);
    this.selectedMesaId.set(null);
    this.guests.update((list) => {
      const next = [...list];
      while (next.length < count) {
        next.push({ guestName: '', documentNumber: '', isHost: next.length === 0 });
      }
      return next.slice(0, count);
    });
    this.loadAvailability();
  }

  goToStep(target: 1 | 2 | 3): void {
    this.errorMsg.set(null);
    if (target >= 2) {
      if (this.dateBlocked()) {
        this.errorMsg.set(this.blockReason() || 'Esta fecha no admite reservas.');
        return;
      }
      const z = this.selectedZone();
      if (z && !z.available) {
        this.errorMsg.set(z.blockedReason || `La zona ${z.name} no tiene disponibilidad para ${this.partySize()} personas.`);
        return;
      }
    }
    if (target === 3) {
      if (!this.contactName().trim() || !this.contactPhone().trim()) {
        this.errorMsg.set('Completa tu nombre y teléfono/WhatsApp para continuar.');
        return;
      }
    }
    this.step.set(target);
  }

  syncHostName(name: string): void {
    const anterior = this.contactName();
    this.contactName.set(name);
    this.guests.update((list) =>
      list.map((g, idx) =>
        idx === 0 && (!g.guestName || g.guestName === anterior)
          ? { ...g, guestName: name, isHost: true }
          : g
      )
    );
  }

  updateGuest(index: number, field: 'guestName' | 'documentNumber', value: string): void {
    this.guests.update((list) =>
      list.map((g, i) => (i === index ? { ...g, [field]: value } : g))
    );
  }

  applyBulkList(): void {
    const lines = this.bulkListText()
      .split(/\r?\n/)
      .map((l) => l.replace(/^[-•*\d.)\s]+/, '').trim())
      .filter((l) => l.length > 0);
    if (lines.length === 0) return;

    const max = this.partySize();
    const hostName = this.contactName().trim() || lines[0];
    const next: ReservationGuestInput[] = [{ guestName: hostName, documentNumber: '', isHost: true }];
    for (const line of lines) {
      if (next.length >= max) break;
      if (line.toLowerCase() === hostName.toLowerCase() && next.length === 1) continue;
      next.push({ guestName: line, documentNumber: '', isHost: false });
    }
    while (next.length < max && !this.completeListLater()) {
      next.push({ guestName: '', documentNumber: '', isHost: false });
    }
    this.guests.set(next);
    this.showBulkPaste.set(false);
    this.bulkListText.set('');
  }

  submit(): void {
    if (this.submitting()) return;
    const name = this.contactName().trim();
    const phone = this.contactPhone().trim();
    if (!name || !phone) {
      this.errorMsg.set('Completa tu nombre y teléfono de contacto.');
      return;
    }

    let cleanGuests: ReservationGuestInput[];
    if (this.completeListLater()) {
      const filled = this.guests()
        .map((g, idx) => ({
          guestName: (idx === 0 && !g.guestName.trim() ? name : g.guestName).trim(),
          documentNumber: g.documentNumber?.trim() || undefined,
          isHost: idx === 0,
        }))
        .filter((g, idx) => idx === 0 || g.guestName.length > 0);
      cleanGuests = filled;
    } else {
      cleanGuests = this.guests().map((g, idx) => ({
        guestName: (idx === 0 && !g.guestName.trim() ? name : g.guestName).trim(),
        documentNumber: g.documentNumber?.trim() || undefined,
        isHost: idx === 0,
      }));
      if (cleanGuests.some((g) => !g.guestName)) {
        this.errorMsg.set('Completa los nombres faltantes o marca "Completar lista después".');
        return;
      }
    }

    this.submitting.set(true);
    this.errorMsg.set(null);

    this.service
      .createPublicReservation({
        contactName: name,
        contactPhone: phone,
        reservationDateTime: `${this.reservationDateTime()}:00`.slice(0, 19),
        partySize: this.partySize(),
        mesaId: this.selectedMesaId(),
        zonePreference: this.zonePreference(),
        occasion: this.occasion() || undefined,
        notes: this.notes().trim() || undefined,
        guests: cleanGuests,
      })
      .subscribe({
        next: async (res) => {
          this.submitting.set(false);
          this.createdPass.set(res);
          await this.generateQr(res.qrToken);
        },
        error: (err) => {
          this.submitting.set(false);
          this.errorMsg.set(extraerErrorApi(err, 'No se pudo registrar tu reserva.'));
        },
      });
  }

  saveUpdatedGuests(): void {
    const pass = this.createdPass();
    if (!pass || this.submitting()) return;
    const cleaned = this.guests()
      .map((g, idx) => ({
        guestName: (idx === 0 && !g.guestName.trim() ? pass.contactName : g.guestName).trim(),
        documentNumber: g.documentNumber?.trim() || undefined,
        isHost: idx === 0,
      }))
      .filter((g, idx) => idx === 0 || g.guestName.length > 0);

    this.submitting.set(true);
    this.service.updatePublicGuests(pass.qrToken, cleaned).subscribe({
      next: (updated) => {
        this.submitting.set(false);
        this.createdPass.set(updated);
        this.editingPassGuests.set(false);
      },
      error: (err) => {
        this.submitting.set(false);
        this.errorMsg.set(extraerErrorApi(err, 'No se pudo actualizar la lista.'));
      },
    });
  }

  openEditPassGuests(): void {
    const pass = this.createdPass();
    if (!pass) return;
    const list: ReservationGuestInput[] = pass.guests.map((g) => ({
      guestName: g.guestName,
      documentNumber: g.documentNumber ?? '',
      isHost: g.isHost,
    }));
    while (list.length < pass.partySize) {
      list.push({ guestName: '', documentNumber: '', isHost: false });
    }
    this.guests.set(list);
    this.editingPassGuests.set(true);
  }

  private buildSummaryLines(p: ReservationResponse): string[] {
    const fecha = this.formatLongDateEs(p.reservationDateTime);
    const horaApertura = p.openingTime ? this.formatTime12h(p.openingTime) : '';
    const horaLimite = p.arrivalCutoffTime
      ? this.formatTime12h(p.arrivalCutoffTime)
      : p.arrivalDeadline
        ? new Date(p.arrivalDeadline).toLocaleTimeString('es-PE', { hour: '2-digit', minute: '2-digit' })
        : '';
    const link = `${window.location.origin}/reserve?token=${encodeURIComponent(p.qrToken)}`;
    return [
      p.status === 'PENDING_APPROVAL'
        ? `⏳ Solicitud de reserva (${p.reservationCode}):`
        : p.status === 'CANCELLED'
          ? `❌ Reserva cancelada (${p.reservationCode}):`
          : `✅ Reserva confirmada (${p.reservationCode}):`,
      `- Nombre: ${p.contactName}`,
      `- Fecha: ${fecha}`,
      horaApertura ? `- Apertura del local: ${horaApertura}` : null,
      horaLimite ? `- Llegada límite: hasta las ${horaLimite} (${p.noShowPolicyText || 'de lo contrario se libera la mesa'})` : null,
      `- Personas: ${p.partySize}`,
      p.occasion ? `- Motivo: ${p.occasion}` : null,
      `- Zona: ${p.zonePreference || 'Salón'}${p.tableNumber ? ' (' + p.tableNumber + ')' : ''}`,
      p.minConsumption && p.minConsumption > 0 ? `- Consumo mínimo sugerido: S/ ${p.minConsumption}` : '- Sin costo de reserva (solo consumo)',
      p.dressCodeText ? `- Vestimenta: ${p.dressCodeText}` : null,
      p.entryRulesText ? `- Ingreso: ${p.entryRulesText}` : null,
      `- Lista / Pase QR: ${link}`,
    ].filter((l): l is string => Boolean(l));
  }

  async copyWhatsAppSummary(): Promise<void> {
    const p = this.createdPass();
    if (!p) return;
    const lines = this.buildSummaryLines(p);

    try {
      await navigator.clipboard.writeText(lines.join('\n'));
      this.copiedNotice.set('Resumen copiado para WhatsApp ✓');
      setTimeout(() => this.copiedNotice.set(null), 3000);
    } catch {
      this.copiedNotice.set('No se pudo copiar automáticamente.');
    }
  }

  whatsAppShareUrl(): string {
    const p = this.createdPass();
    if (!p) return 'https://wa.me/';
    const text = encodeURIComponent(this.buildSummaryLines(p).join('\n'));
    return `https://wa.me/?text=${text}`;
  }

  buildCalendarIcs(p: ReservationResponse): string {
    const start = new Date(p.reservationDateTime);
    const end = p.arrivalDeadline
      ? new Date(p.arrivalDeadline)
      : new Date(start.getTime() + 90 * 60 * 1000);
    const fmt = (d: Date) => {
      const pad = (n: number) => String(n).padStart(2, '0');
      return `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}T${pad(d.getHours())}${pad(d.getMinutes())}00`;
    };
    const cutoffText = this.formatTime12h(p.arrivalCutoffTime || '23:00');
    const desc = [
      `Código: ${p.reservationCode}`,
      `Personas: ${p.partySize}`,
      `Zona: ${p.zonePreference || 'Salón'}`,
      `Llegada límite: ${cutoffText}`,
      p.noShowPolicyText || '',
    ].filter(Boolean).join('\\n');

    return [
      'BEGIN:VCALENDAR',
      'VERSION:2.0',
      'PRODID:-//JaranaBar//Reservas//ES',
      'BEGIN:VEVENT',
      `UID:${p.reservationCode}@jaranabar`,
      `DTSTART:${fmt(start)}`,
      `DTEND:${fmt(end)}`,
      `SUMMARY:Reserva JaranaBar (${p.reservationCode})`,
      `DESCRIPTION:${desc}`,
      'END:VEVENT',
      'END:VCALENDAR',
    ].join('\r\n');
  }

  downloadCalendarEvent(): void {
    const p = this.createdPass();
    if (!p) return;
    const ics = this.buildCalendarIcs(p);
    const blob = new Blob([ics], { type: 'text/calendar;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${p.reservationCode}.ics`;
    a.click();
    URL.revokeObjectURL(url);
  }

  searchExistingReservation(): void {
    const code = this.lookupCode().trim();
    const phone = this.lookupPhone().trim();
    if (!code || !phone) {
      this.lookupError.set('Ingresa tu código de reserva y teléfono.');
      return;
    }
    this.lookupLoading.set(true);
    this.lookupError.set(null);
    this.service.lookupPublicPass(code, phone).subscribe({
      next: async (res) => {
        this.lookupLoading.set(false);
        this.showLookup.set(false);
        this.createdPass.set(res);
        this.guests.set(
          res.guests.map((g) => ({
            guestName: g.guestName,
            documentNumber: g.documentNumber ?? '',
            isHost: g.isHost,
          }))
        );
        await this.generateQr(res.qrToken);
      },
      error: (err) => {
        this.lookupLoading.set(false);
        this.lookupError.set(extraerErrorApi(err, 'No encontramos una reserva con esos datos.'));
      },
    });
  }

  cancelCurrentReservation(): void {
    const p = this.createdPass();
    if (!p || this.submitting()) return;
    this.submitting.set(true);
    this.errorMsg.set(null);
    this.service.cancelPublicReservation(p.qrToken).subscribe({
      next: (updated) => {
        this.submitting.set(false);
        this.confirmingCancel.set(false);
        this.createdPass.set(updated);
      },
      error: (err) => {
        this.submitting.set(false);
        this.errorMsg.set(extraerErrorApi(err, 'No se pudo cancelar la reserva.'));
      },
    });
  }

  private async generateQr(token: string): Promise<void> {
    try {
      const QRCode = (await import('qrcode')).default;
      this.passQrDataUrl.set(await QRCode.toDataURL(token, { width: 260, margin: 2 }));
    } catch {
      this.qrError.set(true);
    }
  }

  printPass(): void {
    window.print();
  }

  newReservation(): void {
    this.qrError.set(false);
    this.createdPass.set(null);
    this.passQrDataUrl.set(null);
    this.editingPassGuests.set(false);
    this.confirmingCancel.set(false);
    this.errorMsg.set(null);
    this.step.set(1);
    void this.router.navigate([], { relativeTo: this.route, queryParams: {} });
    this.loadAvailability();
  }
}

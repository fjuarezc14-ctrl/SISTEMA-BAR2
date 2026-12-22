import { EditableNumber } from '../../directives/editable-number';
import { CommonModule } from '@angular/common';
import { Component, computed, DestroyRef, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { renderPass, tableLabel } from './reservation-pass';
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
import { environment } from '../../../environments/environment';
import { PaymentDestination } from '../../models/reservation-door.model';
import { TemaService } from '../../services/tema.service';

interface BookingSession {
  deadline: number;
  code?: string;
  pending?: boolean;
  token?: string;
  downloaded?: boolean;
  checkout?: string;
}

const SESSION_KEY = 'TAITA DISCO.reservation';
const FIVE_MINUTES = 300_000;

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

  private closedDate = signal('');
  private now = signal(new Date());
  private calendarClock?: ReturnType<typeof setInterval>;
  private checkoutPoll?: ReturnType<typeof setInterval>;
  private fetchingPayment = false;
  destinations = signal<PaymentDestination[]>([]);
  channel = signal('');
  destination = computed(() => this.destinations().find(d => d.channel === this.channel()));
  receipt = signal<File | null>(null);
  uploading = signal(false);
  paymentError = signal('');
  hasPaidZones = computed(() => this.zones().some(z => !!z.checkoutAmount));
  availableDates = computed<AvailableDateOption[]>(() => {
    const openKeys = this.policy()?.openDays?.length
      ? this.policy()!.openDays
      : ['FRIDAY', 'SATURDAY'];
    const allowedSet = new Set(openKeys.map((k) => DAY_KEY_TO_JS[k]).filter((v) => v !== undefined));
    if (allowedSet.size === 0) return [];

    const pad = (n: number) => String(n).padStart(2, '0');
    const now = new Date(this.now().toLocaleString('en-US', { timeZone: 'America/Lima' }));
    const todayIso = `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
    const tomorrow = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
    const tomorrowIso = `${tomorrow.getFullYear()}-${pad(tomorrow.getMonth() + 1)}-${pad(tomorrow.getDate())}`;

    const options: AvailableDateOption[] = [];
    const openTime = this.policy()?.openingTime || '21:30';
    const cutoffTime = this.policy()?.arrivalCutoffTime || '23:00';
    const cutoff = this.policy()?.bookingCutoffTime;
    const isPastTodayCutoff = this.closedDate() === todayIso || this.isPastCutoffForToday(now, openTime, cutoffTime)
      || (!!cutoff && now.getTime() >= new Date(todayIso + 'T' + cutoff).getTime());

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
  editingPassGuests = signal<boolean>(false);
  confirmingCancel = signal<boolean>(false);

  // Consulta de reserva existente por código + teléfono
  showLookup = signal<boolean>(false);
  lookupCode = signal<string>('');
  lookupPhone = signal<string>('');
  lookupLoading = signal<boolean>(false);
  lookupError = signal<string | null>(null);

  readonly tableLabel = tableLabel;
  readonly activePass = computed(() => ['CONFIRMED', 'PENDING_APPROVAL', 'PARTIAL_CHECKIN']
    .includes(this.createdPass()?.status ?? ''));
  private readonly destroyRef = inject(DestroyRef);
  private clock?: ReturnType<typeof setInterval>;
  private session: BookingSession = { deadline: 0 };
  seconds = signal(0);
  expired = signal<BookingSession | null>(null);
  restoring = signal(false);
  sending = signal(false);
  passImage = signal<string | null>(null);
  timeLabel = computed(() => {
    const left = this.seconds();
    return [Math.floor(left / 60), left % 60].map(n => String(n).padStart(2, '0')).join(':');
  });
  recoveryUrl = computed(() => {
    const phone = this.policy()?.whatsappContactPhone;
    const code = this.expired()?.code;
    if (!phone || !code) return null;
    return 'https://wa.me/' + phone + '?text=' + encodeURIComponent(
      'Hola, necesito recuperar mi pase de reserva ' + code + '.'
    );
  });

  ngOnInit(): void {
    this.loadAvailability();
    this.calendarClock = setInterval(() => {
      this.now.set(new Date());
      if (this.policy() && !this.createdPass() && !this.availableDates().some(d => d.isoDate === this.selectedDateIso())) {
        const next = this.availableDates()[0];
        if (next) { this.step.set(1); this.selectDay(next.isoDate); }
      }
    }, 15000);
    const saved = sessionStorage.getItem(SESSION_KEY);
    const previous: BookingSession | null = saved ? JSON.parse(saved) : null;
    const link = this.route.snapshot.queryParamMap.get('token');
    const token = link || previous?.token;
    if (!link && previous?.checkout) {
      this.restoring.set(true);
      this.refreshPayment(previous.checkout);
      return;
    }
    if (token) {
      const resume = previous?.token === token ? previous : undefined;
      if (resume && !resume.downloaded && resume.deadline <= Date.now()) {
        this.expire(resume);
        return;
      }
      this.restoring.set(true);
      this.service.getPublicPass(token).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: pass => this.openPass(pass, resume),
        error: () => {
          this.restoring.set(false);
          this.expire(resume ?? { deadline: 0 });
          this.showLookup.set(true);
          this.lookupError.set('No se pudo abrir el pase. Consulta con tu código y teléfono.');
        },
      });
      return;
    }
    this.startClock(previous ?? { deadline: Date.now() + FIVE_MINUTES });
  }

  private startClock(session: BookingSession): void {
    clearInterval(this.clock);
    this.session = session;
    sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
    this.seconds.set(0);
    if (session.downloaded) return;
    this.clock = setInterval(() => this.tick(), 1000);
    this.tick();
  }

  private tick(): void {
    const remaining = Math.max(0, Math.ceil((this.session.deadline - Date.now()) / 1000));
    this.seconds.set(remaining);
    if (this.session.checkout) {
      if (!remaining) { clearInterval(this.clock); this.refreshPayment(this.session.checkout); }
      return;
    }
    if (!remaining && !this.sending()) this.expire(this.session);
  }

  private expire(session: BookingSession): void {
    clearInterval(this.clock);
    const ended = { code: session.code, pending: session.pending, deadline: 0 };
    sessionStorage.setItem(SESSION_KEY, JSON.stringify(ended));
    this.session = ended;
    this.seconds.set(0);
    this.resetFields();
    this.scrollTo('reservation-top');
    this.expired.set(ended);
    this.lookupCode.set(ended.code ?? '');
    this.clearToken();
  }

  private clearToken(): void {
    if (this.route.snapshot.queryParamMap.has('token')) {
      void this.router.navigate([], { relativeTo: this.route, queryParams: {}, replaceUrl: true });
    }
  }

  loadMethods(): void {
    this.service.reservationMethods().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: methods => {
        this.destinations.set(methods);
        if (!this.destination()) this.channel.set(methods[0]?.channel ?? '');
        this.paymentError.set(methods.length ? '' : 'No hay medios de pago disponibles.');
      },
      error: () => this.paymentError.set('No se pudieron cargar los medios de pago.'),
    });
  }

  qrUrl(path: string): string {
    return path.startsWith('/api/') ? environment.apiUrl + path.slice(4) : '';
  }

  refreshPayment(reference = this.createdPass()?.checkoutToken): void {
    if (!reference || this.fetchingPayment || this.uploading()) return;
    this.fetchingPayment = true;
    this.service.checkout(reference).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: pass => {
        this.fetchingPayment = false;
        if (!this.restoring() && this.createdPass()?.checkoutToken !== reference) return;
        const previous = this.createdPass();
        if (pass.status !== 'PENDING_PAYMENT' || !previous || pass.receiptUploadedAt !== previous.receiptUploadedAt
            || pass.paymentRejection !== previous.paymentRejection || pass.receiptAvailable !== previous.receiptAvailable) {
          this.openPass(pass);
        }
      },
      error: () => {
        this.fetchingPayment = false;
        if (this.restoring()) {
          this.restoring.set(false);
          this.showLookup.set(true);
          this.lookupError.set('Consulta el pago con tu código y teléfono.');
        } else this.paymentError.set('No pudimos consultar el pago. Vuelve a comprobar el estado.');
      },
    });
  }

  chooseReceipt(event: Event): void {
    const file = (event.target as HTMLInputElement).files?.[0];
    this.receipt.set(null);
    this.paymentError.set('');
    if (!file) return;
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type) || file.size > 3145728 || !file.size) {
      this.paymentError.set('Elige una imagen JPG, PNG o WEBP de hasta 3 MB.');
    } else this.receipt.set(file);
  }

  sendReceipt(): void {
    const ref = this.createdPass()?.checkoutToken;
    const file = this.receipt();
    if (!ref || !file || !this.destination() || this.uploading()) return;
    this.uploading.set(true);
    this.service.uploadReceipt(ref, this.channel(), file).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: pass => { this.uploading.set(false); this.openPass(pass); },
      error: err => {
        this.uploading.set(false);
        this.paymentError.set(extraerErrorApi(err, 'No se pudo enviar la captura. Reintenta.') ?? 'Reintenta.');
        this.refreshPayment(ref);
      },
    });
  }

  private openPass(pass: ReservationResponse, resume?: BookingSession): void {
    this.restoring.set(false);
    this.expired.set(null);
    this.showLookup.set(false);
    this.errorMsg.set(null);
    clearInterval(this.checkoutPoll);
    this.receipt.set(null);
    this.paymentError.set('');
    this.createdPass.set(pass);
    if (pass.status === 'PENDING_PAYMENT' && pass.checkoutToken) {
      this.passImage.set(null);
      const waiting = !!pass.receiptUploadedAt;
      const deadline = Date.parse(pass.paymentExpiresAt! + '-05:00');
      this.startClock({ deadline, checkout: pass.checkoutToken, code: pass.reservationCode, downloaded: waiting });
      if (!pass.receiptAvailable) this.loadMethods();
      this.checkoutPoll = setInterval(() => {
        if (!document.hidden) this.refreshPayment();
      }, waiting ? 10000 : 15000);
      this.scrollTo('reservation-top');
      return;
    }
    if (!this.activePass()) {
      clearInterval(this.clock);
      this.seconds.set(0);
      sessionStorage.removeItem(SESSION_KEY);
      return;
    }
    this.startClock({
      ...resume,
      deadline: resume?.deadline ?? Date.now() + FIVE_MINUTES,
      token: pass.qrToken,
      code: pass.reservationCode,
      pending: pass.status === 'PENDING_APPROVAL',
    });
    if (this.createdPass()) void this.generateQr(pass.qrToken);
    this.scrollTo('reservation-top');
  }

  async copyCode(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.expired()?.code ?? '');
      this.copiedNotice.set('Código copiado');
    } catch {
      this.copiedNotice.set('Selecciona el código para copiarlo.');
    }
  }

  applyOccasion(occ: string): void {
    this.occasion.set(this.occasion() === occ ? '' : occ);
  }

  scrollTo(elementId: string): void {
    document.getElementById(elementId)?.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
  }

  private defaultDateTime(): string {
    const d = new Date(new Date().toLocaleString('en-US', { timeZone: 'America/Lima' }));
    d.setMinutes(0, 0, 0);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:00`;
  }

  ngOnDestroy(): void {
    clearInterval(this.calendarClock);
    clearInterval(this.checkoutPoll);
    clearInterval(this.clock);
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
            if (!res.policy.openDays.includes(currentKey) || !this.availableDates().some(d => d.isoDate === this.selectedDateIso())) {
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
                this.loadAvailability();
                return;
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
        error: (err) => {
          this.loadingTables.set(false);
          if (err.error?.error === 'BOOKING_CLOSED') {
            this.skipClosedDate();
            return;
          }
          this.availabilityError.set(true);
        },
      });
  }

  private skipClosedDate(): void {
    const closed = this.selectedDateIso();
    this.closedDate.set(closed);
    this.step.set(1);
    const next = new Date(closed + 'T12:00:00');
    next.setDate(next.getDate() + 1);
    this.hasManualDateSelection = false;
    this.reservationDateTime.set(next.toISOString().slice(0, 10) + 'T21:30');
    this.loadAvailability();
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
    this.scrollTo('reserve-form');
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
    const clean = field === 'documentNumber' ? value.replace(/\D+/g, '').slice(0, 12) : value;
    this.guests.update((list) =>
      list.map((g, i) => (i === index ? { ...g, [field]: clean } : g))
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
    if (this.submitting() || this.lookupLoading() || this.createdPass()) return;
    this.tick();
    if (this.expired()) return;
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

    this.sending.set(true);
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
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          this.sending.set(false);
          this.submitting.set(false);
          this.openPass(res);
        },
        error: (err) => {
          this.sending.set(false);
          this.submitting.set(false);
          this.tick();
          if (this.expired()) return;
          if (err.error?.error === 'BOOKING_CLOSED') {
            this.skipClosedDate();
            this.errorMsg.set('Cerraron las reservas de hoy. Elige otra fecha.');
            return;
          }
          if (err.status === 409 && err.error?.error === 'TABLE_UNAVAILABLE') {
            this.step.set(1);
            this.loadAvailability();
            this.scrollTo('reserve-form');
          }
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
        if (this.createdPass()?.qrToken !== updated.qrToken) return;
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
      'PRODID:-//TAITA DISCO//Reservas//ES',
      'BEGIN:VEVENT',
      `UID:${p.reservationCode}@TAITA DISCO`,
      `DTSTART:${fmt(start)}`,
      `DTEND:${fmt(end)}`,
      `SUMMARY:Reserva TAITA DISCO (${p.reservationCode})`,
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
    if (this.sending() || this.lookupLoading()) return;
    const code = this.lookupCode().trim();
    const phone = this.lookupPhone().trim();
    if (!code || !phone) {
      this.lookupError.set('Ingresa tu código de reserva y teléfono.');
      return;
    }
    this.lookupLoading.set(true);
    this.lookupError.set(null);
    this.service.lookupPublicPass(code, phone).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        this.lookupLoading.set(false);
        this.openPass(res);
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
        if (this.createdPass()?.qrToken !== updated.qrToken) return;
        this.confirmingCancel.set(false);
        this.createdPass.set(updated);
        this.passImage.set(null);
        clearInterval(this.clock);
        this.seconds.set(0);
        sessionStorage.removeItem(SESSION_KEY);
        this.clearToken();
      },
      error: (err) => {
        this.submitting.set(false);
        this.errorMsg.set(extraerErrorApi(err, 'No se pudo cancelar la reserva.'));
      },
    });
  }

  async generateQr(token: string): Promise<void> {
    this.qrError.set(false);
    try {
      const pass = this.createdPass();
      if (!pass || pass.qrToken !== token) return;
      const image = await renderPass(pass, this.formatLongDateEs(pass.reservationDateTime),
        this.formatTime12h(pass.openingTime || '21:30'),
        this.formatTime12h(pass.arrivalCutoffTime || '23:00'));
      if (this.createdPass()?.qrToken === token) this.passImage.set(image);
    } catch {
      if (this.createdPass()?.qrToken === token) this.qrError.set(true);
    }
  }

  downloadPass(): void {
    const pass = this.createdPass();
    const image = this.passImage();
    if (!image || !pass) return;
    if (!this.session.downloaded && this.session.deadline <= Date.now()) {
      this.expire(this.session);
      return;
    }
    const link = document.createElement('a');
    link.href = image;
    link.download = 'TaitaDisco-Pase-' + pass.reservationCode + '.png';
    link.click();
    this.startClock({ ...this.session, downloaded: true });
  }

  printPass(): void {
    window.print();
  }

  private resetFields(): void {
    clearInterval(this.checkoutPoll);
    this.receipt.set(null);
    this.contactName.set('');
    this.contactPhone.set('');
    this.lookupPhone.set('');
    this.lookupCode.set('');
    this.lookupError.set(null);
    this.showLookup.set(false);
    this.copiedNotice.set(null);
    this.notes.set('');
    this.occasion.set('');
    this.bulkListText.set('');
    this.showBulkPaste.set(false);
    this.completeListLater.set(false);
    this.partySize.set(2);
    this.selectedMesaId.set(null);
    this.zonePreference.set('Salón Principal');
    this.hasManualDateSelection = false;
    this.reservationDateTime.set(this.defaultDateTime());
    this.guests.set([{ guestName: '', isHost: true }, { guestName: '', isHost: false }]);
    this.qrError.set(false);
    this.createdPass.set(null);
    this.passImage.set(null);
    this.editingPassGuests.set(false);
    this.confirmingCancel.set(false);
    this.errorMsg.set(null);
    this.step.set(1);
  }

  newReservation(): void {
    this.resetFields();
    this.expired.set(null);
    this.clearToken();
    this.startClock({ deadline: Date.now() + FIVE_MINUTES });
    this.loadAvailability();
  }
}

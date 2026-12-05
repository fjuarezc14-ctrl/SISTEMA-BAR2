import { EditableNumber } from '../../directives/editable-number';
import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { forkJoin, Observable, of, switchMap } from 'rxjs';
import { CashOpeningForm } from '../../components/cash-opening-form/cash-opening-form';
import { CashRegisterStatus } from '../../models/cash-register.model';
import { AperturaCajaRequest, OpeningChecklist } from '../../models/turno-caja.model';
import { extraerErrorApi } from '../../models/api-error';
import {
  BarEventResponse,
  BarEventCreatePayload,
  IssuedTicketResponse,
  ReservationResponse,
  ScanTicketResponse,
  TicketTierView,
} from '../../models/reservation-door.model';
import { AuthService } from '../../services/auth.service';
import { CajaService } from '../../services/caja.service';
import { CashRegisterService } from '../../services/cash-register.service';
import { NotificacionService } from '../../services/notificacion.service';
import { ReservationDoorService } from '../../services/reservation-door.service';

@Component({
  selector: 'app-door',
  imports: [EditableNumber, CommonModule, FormsModule, CashOpeningForm],
  templateUrl: './door.html',
  styleUrl: './door.css',
})
export class Door implements OnInit, OnDestroy {
  protected auth = inject(AuthService);
  private doorService = inject(ReservationDoorService);
  private cajaService = inject(CajaService);
  private cashRegisterService = inject(CashRegisterService);
  private notif = inject(NotificacionService);

  activeTab = signal<'RESERVATIONS' | 'TICKETS' | 'EVENTS'>('RESERVATIONS');
  events = signal<BarEventResponse[]>([]);
  reservations = signal<ReservationResponse[]>([]);
  recentTickets = signal<IssuedTicketResponse[]>([]);

  openingDoor = signal<{ register: CashRegisterStatus; checklist: OpeningChecklist } | null>(null);
  hasOpenShift = signal<boolean>(false);
  reservationQuery = signal<string>('');
  busy = signal<boolean>(false);

  // Escáner QR
  scanInput = signal<string>('');
  scanResult = signal<{ ok: boolean; title: string; detail: string } | null>(null);
  cameraActive = signal<boolean>(false);
  private mediaStream: MediaStream | null = null;
  private cameraTimer?: ReturnType<typeof setInterval>;

  // Emisión rápida de entradas en puerta
  selectedTierId = signal<number | null>(null);
  ticketQuantity = signal<number>(1);
  attendeeName = signal<string>('');
  attendeeDni = signal<string>('');
  paymentMethod = signal<'EFECTIVO' | 'YAPE' | 'PLIN' | 'TARJETA'>('EFECTIVO');
  cashReceived = signal<number | null>(null);
  admitImmediately = signal<boolean>(true);
  lastIssuedTickets = signal<{ ticket: IssuedTicketResponse; qrDataUrl: string | null }[]>([]);

  // Creación de evento (Admin)
  newEventName = signal<string>('');
  newEventDate = signal<string>(new Date().toISOString().slice(0, 10));
  newEventStart = signal<string>('21:00');
  newEventCapacity = signal<number>(150);
  newTierName = signal<string>('General');
  newTierPrice = signal<number>(25);
  newTierQuota = signal<number>(150);
  managedEventId = signal<number | null>(null);
  managedEvent = computed(() => this.events().find((event) => event.id === this.managedEventId()));
  editingTier = signal<TicketTierView | null>(null);

  activeEvent = computed(
    () => this.events().find((e) => e.status === 'ACTIVE') ?? this.events()[0] ?? null
  );

  capacityPct = computed(() => {
    const ev = this.activeEvent();
    if (!ev || !ev.maxCapacity) return 0;
    return Math.min(100, Math.round((ev.currentAttendance / ev.maxCapacity) * 100));
  });

  availableTiers = computed(() =>
    this.events()
      .filter((e) => e.status === 'ACTIVE' || e.status === 'UPCOMING')
      .flatMap((e) => e.tiers.filter((t) => t.active).map((t) => ({ eventName: e.name, ...t })))
  );
  selectedTier = computed(() => this.availableTiers().find((tier) => tier.id === this.selectedTierId()));
  requiresTicketIdentity = computed(() => {
    const tier = this.selectedTier();
    return !!tier && (tier.price === 0 || /^(VIP|PREVENTA|CORTES)/i.test(tier.name));
  });

  private pollTimer?: ReturnType<typeof setInterval>;

  ngOnInit(): void {
    this.refreshAll();
    this.pollTimer = setInterval(() => {
      if (document.visibilityState === 'visible') {
        this.refreshAll();
      }
    }, 10000);
  }

  ngOnDestroy(): void {
    if (this.pollTimer) clearInterval(this.pollTimer);
    this.stopCamera();
  }

  refreshAll(): void {
    forkJoin({
      events: this.doorService.listEvents(),
      reservations: this.doorService.searchDoorReservations(this.reservationQuery()),
      tickets: this.doorService.listRecentTickets(),
      shift: this.cajaService.hayTurnoAbierto(),
    }).subscribe({
      next: ({ events, reservations, tickets, shift }) => {
        this.events.set(events);
        this.reservations.set(reservations);
        this.recentTickets.set(tickets);
        this.hasOpenShift.set(shift.doorShiftOpen === true);
        if (!this.selectedTierId() && this.availableTiers().length > 0) {
          this.selectedTierId.set(this.availableTiers()[0].id);
        }
      },
    });
  }

  searchReservations(): void {
    this.doorService.searchDoorReservations(this.reservationQuery()).subscribe({
      next: (list) => this.reservations.set(list),
    });
  }

  checkInGuest(reservationId: number, guestId: number): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.doorService.checkInGuest(reservationId, guestId).subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.reservations.update((list) => list.map((r) => (r.id === updated.id ? updated : r)));
        this.notif.mostrar('Ingreso registrado correctamente', 'exito');
        this.refreshAll();
      },
      error: (err) => {
        this.busy.set(false);
        this.showError(err, 'No se pudo registrar el check-in');
      },
    });
  }

  cancelReservation(reservationId: number): void {
    this.doorService.cancelReservation(reservationId).subscribe({
      next: (updated) => {
        this.reservations.update((list) => list.map((r) => (r.id === updated.id ? updated : r)));
        this.notif.mostrar('Reserva cancelada', 'exito');
      },
      error: (err) => this.showError(err, 'No se pudo cancelar la reserva'),
    });
  }

  openDoorShift(): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.cashRegisterService.list().pipe(switchMap(registers => {
      const register = registers.find(r => r.code === 'CAJA-PUERTA' && r.active && !r.occupied);
      if (!register) return of(null);
      return forkJoin({ register: of(register), checklist: this.cajaService.openingChecklist(register.id) });
    })).subscribe({
      next: opening => {
        this.busy.set(false);
        if (opening) this.openingDoor.set(opening);
        else this.notif.mostrar('Caja Puerta no está disponible para abrir un turno.', 'error');
      },
      error: error => {
        this.busy.set(false);
        this.showError(error, 'No se pudieron consultar las verificaciones de apertura.');
      },
    });
  }

  confirmDoorOpening(request: AperturaCajaRequest): void {
    const opening = this.openingDoor();
    if (!opening || this.busy()) return;
    this.busy.set(true);
    this.cajaService.abrirTurno({ ...request, cashRegisterId: opening.register.id }).subscribe({
      next: () => {
        this.busy.set(false);
        this.openingDoor.set(null);
        this.hasOpenShift.set(true);
        this.notif.mostrar(`Turno abierto en ${opening.register.name}`, 'exito');
      },
      error: error => {
        this.busy.set(false);
        this.showError(error, 'No se pudo abrir turno en puerta.');
      },
    });
  }

  issueTickets(): void {
    const tier = this.selectedTier();
    if (!tier || this.busy() || (tier.price > 0 && !this.hasOpenShift())) return;
    const dni = this.attendeeDni().trim();
    if ((this.requiresTicketIdentity() && !this.attendeeName().trim())
        || ((this.requiresTicketIdentity() || dni) && !/^[0-9]{8}$/.test(dni))) {
      this.notif.mostrar('Ingresa el nombre completo y un DNI válido de 8 dígitos', 'error');
      return;
    }
    this.busy.set(true);
    this.doorService
      .issueTickets({
        tierId: tier.id,
        quantity: this.ticketQuantity(),
        attendeeName: this.attendeeName().trim() || undefined,
        attendeeDni: this.attendeeDni().trim() || undefined,
        paymentMethod: this.paymentMethod(),
        cashReceived: this.cashReceived() ?? undefined,
        admitImmediately: this.admitImmediately(),
      })
      .subscribe({
        next: async (list) => {
          this.busy.set(false);
          this.attendeeName.set('');
          this.attendeeDni.set('');
          const QRCode = (await import('qrcode')).default;
          const withQr = await Promise.all(
            list.map(async (ticket) => ({
              ticket,
              qrDataUrl: await QRCode.toDataURL(ticket.qrToken, { width: 160, margin: 1 }),
            }))
          );
          this.lastIssuedTickets.set(withQr);
          this.notif.mostrar(`${list.length} entrada(s) emitida(s)`, 'exito');
          this.refreshAll();
        },
        error: (err) => {
          this.busy.set(false);
          this.showError(err, 'No se pudieron emitir las entradas');
        },
      });
  }

  scanCode(raw?: string): void {
    const code = (raw ?? this.scanInput()).trim();
    if (!code || this.busy()) return;
    this.busy.set(true);
    this.doorService.findReservationPass(code).pipe(
      switchMap((reservations) => reservations.length > 0
        ? of<ReservationResponse[] | ScanTicketResponse>(reservations)
        : this.doorService.scanTicket(code)),
    ).subscribe({
      next: (res) => {
        this.busy.set(false);
        this.scanInput.set('');
        if (Array.isArray(res)) {
          this.reservationQuery.set(res[0].reservationCode);
          this.reservations.set(res);
          this.scanResult.set(null);
          this.activeTab.set('RESERVATIONS');
          return;
        }
        this.scanResult.set({
          ok: true,
          title: '✓ PASE VÁLIDO — ADMITIDO',
          detail: `${res.message} · Aforo: ${res.currentAttendance}/${res.maxCapacity}`,
        });
        this.refreshAll();
      },
      error: (err) => {
        this.busy.set(false);
        this.scanInput.set('');
        this.scanResult.set({
          ok: false,
          title: '✕ ACCESO DENEGADO',
          detail: extraerErrorApi(err, 'Entrada inválida o ya utilizada') ?? 'Entrada inválida',
        });
      },
    });
  }

  async toggleCameraScanner(): Promise<void> {
    if (this.cameraActive()) {
      this.stopCamera();
      return;
    }
    if (!('BarcodeDetector' in window)) {
      this.notif.mostrar('Tu navegador no soporta cámara BarcodeDetector; usa el lector/campo manual', 'aviso');
      return;
    }
    try {
      this.mediaStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } });
      this.cameraActive.set(true);
      setTimeout(() => void this.startCameraLoop(), 150);
    } catch {
      this.notif.mostrar('No se pudo acceder a la cámara del dispositivo', 'error');
    }
  }

  private async startCameraLoop(): Promise<void> {
    const video = document.getElementById('door-qr-video') as HTMLVideoElement | null;
    if (!video || !this.mediaStream) return;
    video.srcObject = this.mediaStream;
    const Detector = (window as unknown as { BarcodeDetector: new (opts: { formats: string[] }) => { detect: (el: HTMLVideoElement) => Promise<{ rawValue: string }[]> } }).BarcodeDetector;
    try {
      await video.play();
      const detector = new Detector({ formats: ['qr_code'] });

      this.cameraTimer = setInterval(async () => {
        if (!this.cameraActive() || this.busy()) return;
        try {
          const codes = await detector.detect(video);
          if (codes.length > 0 && codes[0].rawValue) {
            this.stopCamera();
            this.scanCode(codes[0].rawValue);
          }
        } catch {
          this.stopCamera();
          this.notif.mostrar('No se pudo leer el QR. Ingresa el código manualmente.', 'aviso');
        }
      }, 500);
    } catch {
      this.stopCamera();
      this.notif.mostrar('No se pudo iniciar el escáner. Ingresa el código manualmente.', 'aviso');
    }
  }

  stopCamera(): void {
    this.cameraActive.set(false);
    if (this.cameraTimer) {
      clearInterval(this.cameraTimer);
      this.cameraTimer = undefined;
    }
    if (this.mediaStream) {
      this.mediaStream.getTracks().forEach((t) => t.stop());
      this.mediaStream = null;
    }
  }

  createEvent(): void {
    if (!this.newEventName().trim() || this.busy()) return;
    this.busy.set(true);
    this.doorService
      .createEvent({
        name: this.newEventName().trim(),
        eventDate: this.newEventDate(),
        startTime: `${this.newEventStart()}:00`.slice(0, 8),
        maxCapacity: Number(this.newEventCapacity()),
        tiers: [
          {
            name: this.newTierName().trim() || 'General',
            price: Number(this.newTierPrice()),
            totalQuota: Number(this.newTierQuota()),
          },
        ],
      })
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.newEventName.set('');
          this.notif.mostrar('Evento creado con éxito', 'exito');
          this.refreshAll();
        },
        error: (err) => {
          this.busy.set(false);
          this.showError(err, 'No se pudo crear el evento');
        },
      });
  }

  toggleEventStatus(ev: BarEventResponse): void {
    const next = ev.status === 'ACTIVE' ? 'CLOSED' : 'ACTIVE';
    this.doorService.updateEventStatus(ev.id, next).subscribe({
      next: () => {
        this.notif.mostrar(`Evento ${next === 'ACTIVE' ? 'activado' : 'cerrado'}`, 'exito');
        this.refreshAll();
      },
      error: (err) => this.showError(err, 'No se pudo actualizar el evento'),
    });
  }

  saveEventDetails(eventId: number, payload: Omit<BarEventCreatePayload, 'tiers'>): void {
    if (!payload.name.trim() || !payload.eventDate || !payload.startTime
        || !Number.isInteger(payload.maxCapacity) || payload.maxCapacity < 1) return;
    this.applyEventChange(this.doorService.updateEvent(eventId, {
      ...payload,
      name: payload.name.trim(),
      endTime: payload.endTime || undefined,
    }));
  }

  saveTier(eventId: number, name: string, price: number, totalQuota: number): void {
    if (!name.trim() || !Number.isFinite(price) || price < 0 || !Number.isInteger(totalQuota) || totalQuota < 1) return;
    this.applyEventChange(this.doorService.saveTier(eventId, this.editingTier()?.id ?? null, {
      name: name.trim(), price, totalQuota,
    }));
  }

  toggleTier(eventId: number, tier: TicketTierView): void {
    this.applyEventChange(this.doorService.updateTierStatus(eventId, tier.id, !tier.active));
  }

  private applyEventChange(request: Observable<BarEventResponse>): void {
    if (this.busy()) return;
    this.busy.set(true);
    request.subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.events.update((events) => events.map((event) => event.id === updated.id ? updated : event));
        this.editingTier.set(null);
        this.notif.mostrar('Cambios guardados', 'exito');
      },
      error: (error) => {
        this.busy.set(false);
        this.showError(error, 'No se pudieron guardar los cambios');
      },
    });
  }

  private showError(err: any, fallback: string): void {
    const msg = extraerErrorApi(err, fallback);
    if (msg) this.notif.mostrar(msg, 'error');
  }
}

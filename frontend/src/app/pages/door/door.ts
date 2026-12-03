import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { forkJoin } from 'rxjs';
import { extraerErrorApi } from '../../models/api-error';
import {
  BarEventResponse,
  IssuedTicketResponse,
  ReservationResponse,
  ScanTicketResponse,
} from '../../models/reservation-door.model';
import { AuthService } from '../../services/auth.service';
import { CajaService } from '../../services/caja.service';
import { CashRegisterService } from '../../services/cash-register.service';
import { NotificacionService } from '../../services/notificacion.service';
import { ReservationDoorService } from '../../services/reservation-door.service';

@Component({
  selector: 'app-door',
  imports: [CommonModule, FormsModule],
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
        this.hasOpenShift.set(shift.abierto);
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
    this.cashRegisterService.list().subscribe({
      next: (registers) => {
        const doorReg = registers.find((r) => r.code === 'CAJA-PUERTA' && !r.occupied)
          ?? registers.find((r) => !r.virtualChannel && r.active && !r.occupied);
        if (!doorReg) {
          this.notif.mostrar('No hay cajas físicas libres disponibles para abrir turno', 'error');
          return;
        }
        this.cajaService.abrirTurno({ cashRegisterId: doorReg.id, fondoInicial: 0 }).subscribe({
          next: () => {
            this.hasOpenShift.set(true);
            this.notif.mostrar(`Turno abierto en ${doorReg.name}`, 'exito');
          },
          error: (err) => this.showError(err, 'No se pudo abrir turno en puerta'),
        });
      },
    });
  }

  issueTickets(): void {
    const tierId = this.selectedTierId();
    if (!tierId || this.busy()) return;
    this.busy.set(true);
    this.doorService
      .issueTickets({
        tierId,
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
    this.doorService.scanTicket(code).subscribe({
      next: (res: ScanTicketResponse) => {
        this.busy.set(false);
        this.scanInput.set('');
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
      setTimeout(() => this.startCameraLoop(), 150);
    } catch {
      this.notif.mostrar('No se pudo acceder a la cámara del dispositivo', 'error');
    }
  }

  private startCameraLoop(): void {
    const video = document.getElementById('door-qr-video') as HTMLVideoElement | null;
    if (!video || !this.mediaStream) return;
    video.srcObject = this.mediaStream;
    void video.play();
    const Detector = (window as unknown as { BarcodeDetector: new (opts: { formats: string[] }) => { detect: (el: HTMLVideoElement) => Promise<{ rawValue: string }[]> } }).BarcodeDetector;
    const detector = new Detector({ formats: ['qr_code'] });

    this.cameraTimer = setInterval(async () => {
      if (!this.cameraActive() || this.busy()) return;
      try {
        const codes = await detector.detect(video);
        if (codes.length > 0 && codes[0].rawValue) {
          this.stopCamera();
          this.scanCode(codes[0].rawValue);
        }
      } catch {}
    }, 500);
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

  private showError(err: any, fallback: string): void {
    const msg = extraerErrorApi(err, fallback);
    if (msg) this.notif.mostrar(msg, 'error');
  }
}

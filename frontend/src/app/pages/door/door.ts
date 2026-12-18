import { SecureImageService } from '../../services/secure-image.service';
import { DoorStatus } from '../../models/reservation-door.model';
import { EditableNumber } from '../../directives/editable-number';
import { CommonModule } from '@angular/common';
import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { forkJoin, Observable, of, switchMap } from 'rxjs';
import { CashOpeningForm } from '../../components/cash-opening-form/cash-opening-form';
import { CashRegisterStatus } from '../../models/cash-register.model';
import { AperturaCajaRequest, OpeningChecklist } from '../../models/turno-caja.model';
import { extraerErrorApi } from '../../models/api-error';
import {
  BarEventResponse,
  BarEventCreatePayload,
  DoorAvailableTable,
  IssuedTicketResponse,
  ReservationGuestInput,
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
  imports: [EditableNumber, CommonModule, FormsModule, RouterLink, CashOpeningForm],
  templateUrl: './door.html',
  styleUrl: './door.css',
})
export class Door implements OnInit, OnDestroy {
  protected auth = inject(AuthService);
  private doorService = inject(ReservationDoorService);
  private cajaService = inject(CajaService);
  private cashRegisterService = inject(CashRegisterService);
  private notif = inject(NotificacionService);

  activeTab = signal<'RESERVATIONS' | 'TICKETS' | 'EVENTS' | 'PAYMENTS' | 'CASH' | 'MANUAL'>('RESERVATIONS');
  events = signal<BarEventResponse[]>([]);
  reservations = signal<ReservationResponse[]>([]);
  recentTickets = signal<IssuedTicketResponse[]>([]);

  openingDoor = signal<{ register: CashRegisterStatus; checklist: OpeningChecklist } | null>(null);
  hasOpenShift = signal<boolean>(false);
  reservationQuery = signal<string>('');
  reservationDateFilter = signal<'TODAY' | 'TOMORROW' | 'UPCOMING' | 'ALL'>('TODAY');
  reservationStatusFilter = signal<'ACTIVE' | 'PENDING_PAYMENT' | 'PENDING_APPROVAL' | 'CONFIRMED' | 'PARTIAL_CHECKIN' | 'COMPLETED_CHECKIN' | 'INACTIVE'>('ACTIVE');
  private images = inject(SecureImageService);
  door = signal<DoorStatus | null>(null);
  overrideReason = signal('');
  canEnter = computed(() => !!this.door()?.open || (this.auth.esAdmin() && this.overrideReason().trim().length >= 4));
  queue = signal<ReservationResponse[]>([]);
  reviewing = signal<ReservationResponse | null>(null);
  receiptUrl = signal('');
  detail = signal('');
  private receiptRequest?: import('rxjs').Subscription;

  openPayment(r: ReservationResponse): void {
    this.closePayment();
    this.reviewing.set(r);
    if (!r.receiptAvailable) return;
    this.receiptRequest = this.images.loadObjectUrl('/api/v1/files/reservation-receipts/' + r.id).subscribe({
      next: url => this.receiptUrl.set(url),
      error: err => this.showError(err, 'No se pudo abrir la captura.'),
    });
  }

  closePayment(): void {
    this.receiptRequest?.unsubscribe();
    this.images.revoke(this.receiptUrl());
    this.reviewing.set(null);
    this.receiptUrl.set('');
    this.detail.set('');
  }

  decide(action: 'APPROVE' | 'REJECT' | 'REFUND'): void {
    const r = this.reviewing();
    if (!r || this.busy() || (action !== 'APPROVE' && !this.auth.esAdmin())) return;
    this.busy.set(true);
    this.doorService.reviewPayment(r, action, this.detail().trim()).subscribe({
      next: updated => {
        this.busy.set(false);
        this.closePayment();
        this.notif.mostrar(action === 'APPROVE' ? 'Abono verificado. Pase confirmado.' :
          action === 'REFUND' ? 'Devolución registrada.' : 'Captura rechazada. El cliente puede reenviarla.', 'exito');
        if (action === 'APPROVE' && this.isSameLocalDate(updated.reservationDateTime, 0)) this.focusReservation(updated);
        this.refreshAll();
      },
      error: err => {
        this.busy.set(false);
        this.showError(err, 'No se pudo revisar el pago.');
      },
    });
  }

  private focusReservation(r: ReservationResponse): void {
    this.activeTab.set('RESERVATIONS');
    this.reservationDateFilter.set('TODAY');
    this.reservationStatusFilter.set('ACTIVE');
    this.reservationQuery.set(r.reservationCode);
    this.reservations.set([r]);
    this.expandedReservationIds.set(new Set([r.id]));
    this.stopCamera();
    setTimeout(() => document.getElementById('reservation-' + r.id)?.scrollIntoView?.({ block: 'nearest' }));
  }

  canCheckIn(r: ReservationResponse): boolean {
    return this.canEnter() && this.isSameLocalDate(r.reservationDateTime, 0)
      && ['CONFIRMED', 'PARTIAL_CHECKIN'].includes(r.status);
  }
  expandedReservationIds = signal<Set<number>>(new Set());
  pendingAction = signal<{ reservationId: number; type: 'CANCEL' | 'NO_SHOW' } | null>(null);
  busy = signal<boolean>(false);

  // Gestión de mesa(s), aprobación, invitado adicional y QR de reserva en puerta
  reassigningReservation = signal<ReservationResponse | null>(null);
  reassignMode = signal<'REASSIGN' | 'APPROVE'>('REASSIGN');
  doorTables = signal<DoorAvailableTable[]>([]);
  loadingDoorTables = signal<boolean>(false);
  selectedReassignMesaIds = signal<number[]>([]);
  approvalMinConsumption = signal<number | null>(null);
  selectedTablesCapacity = computed(() => {
    const ids = new Set(this.selectedReassignMesaIds());
    return this.doorTables()
      .filter((t) => ids.has(t.id))
      .reduce((acc, t) => acc + (t.maxCapacity ?? t.capacity), 0);
  });

  addingGuestForId = signal<number | null>(null);
  newGuestName = signal<string>('');
  newGuestDni = signal<string>('');

  qrModalReservation = signal<{ reservation: ReservationResponse; qrDataUrl: string | null } | null>(null);

  // Creación manual de reserva desde Puerta
  showCreateReservationModal = signal<boolean>(false);
  resContactName = signal<string>('');
  resContactPhone = signal<string>('');
  resDateTime = signal<string>('');
  resPartySize = signal<number>(2);
  resMesaId = signal<number | null>(null);
  resZone = signal<string>('Salón Principal');
  resNotes = signal<string>('');
  resGuests = signal<ReservationGuestInput[]>([
    { guestName: '', documentNumber: '', isHost: true },
    { guestName: '', documentNumber: '', isHost: false },
  ]);
  createResTables = signal<DoorAvailableTable[]>([]);
  loadingCreateResTables = signal<boolean>(false);
  readonly resZones = ['Salón Principal', 'Terraza', 'Barra VIP'];
  readonly resOccasions = ['Cumpleaños', 'After Office', 'Aniversario', 'Celebración'];

  private searchDebounceTimer?: ReturnType<typeof setTimeout>;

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
  showCreateEventModal = signal<boolean>(false);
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

  // Diseñador mini-Canva para la landing pública (/evento/:id)
  editThemeBadge = signal<string>('');
  editThemeSubtitle = signal<string>('');
  editThemeBg = signal<string>('#121110');
  editThemeAccent = signal<string>('#e0482d');
  editThemeText = signal<string>('#f5f3ef');
  editCoverUrl = signal<string>('');

  readonly landingPresets = [
    { name: 'Año Nuevo Dorado', badge: '🥂 Año Nuevo', bg: '#0f1014', accent: '#d97706', text: '#fef3c7' },
    { name: 'Neón Club', badge: '⚡ Noche de DJ', bg: '#0b0816', accent: '#9333ea', text: '#f3e8ff' },
    { name: 'Gala Carbón', badge: '✨ Evento Especial', bg: '#121110', accent: '#e0482d', text: '#f5f3ef' },
    { name: 'Tropical Sunset', badge: '🌴 Sunset Bar', bg: '#13241d', accent: '#059669', text: '#ecfdf5' },
  ];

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

  includeInactiveReservations = computed(() => this.reservationStatusFilter() === 'INACTIVE');

  filteredReservations = computed(() => {
    const list = this.reservations();
    const dateFilter = this.reservationDateFilter();
    const statusFilter = this.reservationStatusFilter();
    return list.filter((r) => {
      const statusOk =
        statusFilter === 'ACTIVE'
          ? r.status === 'PENDING_PAYMENT' || r.status === 'PENDING_APPROVAL' || r.status === 'CONFIRMED' || r.status === 'PARTIAL_CHECKIN' || r.status === 'COMPLETED_CHECKIN'
          : statusFilter === 'INACTIVE'
            ? r.status === 'EXPIRED' || r.status === 'CANCELLED' || r.status === 'NO_SHOW'
            : r.status === statusFilter;
      if (!statusOk) return false;

      if (dateFilter === 'ALL') return true;
      if (dateFilter === 'TODAY') return this.isSameLocalDate(r.reservationDateTime, 0);
      if (dateFilter === 'TOMORROW') return this.isSameLocalDate(r.reservationDateTime, 1);
      return this.isTodayOrFuture(r.reservationDateTime);
    });
  });

  reservationKpis = computed(() => {
    const all = this.reservations().filter(r => this.isSameLocalDate(r.reservationDateTime, 0));
    const active = all.filter((r) => r.status === 'CONFIRMED' || r.status === 'PARTIAL_CHECKIN' || r.status === 'COMPLETED_CHECKIN');
    return {
      todayCount: active.filter((r) => this.isSameLocalDate(r.reservationDateTime, 0)).length,
      approvalCount: all.filter((r) => r.status === 'PENDING_APPROVAL').length,
      pendingCount: all.filter(r => ['PENDING_APPROVAL', 'PENDING_PAYMENT'].includes(r.status)).length,
      expected: all.filter(r => r.status === 'CONFIRMED').length,
      inProgressCount: all.filter((r) => r.status === 'PARTIAL_CHECKIN' || r.status === 'COMPLETED_CHECKIN').length,
      guestsCheckedIn: active.reduce((acc, r) => acc + r.checkedInCount, 0),
      guestsExpected: active.reduce((acc, r) => acc + r.guests.length, 0),
    };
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
    this.closePayment();
    if (this.pollTimer) clearInterval(this.pollTimer);
    if (this.searchDebounceTimer) clearTimeout(this.searchDebounceTimer);
    this.stopCamera();
  }

  refreshAll(): void {
    forkJoin({
      status: this.doorService.doorStatus(),
      queue: this.doorService.paymentQueue(),
      events: this.doorService.listEvents(),
      reservations: this.doorService.searchDoorReservations(this.reservationQuery(), this.includeInactiveReservations()),
      tickets: this.doorService.listRecentTickets(),
      shift: this.cajaService.hayTurnoAbierto(),
    }).subscribe({
      next: ({ events, reservations, tickets, shift, status, queue }) => {
        this.door.set(status);
        if (status.open) this.overrideReason.set('');
        this.queue.set(queue);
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

  onReservationQueryChange(val: string): void {
    this.reservationQuery.set(val);
    if (this.searchDebounceTimer) clearTimeout(this.searchDebounceTimer);
    this.searchDebounceTimer = setTimeout(() => this.searchReservations(), 300);
  }

  clearReservationSearch(): void {
    this.reservationQuery.set('');
    this.searchReservations();
  }

  setReservationStatusFilter(filter: 'ACTIVE' | 'PENDING_PAYMENT' | 'PENDING_APPROVAL' | 'CONFIRMED' | 'PARTIAL_CHECKIN' | 'COMPLETED_CHECKIN' | 'INACTIVE'): void {
    const wasInactive = this.includeInactiveReservations();
    this.reservationStatusFilter.set(filter);
    if (wasInactive !== this.includeInactiveReservations()) {
      this.searchReservations();
    }
  }

  searchReservations(): void {
    this.doorService.searchDoorReservations(this.reservationQuery(), this.includeInactiveReservations()).subscribe({
      next: (list) => this.reservations.set(list),
    });
  }

  checkInGuest(reservationId: number, guestId: number): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.doorService.checkInGuest(reservationId, guestId, this.overrideReason()).subscribe({
      next: (updated) => {
        this.overrideReason.set('');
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

  checkInAllGuests(reservationId: number): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.doorService.checkInAllGuests(reservationId, this.overrideReason()).subscribe({
      next: (updated) => {
        this.overrideReason.set('');
        this.busy.set(false);
        this.reservations.update((list) => list.map((r) => (r.id === updated.id ? updated : r)));
        this.notif.mostrar('Todo el grupo registrado correctamente', 'exito');
        this.refreshAll();
      },
      error: (err) => {
        this.busy.set(false);
        this.showError(err, 'No se pudo registrar el check-in grupal');
      },
    });
  }

  requestReservationAction(reservationId: number, type: 'CANCEL' | 'NO_SHOW'): void {
    this.pendingAction.set({ reservationId, type });
  }

  confirmPendingAction(): void {
    const action = this.pendingAction();
    if (!action || this.busy()) return;
    this.busy.set(true);
    const req = action.type === 'CANCEL'
      ? this.doorService.cancelReservation(action.reservationId)
      : this.doorService.markReservationNoShow(action.reservationId);
    req.subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.pendingAction.set(null);
        this.reservations.update((list) => list.map((r) => (r.id === updated.id ? updated : r)));
        this.notif.mostrar(action.type === 'CANCEL' ? 'Reserva cancelada' : 'Reserva marcada como No asistió', 'exito');
      },
      error: (err) => {
        this.busy.set(false);
        this.pendingAction.set(null);
        this.showError(err, 'No se pudo actualizar la reserva');
      },
    });
  }

  isReservationExpanded(r: ReservationResponse): boolean {
    return r.status !== 'COMPLETED_CHECKIN' || this.expandedReservationIds().has(r.id);
  }

  toggleReservationExpanded(id: number): void {
    this.expandedReservationIds.update((set) => {
      const next = new Set(set);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  openReassignTableModal(r: ReservationResponse, mode: 'REASSIGN' | 'APPROVE' = 'REASSIGN'): void {
    this.reassignMode.set(mode);
    this.reassigningReservation.set(r);
    const currentIds = r.assignedTables?.length
      ? r.assignedTables.map((t) => t.id)
      : (r.mesaId != null ? [r.mesaId] : []);
    this.selectedReassignMesaIds.set(currentIds);
    this.approvalMinConsumption.set(r.minConsumption ?? null);
    this.loadingDoorTables.set(true);
    this.doorTables.set([]);
    this.doorService.getDoorTableAvailability(r.reservationDateTime, r.id).subscribe({
      next: (res) => {
        this.doorTables.set(res.tables);
        this.loadingDoorTables.set(false);
      },
      error: (err) => {
        this.loadingDoorTables.set(false);
        this.showError(err, 'No se pudo consultar la disponibilidad de mesas');
      },
    });
  }

  toggleReassignMesa(mesaId: number): void {
    this.selectedReassignMesaIds.update((ids) =>
      ids.includes(mesaId) ? ids.filter((id) => id !== mesaId) : [...ids, mesaId]
    );
  }

  confirmReassignTable(): void {
    const r = this.reassigningReservation();
    const mesaIds = this.selectedReassignMesaIds();
    if (!r || mesaIds.length === 0 || this.busy()) return;
    this.busy.set(true);
    const req$ = this.reassignMode() === 'APPROVE'
      ? this.doorService.approveReservation(r.id, mesaIds, this.approvalMinConsumption())
      : this.doorService.reassignReservationTables(r.id, mesaIds);
    req$.subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.reassigningReservation.set(null);
        this.reservations.update((list) => list.map((item) => (item.id === updated.id ? updated : item)));
        this.notif.mostrar(
          this.reassignMode() === 'APPROVE'
            ? `Reserva ${updated.reservationCode} aprobada (${updated.tableNumber})`
            : `Mesa(s) actualizadas a ${updated.tableNumber}`,
          'exito'
        );
      },
      error: (err) => {
        this.busy.set(false);
        this.showError(err, this.reassignMode() === 'APPROVE' ? 'No se pudo aprobar la reserva' : 'No se pudo reasignar');
      },
    });
  }

  openAddGuest(reservationId: number): void {
    this.addingGuestForId.set(reservationId);
    this.newGuestName.set('');
    this.newGuestDni.set('');
  }

  onNewGuestDniChange(raw: string): void {
    this.newGuestDni.set((raw || '').replace(/\D+/g, '').slice(0, 12));
  }

  submitAddGuest(reservationId: number): void {
    const guestName = this.newGuestName().trim();
    if (!guestName || this.busy()) return;
    const dni = this.newGuestDni().trim();
    if (dni && (dni.length < 8 || dni.length > 12)) {
      this.notif.mostrar('El DNI o CE debe tener entre 8 y 12 dígitos', 'aviso');
      return;
    }
    this.busy.set(true);
    this.doorService.addReservationGuest(reservationId, {
      guestName,
      documentNumber: dni || undefined,
      isHost: false,
    }).subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.addingGuestForId.set(null);
        this.newGuestName.set('');
        this.newGuestDni.set('');
        this.reservations.update((list) => list.map((item) => (item.id === updated.id ? updated : item)));
        this.notif.mostrar('Invitado añadido a la reserva', 'exito');
      },
      error: (err) => {
        this.busy.set(false);
        this.showError(err, 'No se pudo añadir el invitado');
      },
    });
  }

  async openReservationQr(reservation: ReservationResponse): Promise<void> {
    this.qrModalReservation.set({ reservation, qrDataUrl: null });
    try {
      const QRCode = (await import('qrcode')).default;
      const qrDataUrl = await QRCode.toDataURL(reservation.qrToken, { width: 240, margin: 2 });
      this.qrModalReservation.set({ reservation, qrDataUrl });
    } catch {
      this.notif.mostrar('No se pudo generar el código QR', 'aviso');
    }
  }

  openCreateReservationModal(): void {
    const d = new Date(Date.now() + 60 * 60 * 1000);
    d.setMinutes(0, 0, 0);
    const pad = (n: number) => String(n).padStart(2, '0');
    const defaultDt = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:00`;

    this.resContactName.set('');
    this.resContactPhone.set('');
    this.resDateTime.set(defaultDt);
    this.resPartySize.set(2);
    this.resMesaId.set(null);
    this.resZone.set('Salón Principal');
    this.resNotes.set('');
    this.resGuests.set([
      { guestName: '', documentNumber: '', isHost: true },
      { guestName: '', documentNumber: '', isHost: false },
    ]);
    this.showCreateReservationModal.set(true);
    this.loadCreateResTables(defaultDt);
  }

  loadCreateResTables(dateTime: string): void {
    this.loadingCreateResTables.set(true);
    this.doorService.getDoorTableAvailability(dateTime).subscribe({
      next: (res) => {
        this.createResTables.set(res.tables);
        this.loadingCreateResTables.set(false);
      },
      error: () => {
        this.loadingCreateResTables.set(false);
      },
    });
  }

  onCreateResDateTimeChange(val: string): void {
    this.resDateTime.set(val);
    this.resMesaId.set(null);
    if (val) this.loadCreateResTables(val);
  }

  onCreateResPartySizeChange(raw: number): void {
    const count = Math.max(1, Math.min(20, Number(raw) || 1));
    this.resPartySize.set(count);
    if (!this.createResTables().some((t) => t.id === this.resMesaId() && t.capacity >= count)) {
      this.resMesaId.set(null);
    }
    this.resGuests.update((list) => {
      const next = [...list];
      while (next.length < count) {
        next.push({ guestName: '', documentNumber: '', isHost: next.length === 0 });
      }
      return next.slice(0, count);
    });
  }

  syncCreateResHostName(name: string): void {
    const prev = this.resContactName();
    this.resContactName.set(name);
    this.resGuests.update((list) =>
      list.map((g, idx) => (idx === 0 && (!g.guestName || g.guestName === prev) ? { ...g, guestName: name, isHost: true } : g))
    );
  }

  updateCreateResGuest(index: number, field: 'guestName' | 'documentNumber', value: string): void {
    this.resGuests.update((list) =>
      list.map((g, idx) => (idx === index ? { ...g, [field]: value } : g))
    );
  }

  submitDoorReservation(): void {
    if (this.busy()) return;
    const contactName = this.resContactName().trim();
    const contactPhone = this.resContactPhone().trim();
    if (!contactName || !contactPhone) {
      this.notif.mostrar('Completa el nombre y teléfono del titular', 'error');
      return;
    }
    const guests = this.resGuests().map((g, idx) => ({
      guestName: (idx === 0 && !g.guestName.trim() ? contactName : g.guestName).trim(),
      documentNumber: g.documentNumber?.trim() || undefined,
      isHost: idx === 0,
    }));
    if (guests.some((g) => !g.guestName)) {
      this.notif.mostrar('Completa el nombre de cada asistente', 'error');
      return;
    }

    this.busy.set(true);
    this.doorService.createDoorReservation({
      contactName,
      contactPhone,
      reservationDateTime: `${this.resDateTime()}:00`.slice(0, 19),
      partySize: this.resPartySize(),
      mesaId: this.resMesaId(),
      zonePreference: this.resZone(),
      notes: this.resNotes().trim() || undefined,
      guests,
    }).subscribe({
      next: (created) => {
        this.busy.set(false);
        this.showCreateReservationModal.set(false);
        this.notif.mostrar(`Reserva ${created.reservationCode} creada`, 'exito');
        this.refreshAll();
        void this.openReservationQr(created);
      },
      error: (err) => {
        this.busy.set(false);
        this.showError(err, 'No se pudo crear la reserva');
      },
    });
  }

  copyPhone(phone: string): void {
    navigator.clipboard?.writeText(phone).then(
      () => this.notif.mostrar(`Teléfono copiado: ${phone}`, 'exito'),
      () => this.notif.mostrar(`Teléfono: ${phone}`),
    );
  }

  reservationTiming(r: ReservationResponse): { label: string; tone: 'early' | 'ready' | 'late' | 'expired' | 'neutral' } | null {
    if (r.status !== 'CONFIRMED') return null;
    const targetMs = new Date(r.reservationDateTime).getTime();
    if (Number.isNaN(targetMs)) return null;
    const diffMin = Math.round((targetMs - Date.now()) / 60000);
    if (this.door() && this.isSameLocalDate(r.reservationDateTime, 0) && !this.door()?.open) {
      return { label: 'Puerta cerrada', tone: 'early' };
    }
    if (diffMin > 240) return { label: 'Faltan >4h', tone: 'early' };
    if (diffMin > 15) {
      const h = Math.floor(diffMin / 60);
      const m = diffMin % 60;
      return { label: h > 0 ? `En ${h}h ${m}m` : `En ${diffMin} min`, tone: 'neutral' };
    }
    if (diffMin >= 0) return { label: 'Listo para ingreso', tone: 'ready' };
    const lateMin = -diffMin;
    const remaining = (r.graceMinutes || 30) - lateMin;
    if (remaining > 0) return { label: `Retraso ${lateMin}m · quedan ${remaining}m`, tone: 'late' };
    return { label: 'Tolerancia vencida', tone: 'expired' };
  }

  private isSameLocalDate(iso: string, offsetDays: number): boolean {
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return false;
    const date = this.door()?.serviceDate;
    const ref = date ? new Date(date + 'T12:00:00') : new Date();
    ref.setDate(ref.getDate() + offsetDays);
    return d.getFullYear() === ref.getFullYear()
      && d.getMonth() === ref.getMonth()
      && d.getDate() === ref.getDate();
  }

  private isTodayOrFuture(iso: string): boolean {
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return false;
    const startOfToday = new Date();
    startOfToday.setHours(0, 0, 0, 0);
    return d.getTime() >= startOfToday.getTime();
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
      }, this.overrideReason())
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
    this.doorService.findReservationPass(code, this.overrideReason()).pipe(
      switchMap((reservations) => reservations.length > 0
        ? of<ReservationResponse[] | ScanTicketResponse>(reservations)
        : this.doorService.scanTicket(code, this.overrideReason())),
    ).subscribe({
      next: (res) => {
        this.busy.set(false);
        this.scanInput.set('');
        if (Array.isArray(res)) {
          this.focusReservation(res[0]);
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
      setTimeout(() => {
        document.getElementById('door-qr-video')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
        void this.startCameraLoop();
      }, 150);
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
          this.showCreateEventModal.set(false);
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
      themeBadge: this.editThemeBadge().trim() || undefined,
      themeSubtitle: this.editThemeSubtitle().trim() || undefined,
      themeBgColor: this.editThemeBg(),
      themeAccentColor: this.editThemeAccent(),
      themeTextColor: this.editThemeText(),
      coverImageUrl: this.editCoverUrl().trim() || undefined,
    }));
  }

  openEventDesigner(ev: BarEventResponse): void {
    this.managedEventId.set(ev.id);
    this.editingTier.set(null);
    this.editThemeBadge.set(ev.themeBadge || '🎉 Evento Especial');
    this.editThemeSubtitle.set(ev.themeSubtitle || ev.description || '');
    this.editThemeBg.set(ev.themeBgColor || '#121110');
    this.editThemeAccent.set(ev.themeAccentColor || '#e0482d');
    this.editThemeText.set(ev.themeTextColor || '#f5f3ef');
    this.editCoverUrl.set(ev.coverImageUrl || '');
  }

  applyLandingPreset(p: { badge: string; bg: string; accent: string; text: string }): void {
    this.editThemeBadge.set(p.badge);
    this.editThemeBg.set(p.bg);
    this.editThemeAccent.set(p.accent);
    this.editThemeText.set(p.text);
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

  deleteTier(eventId: number, tier: TicketTierView): void {
    this.applyEventChange(this.doorService.deleteTier(eventId, tier.id));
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

  copyReserveLink(): void {
    const url = `${window.location.origin}/reservar`;
    navigator.clipboard?.writeText(url).then(
      () => this.notif.mostrar('Enlace de reservas copiado: ' + url, 'exito'),
      () => this.notif.mostrar('Web pública: ' + url),
    );
  }

  copyEventLink(eventId: number): void {
    const url = `${window.location.origin}/evento/${eventId}`;
    navigator.clipboard?.writeText(url).then(
      () => this.notif.mostrar('Link del evento copiado: ' + url, 'exito'),
      () => this.notif.mostrar('Link del evento: ' + url),
    );
  }

  statusLabel(status: string): string {
    switch (status) {
      case 'EXPIRED': return 'Vencida';
      case 'PENDING_PAYMENT': return 'Pago pendiente';
      case 'PENDING_APPROVAL': return 'Por aprobar';
      case 'CONFIRMED': return 'Confirmada';
      case 'PARTIAL_CHECKIN': return 'Ingreso parcial';
      case 'COMPLETED_CHECKIN': return 'Completa';
      case 'CANCELLED': return 'Cancelada';
      case 'NO_SHOW': return 'No asistió';
      case 'ACTIVE': return 'Activo';
      case 'CLOSED': return 'Cerrado';
      case 'VALID': return 'Válida';
      case 'USED': return 'Usada';
      default: return status;
    }
  }
}

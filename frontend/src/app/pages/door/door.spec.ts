import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { ReservationResponse } from '../../models/reservation-door.model';
import { AuthService } from '../../services/auth.service';
import { CajaService } from '../../services/caja.service';
import { CashRegisterService } from '../../services/cash-register.service';
import { NotificacionService } from '../../services/notificacion.service';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { Door } from './door';

function makeReservation(overrides: Partial<ReservationResponse> = {}): ReservationResponse {
  const nowIso = new Date().toISOString().slice(0, 19);
  return {
    id: 1,
    reservationCode: 'RES-AAA111',
    qrToken: 'qr-1',
    contactName: 'Camila Torres',
    contactPhone: '999888777',
    reservationDateTime: nowIso,
    partySize: 2,
    mesaId: 10,
    tableNumber: 'M1',
    zonePreference: 'Salón Principal',
    notes: null,
    status: 'CONFIRMED',
    graceMinutes: 30,
    checkedInCount: 0,
    createdAt: nowIso,
    guests: [
      { id: 101, guestName: 'Camila Torres', documentNumber: '12345678', isHost: true, checkedIn: false, checkedInAt: null },
      { id: 102, guestName: 'Luis Pérez', documentNumber: null, isHost: false, checkedIn: false, checkedInAt: null },
    ],
    ...overrides,
  };
}

describe('Módulo Puerta - Reservas', () => {
  let page: Door;
  let doorServiceMock: {
    listEvents: ReturnType<typeof vi.fn>;
    searchDoorReservations: ReturnType<typeof vi.fn>;
    listRecentTickets: ReturnType<typeof vi.fn>;
    checkInAllGuests: ReturnType<typeof vi.fn>;
    markReservationNoShow: ReturnType<typeof vi.fn>;
    cancelReservation: ReturnType<typeof vi.fn>;
    createDoorReservation: ReturnType<typeof vi.fn>;
    addReservationGuest: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    doorServiceMock = {
      listEvents: vi.fn().mockReturnValue(of([])),
      searchDoorReservations: vi.fn().mockReturnValue(of([])),
      listRecentTickets: vi.fn().mockReturnValue(of([])),
      checkInAllGuests: vi.fn().mockReturnValue(of(makeReservation({ status: 'COMPLETED_CHECKIN', checkedInCount: 2 }))),
      markReservationNoShow: vi.fn().mockReturnValue(of(makeReservation({ status: 'NO_SHOW' }))),
      cancelReservation: vi.fn().mockReturnValue(of(makeReservation({ status: 'CANCELLED' }))),
      createDoorReservation: vi.fn().mockReturnValue(of(makeReservation())),
      addReservationGuest: vi.fn().mockReturnValue(of(makeReservation())),
    };

    Object.assign(doorServiceMock, {
      doorStatus: () => of({ open: true }),
      paymentQueue: () => of([]),
      findReservationPass: () => of([makeReservation()]),
    });
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        { provide: ReservationDoorService, useValue: doorServiceMock },
        { provide: AuthService, useValue: { esAdmin: () => true } },
        { provide: CajaService, useValue: { hayTurnoAbierto: () => of({ doorShiftOpen: true }) } },
        { provide: CashRegisterService, useValue: { list: () => of([]) } },
        { provide: NotificacionService, useValue: { mostrar: vi.fn() } },
      ],
    });

    page = TestBed.createComponent(Door).componentInstance;
  });

  it('bloquea el ingreso antes de abrir y para pagos en revisión', () => {
    const r = makeReservation();
    const status = { open: false, openingDay: true, openingTime: '21:30', accessFrom: '21:00',
      serviceDate: r.reservationDateTime.slice(0, 10) };
    page.door.set(status);
    expect(page.reservationDateFilter()).toBe('TODAY');
    expect(page.canCheckIn(r)).toBe(false);
    page.door.set({ ...status, open: true });
    expect(page.canCheckIn(r)).toBe(true);
    expect(page.canCheckIn({ ...r, status: 'PENDING_PAYMENT' })).toBe(false);
  });

  it('al leer el QR enfoca la ficha incluso si había otro filtro', () => {
    page.reservationStatusFilter.set('INACTIVE');
    page.scanCode('RES-AAA111');
    expect(page.reservationQuery()).toBe('RES-AAA111');
    expect(page.reservationStatusFilter()).toBe('ACTIVE');
    expect(page.expandedReservationIds().has(1)).toBe(true);
  });

  it('traduce correctamente todos los estados de reserva', () => {
    expect(page.statusLabel('CONFIRMED')).toBe('Confirmada');
    expect(page.statusLabel('PARTIAL_CHECKIN')).toBe('Ingreso parcial');
    expect(page.statusLabel('COMPLETED_CHECKIN')).toBe('Completa');
    expect(page.statusLabel('CANCELLED')).toBe('Cancelada');
    expect(page.statusLabel('NO_SHOW')).toBe('No asistió');
  });

  it('calcula KPIs y filtra reservas por fecha y estado', () => {
    const today = new Date();
    const tomorrow = new Date(today.getTime() + 24 * 60 * 60 * 1000);
    const pad = (n: number) => String(n).padStart(2, '0');
    const fmt = (d: Date) =>
      `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:00:00`;

    const sampleList = [
      makeReservation({ id: 1, reservationDateTime: fmt(today), status: 'CONFIRMED', checkedInCount: 0 }),
      makeReservation({ id: 2, reservationDateTime: fmt(today), status: 'PARTIAL_CHECKIN', checkedInCount: 1 }),
      makeReservation({ id: 3, reservationDateTime: fmt(tomorrow), status: 'CONFIRMED', checkedInCount: 0 }),
      makeReservation({ id: 4, reservationDateTime: fmt(today), status: 'NO_SHOW', checkedInCount: 0 }),
    ];
    doorServiceMock.searchDoorReservations.mockReturnValue(of(sampleList));
    page.reservations.set(sampleList);

    expect(page.reservationKpis().todayCount).toBe(2);
    expect(page.reservationKpis().pendingCount).toBe(0);
    expect(page.reservationKpis().expected).toBe(1);
    expect(page.reservationKpis().inProgressCount).toBe(1);
    expect(page.reservationKpis().guestsCheckedIn).toBe(1);

    page.reservationDateFilter.set('TODAY');
    expect(page.filteredReservations().map((r) => r.id)).toEqual([1, 2]);

    page.setReservationStatusFilter('PARTIAL_CHECKIN');
    expect(page.filteredReservations().map((r) => r.id)).toEqual([2]);

    page.setReservationStatusFilter('INACTIVE');
    expect(doorServiceMock.searchDoorReservations).toHaveBeenCalledWith('', true);
    expect(page.filteredReservations().map((r) => r.id)).toEqual([4]);
  });

  it('calcula el indicador de puntualidad según la tolerancia', () => {
    const plus10 = new Date(Date.now() + 10 * 60000).toISOString();
    const minus10 = new Date(Date.now() - 10 * 60000).toISOString();
    const minus45 = new Date(Date.now() - 45 * 60000).toISOString();

    expect(page.reservationTiming(makeReservation({ reservationDateTime: plus10 }))?.tone).toBe('ready');
    expect(page.reservationTiming(makeReservation({ reservationDateTime: minus10 }))?.tone).toBe('late');
    expect(page.reservationTiming(makeReservation({ reservationDateTime: minus45 }))?.tone).toBe('expired');
  });

  it('permite check-in grupal y confirmación segura de No-Show', () => {
    const r = makeReservation({ id: 7 });
    page.reservations.set([r]);

    page.checkInAllGuests(7);
    expect(doorServiceMock.checkInAllGuests).toHaveBeenCalledWith(7, '');

    page.requestReservationAction(7, 'NO_SHOW');
    page.confirmPendingAction();
    expect(doorServiceMock.markReservationNoShow).toHaveBeenCalledWith(7);
    expect(page.pendingAction()).toBeNull();
  });

  it('casos borde: filtros TOMORROW/UPCOMING, timing null/early/neutral, colapso de completas y validaciones vacías', () => {
    const today = new Date();
    const yesterday = new Date(today.getTime() - 24 * 60 * 60 * 1000);
    const tomorrow = new Date(today.getTime() + 24 * 60 * 60 * 1000);
    const pad = (n: number) => String(n).padStart(2, '0');
    const fmt = (d: Date) =>
      `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:00:00`;

    page.reservations.set([
      makeReservation({ id: 10, reservationDateTime: fmt(yesterday), status: 'CONFIRMED' }),
      makeReservation({ id: 11, reservationDateTime: fmt(today), status: 'CONFIRMED' }),
      makeReservation({ id: 12, reservationDateTime: fmt(tomorrow), status: 'CONFIRMED' }),
    ]);

    page.reservationDateFilter.set('TOMORROW');
    expect(page.filteredReservations().map((r) => r.id)).toEqual([12]);

    page.reservationDateFilter.set('UPCOMING');
    expect(page.filteredReservations().map((r) => r.id)).toEqual([11, 12]);

    // Timing: null si no es CONFIRMED, early si >4h, neutral si 16m-4h
    expect(page.reservationTiming(makeReservation({ status: 'PARTIAL_CHECKIN' }))).toBeNull();
    expect(page.reservationTiming(makeReservation({ reservationDateTime: new Date(Date.now() + 300 * 60000).toISOString() }))?.tone).toBe('early');
    const neutral = page.reservationTiming(makeReservation({ reservationDateTime: new Date(Date.now() + 90 * 60000).toISOString() }));
    expect(neutral?.tone).toBe('neutral');
    expect(neutral?.label).toContain('1h');

    // Colapso de reservas COMPLETED_CHECKIN
    const completed = makeReservation({ id: 99, status: 'COMPLETED_CHECKIN' });
    expect(page.isReservationExpanded(completed)).toBe(false);
    page.toggleReservationExpanded(99);
    expect(page.isReservationExpanded(completed)).toBe(true);
    page.toggleReservationExpanded(99);
    expect(page.isReservationExpanded(completed)).toBe(false);

    // Validaciones vacías no llaman al backend
    page.resContactName.set('   ');
    page.resContactPhone.set('999888777');
    page.submitDoorReservation();
    expect(doorServiceMock.createDoorReservation).not.toHaveBeenCalled();

    page.newGuestName.set('   ');
    page.submitAddGuest(11);
    expect(doorServiceMock.addReservationGuest).not.toHaveBeenCalled();
  });
});

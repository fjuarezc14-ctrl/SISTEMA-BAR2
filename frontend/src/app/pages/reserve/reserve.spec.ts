import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { of, Subject } from 'rxjs';
import { vi } from 'vitest';
import { PublicReservationAvailability, ReservationResponse } from '../../models/reservation-door.model';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { Reserve } from './reserve';

const basePolicy = {
  autoConfirmMaxPartySize: 8,
  maxPartySize: 40,
  defaultGraceMinutes: 30,
  defaultPricingNotice: 'Sin costo',
  dressCodeText: 'Sport elegante',
  entryRulesText: 'DNI físico +18',
  birthdayPerkText: null,
  openDays: ['FRIDAY', 'SATURDAY'],
  openingTime: '21:30',
  arrivalCutoffTime: '23:00',
  noShowPolicyText: 'Si no llegan hasta la hora límite, la mesa será liberada para otro cliente.',
};

describe('Reservas públicas', () => {
  const requests: Subject<PublicReservationAvailability>[] = [];
  let page: Reserve;
  const checkout = vi.fn();
  let creation: Subject<ReservationResponse>;
  const pass: ReservationResponse = {
    id: 42, reservationCode: 'RES-ABC123', qrToken: 'test-qr', contactName: 'Ana',
    contactPhone: '900000001', reservationDateTime: '2027-01-01T21:30:00', partySize: 2,
    mesaId: 1, tableNumber: 'M01', zonePreference: 'Salón', notes: null, status: 'CONFIRMED',
    graceMinutes: 90, checkedInCount: 0, createdAt: '2026-12-11T21:00:00', guests: [],
  };
  afterEach(() => {
    vi.restoreAllMocks();
    vi.useRealTimers();
    sessionStorage.clear();
  });

  function submitBooking() {
    vi.useFakeTimers();
    vi.spyOn(page, 'generateQr').mockResolvedValue();
    page.ngOnInit();
    page.contactName.set('Ana');
    page.contactPhone.set(pass.contactPhone);
    page.completeListLater.set(true);
    page.step.set(3);
    vi.advanceTimersByTime(299000);
    page.submit();
  }

  beforeEach(() => {
    creation = new Subject<ReservationResponse>();
    requests.length = 0;
    TestBed.configureTestingModule({
      providers: [
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({}) } } },
        { provide: ReservationDoorService, useValue: {
          reservationMethods: () => of([{ channel: 'YAPE', number: '900000001' }]),
          checkout,
          createPublicReservation: () => creation,
          getAvailability: () => {
            const result = new Subject<PublicReservationAvailability>();
            requests.push(result);
            return result;
          },
        } },
      ],
    });
    page = TestBed.createComponent(Reserve).componentInstance;
  });

  it('una retención no emite el pase antes de la verificación', () => {
    submitBooking();
    const pending = { ...pass, status: 'PENDING_PAYMENT', checkoutToken: 'ref',
      paymentExpiresAt: new Date(Date.now() + 900000 - 18000000).toISOString().slice(0,-1), checkoutAmount: 250 };
    creation.next(pending);
    expect(page.timeLabel()).toBe('15:00');
    expect(page.generateQr).not.toHaveBeenCalled();
    checkout.mockReturnValue(of({ ...pending, receiptUploadedAt: '2026-01-01', receiptAvailable: true }));
    page.refreshPayment();
    expect(page.seconds()).toBe(0);
    expect(page.generateQr).not.toHaveBeenCalled();
    checkout.mockReturnValue(of({ ...pass, paymentStatus: 'PAID' }));
    page.refreshPayment();
    expect(page.generateQr).toHaveBeenCalledWith(pass.qrToken);
  });

  it('muestra vencimiento del servidor sin fabricar pase', () => {
    submitBooking();
    checkout.mockReturnValue(of({ ...pass, status: 'EXPIRED' }));
    creation.next({ ...pass, status: 'PENDING_PAYMENT', checkoutToken: 'pending', paymentExpiresAt: '2020-01-01T00:00:00' });
    expect(page.createdPass()?.status).toBe('EXPIRED');
    expect(page.generateQr).not.toHaveBeenCalled();
  });

  it('oculta hoy tras el corte y conserva fechas posteriores', () => {
    page.policy.set({ ...basePolicy, openDays: ['MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY'],
      bookingCutoffTime: '00:00' });
    expect(page.availableDates()[0].relativeTag).toBe('Mañana');
  });

  it('mantiene el vencimiento al recargar y borra el borrador', () => {
    vi.useFakeTimers();
    page.ngOnInit();
    expect(page.timeLabel()).toBe('05:00');
    vi.advanceTimersByTime(299000);
    page.ngOnDestroy();
    const reloaded = TestBed.createComponent(Reserve).componentInstance;
    reloaded.ngOnInit();
    reloaded.contactName.set('Ana');
    expect(reloaded.timeLabel()).toBe('00:01');
    vi.advanceTimersByTime(1000);
    expect(reloaded.expired()).toBeTruthy();
    expect(reloaded.contactName()).toBe('');
    reloaded.newReservation();
    expect(reloaded.timeLabel()).toBe('05:00');
  });

  it('espera al servidor y concede cinco minutos independientes para el pase', () => {
    submitBooking();
    vi.advanceTimersByTime(3000);
    expect(page.expired()).toBeNull();
    creation.next(pass);
    expect(page.timeLabel()).toBe('05:00');
    page.passImage.set('data:image/png;base64,abc');
    vi.advanceTimersByTime(300000);
    expect(page.createdPass()).toBeNull();
    expect(page.passImage()).toBeNull();
    expect(page.lookupCode()).toBe(pass.reservationCode);
    expect(page.recoveryUrl()).toBeNull();
    page.policy.set({ ...basePolicy, whatsappContactPhone: '51999888777' });
    expect(page.recoveryUrl()).toMatch(/^https:\/\/wa\.me\/51999888777.*RES-ABC123/);
    expect(page.recoveryUrl()).not.toContain(pass.qrToken);
    expect(JSON.stringify(sessionStorage)).not.toContain(pass.qrToken);
  });

  it('descarga el archivo del pase y detiene el reloj', () => {
    submitBooking();
    creation.next(pass);
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    page.passImage.set('data:image/png;base64,abc');
    page.downloadPass();
    expect((click.mock.instances[0] as HTMLAnchorElement).download).toBe('TaitaDisco-Pase-RES-ABC123.png');
    vi.advanceTimersByTime(301000);
    expect(page.createdPass()).toEqual(pass);
    expect(page.seconds()).toBe(0);
  });

  it('vuelve a la zona con el tiempo y el contacto originales al perder la mesa', () => {
    submitBooking();
    creation.error({status: 409, error: {error: 'TABLE_UNAVAILABLE', message: 'Sin mesas'}});
    expect(page.step()).toBe(1);
    expect(page.contactName()).toBe('Ana');
    expect(page.timeLabel()).toBe('00:01');
    expect(page.errorMsg()).toBe('Sin mesas');
    expect(requests.length).toBe(2);
  });

  it('ignora respuestas antiguas y limpia la mesa si la nueva consulta falla', () => {
    const mesa = { id: 1, tableNumber: 'M1', capacity: 2, available: true };
    page.onDateTimeChange('2026-12-05T20:00');
    page.onDateTimeChange('2026-12-06T20:00');
    requests[1].next({ requestedDateTime: '', dateBlocked: false, blockReason: null, eventNotice: null, policy: basePolicy, zones: [], tables: [] });
    requests[0].next({ requestedDateTime: '', dateBlocked: false, blockReason: null, eventNotice: null, policy: basePolicy, zones: [], tables: [mesa] });
    expect(page.tables()).toEqual([]);
    page.selectedMesaId.set(1);
    page.onDateTimeChange('2026-12-07T20:00');
    requests[2].error(new Error('Sin conexión'));
    expect(page.selectedMesaId()).toBeNull();
    expect(page.availabilityError()).toBe(true);
    expect(page.loadingTables()).toBe(false);
  });

  it('descarta la mesa seleccionada si el grupo ya no cabe y recalcula aprobación', () => {
    page.policy.set(basePolicy);
    page.tables.set([{ id: 1, tableNumber: 'M1', capacity: 2, available: true }]);
    page.selectedMesaId.set(1);
    page.onPartySizeChange(12);
    expect(page.selectedMesaId()).toBeNull();
    expect(page.willRequireApproval()).toBe(true);
  });

  it('permite pegado rápido de lista desde WhatsApp', () => {
    page.contactName.set('Joshua Pérez');
    page.partySize.set(3);
    page.bulkListText.set('Camila Torres\nLuis Gómez');
    page.applyBulkList();
    expect(page.guests().map((g) => g.guestName)).toEqual(['Joshua Pérez', 'Camila Torres', 'Luis Gómez']);
  });

  it('sincroniza el nombre completo y conserva un titular editado explícitamente', () => {
    page.syncHostName('C');
    page.syncHostName('Camila');
    expect(page.guests()[0].guestName).toBe('Camila');
    page.updateGuest(0, 'guestName', 'Lucía');
    page.syncHostName('Camila Rojas');
    expect(page.guests()[0].guestName).toBe('Lucía');
  });

  it('filtra días disponibles según el horario del dueño y aplica hora de apertura al seleccionar día', () => {
    page.policy.set(basePolicy);
    const dates = page.availableDates();
    expect(dates.length).toBeGreaterThan(0);
    expect(dates.every((d) => d.dayName === 'Viernes' || d.dayName === 'Sábado')).toBe(true);

    page.selectDay(dates[0].isoDate);
    expect(page.reservationDateTime()).toBe(`${dates[0].isoDate}T21:30`);
    expect(page.formatTime12h('21:30')).toBe('9:30 PM');
    expect(page.formatTime12h('23:00')).toBe('11:00 PM');
  });

  it('genera contenido válido de calendario .ics para la reserva', () => {
    const ics = page.buildCalendarIcs({
      id: 1,
      reservationCode: 'RES-ABC123',
      qrToken: 'tok-1',
      contactName: 'Camila',
      contactPhone: '999888777',
      reservationDateTime: '2026-12-18T21:30:00',
      arrivalDeadline: '2026-12-18T23:00:00',
      partySize: 4,
      mesaId: null,
      tableNumber: null,
      zonePreference: 'Salón Principal',
      notes: null,
      status: 'CONFIRMED',
      graceMinutes: 90,
      openingTime: '21:30',
      arrivalCutoffTime: '23:00',
      noShowPolicyText: 'Se libera a las 23:00',
      checkedInCount: 0,
      createdAt: '2026-12-11T17:00:00',
      guests: [],
    });
    expect(ics).toContain('BEGIN:VCALENDAR');
    expect(ics).toContain('SUMMARY:Reserva TAITA DISCO (RES-ABC123)');
    expect(ics).toContain('DTSTART:20261218T213000');
    expect(ics).toContain('DTEND:20261218T230000');
  });
});

import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { Subject } from 'rxjs';
import { PublicReservationAvailability } from '../../models/reservation-door.model';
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
  beforeEach(() => {
    requests.length = 0;
    TestBed.configureTestingModule({
      providers: [
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({}) } } },
        { provide: ReservationDoorService, useValue: {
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
    expect(ics).toContain('SUMMARY:Reserva JaranaBar (RES-ABC123)');
    expect(ics).toContain('DTSTART:20261218T213000');
    expect(ics).toContain('DTEND:20261218T230000');
  });
});

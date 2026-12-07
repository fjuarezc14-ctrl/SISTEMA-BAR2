import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { PublicReservationAvailability } from '../../models/reservation-door.model';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { Reserve } from './reserve';

describe('Reservas públicas', () => {
  const requests: Subject<PublicReservationAvailability>[] = [];
  let page: Reserve;
  beforeEach(() => {
    requests.length = 0;
    TestBed.configureTestingModule({
      providers: [{ provide: ReservationDoorService, useValue: {
        getAvailability: () => {
          const result = new Subject<PublicReservationAvailability>();
          requests.push(result);
          return result;
        },
      } }],
    });
    page = TestBed.createComponent(Reserve).componentInstance;
  });

  it('ignora respuestas antiguas y limpia la mesa si la nueva consulta falla', () => {
    const mesa = { id: 1, tableNumber: 'M1', capacity: 2, available: true };
    page.onDateTimeChange('2026-12-05T20:00');
    page.onDateTimeChange('2026-12-06T20:00');
    requests[1].next({ requestedDateTime: '', tables: [] });
    requests[0].next({ requestedDateTime: '', tables: [mesa] });
    expect(page.tables()).toEqual([]);
    page.selectedMesaId.set(1);
    page.onDateTimeChange('2026-12-07T20:00');
    requests[2].error(new Error('Sin conexión'));
    expect(page.selectedMesaId()).toBeNull();
    expect(page.availabilityError()).toBe(true);
    expect(page.loadingTables()).toBe(false);
  });

  it('descarta la mesa seleccionada si el grupo ya no cabe', () => {
    page.tables.set([{ id: 1, tableNumber: 'M1', capacity: 2, available: true }]);
    page.selectedMesaId.set(1);
    page.onPartySizeChange(3);
    expect(page.selectedMesaId()).toBeNull();
  });

  it('sincroniza el nombre completo y conserva un titular editado explícitamente', () => {
    page.syncHostName('C');
    page.syncHostName('Camila');
    expect(page.guests()[0].guestName).toBe('Camila');
    page.updateGuest(0, 'guestName', 'Lucía');
    page.syncHostName('Camila Rojas');
    expect(page.guests()[0].guestName).toBe('Lucía');
  });
});

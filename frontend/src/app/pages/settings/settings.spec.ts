import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { of, Subject } from 'rxjs';
import { vi } from 'vitest';
import { ReservationDoorService } from '../../services/reservation-door.service';
import { Settings } from './settings';

describe('Configuración de reservas', () => {
  const save = vi.fn(() => new Subject());
  let page: Settings;
  beforeEach(() => {
    save.mockClear();
    TestBed.configureTestingModule({providers: [
      provideRouter([]), provideHttpClient(),
      { provide: ReservationDoorService, useValue: { createReservationZone: save, listReservationZones: () => of([]) } },
    ]});
    page = TestBed.createComponent(Settings).componentInstance;
    page.openNewZone();
  });

  it('previsualiza y envía el adelanto de la zona', () => {
    page.patchZoneForm({ name: 'Box', paymentMode: 'DEPOSIT', tablePrice: 500, depositType: 'PERCENT', depositValue: 50 });
    expect(page.checkoutPrice(page.zoneForm())).toBe(250);
    page.saveZone();
    expect(save).toHaveBeenCalledWith(expect.objectContaining({ paymentMode: 'DEPOSIT', tablePrice: 500, depositValue: 50 }));
  });

  it('mantiene la zona gratuita por defecto y valida el tope del adelanto', () => {
    expect(page.zoneForm().paymentMode).toBe('NONE');
    page.patchZoneForm({ name: 'Box', paymentMode: 'DEPOSIT', tablePrice: 30, depositType: 'FIXED', depositValue: 31 });
    page.saveZone();
    expect(save).not.toHaveBeenCalled();
    page.patchZoneForm({ paymentMode: 'FULL' });
    expect(page.checkoutPrice(page.zoneForm())).toBe(30);
  });
});

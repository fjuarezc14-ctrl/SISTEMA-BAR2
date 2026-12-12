import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { By } from '@angular/platform-browser';
import { QrOrdersPanel } from '../../components/qr-orders-panel/qr-orders-panel';
import { AuthService } from '../../services/auth.service';
import { CajaService } from '../../services/caja.service';
import { MesaService } from '../../services/mesa.service';
import { PedidoService } from '../../services/pedido.service';
import { WaiterShiftService } from '../../services/waiter-shift.service';
import { Caja } from './caja';

describe('Caja por rol', () => {
  const physicalShift = {
    estado: 'ABIERTO',
    usuario: { username: 'operador' },
    cashRegister: { code: 'CAJA-01', name: 'Principal', virtualChannel: false },
    fechaApertura: '2026-12-05T09:30:00',
    fondoInicial: 0,
    totalEfectivoSistema: 0,
    totalYapeSistema: 0,
    totalTarjetaSistema: 0,
  };

  it.each([
    { role: 'ADMIN', physicalOpen: false, personalOpen: false, showPhysical: true, canCharge: false },
    { role: 'ADMIN', physicalOpen: false, personalOpen: true, showPhysical: true, canCharge: true },
    { role: 'ADMIN', physicalOpen: true, personalOpen: false, showPhysical: true, canCharge: true },
    { role: 'MESERO', physicalOpen: false, personalOpen: true, showPhysical: false, canCharge: true },
    { role: 'MESERO', physicalOpen: false, personalOpen: false, showPhysical: false, canCharge: false },
    { role: 'CAJERO', physicalOpen: false, personalOpen: false, showPhysical: true, canCharge: false },
    { role: 'CAJERO', physicalOpen: true, personalOpen: false, showPhysical: true, canCharge: true },
  ])('$role con caja física=$physicalOpen y turno personal=$personalOpen',
    ({ role, physicalOpen, personalOpen, showPhysical, canCharge }) => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([]),
          provideHttpClient(),
          provideHttpClientTesting(),
          { provide: AuthService, useValue: {
            esAdmin: () => role === 'ADMIN',
            esCajero: () => role === 'CAJERO',
            esMesero: () => role === 'MESERO',
            sesion: () => ({ username: 'operador' }),
          } },
          { provide: CajaService, useValue: {
            obtenerTurnoActual: () => physicalOpen ? of(physicalShift) : throwError(() => ({ status: 404 })),
            obtenerTurnoActualOpcional: () => of(physicalOpen ? physicalShift : null),
          } },
          { provide: WaiterShiftService, useValue: {
            current: () => of({ shift: personalOpen ? { status: 'OPEN' } : null }),
          } },
          { provide: MesaService, useValue: { listarTodas: () => of([]) } },
          { provide: PedidoService, useValue: {
            listarActivosEnMesas: () => of([]), listarVentasRapidasPendientes: () => of([]),
          } },
        ],
      });
      const fixture = TestBed.createComponent(Caja);
      fixture.detectChanges();
      const page: HTMLElement = fixture.nativeElement;
      expect(!!page.querySelector('.selector-modo-pos')).toBe(canCharge);
      expect(!!page.querySelector('.caja-fisica')).toBe(showPhysical);
      expect(!!page.querySelector('.caja-bloqueada-banner a')).toBe((role === 'MESERO' || role === 'ADMIN') && !canCharge);
      if (showPhysical) {
        expect(page.querySelector('.caja-fisica button')?.textContent).toContain(physicalOpen ? 'Cerrar' : 'Abrir');
      }
      const qr: QrOrdersPanel = fixture.debugElement.query(By.directive(QrOrdersPanel)).componentInstance;
      expect(qr.cashCollectionEnabled()).toBe(canCharge);
    });
});

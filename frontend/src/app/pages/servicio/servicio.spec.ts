import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { Servicio } from './servicio';
import { AuthService } from '../../services/auth.service';
import { MesaService } from '../../services/mesa.service';
import { PedidoService } from '../../services/pedido.service';
import { QrOperationsService } from '../../services/qr-operations.service';
import { WaiterShiftService } from '../../services/waiter-shift.service';

describe('Tablero de servicio', () => {
  it('agrupa rondas, conserva las mesas sin asignar y distingue recogida, entrega y liberación', () => {
    const sesion = { id: 1, tableId: 8, tableNumber: 'Terraza', status: 'ACTIVE',
      assignedWaiterUsername: 'ana', assignedWaiterName: 'Ana', pendingQrOrdersCount: 0 };
    const espera = { ...sesion, id: 2, tableId: 9, status: 'WAITING_WAITER', assignedWaiterUsername: null };
    const item = { id: 10, mesaId: 8, mesaNumero: 'Terraza', waiterUsername: 'ana',
      producto: { nombre: 'Sour' }, cantidad: 1, fechaHoraEnvio: new Date().toISOString(), estadoPreparacion: 'LISTO' };
    const ajeno = { ...item, id: 12, mesaId: 11, mesaNumero: 'Patio', waiterUsername: 'luis' };
    let ronda = [item, { ...item, id: 11 }];
    const recoger = vi.fn(() => { ronda = ronda.map(i => ({ ...i, estadoPreparacion: 'RECOGIDO' })); return of(ronda); });
    const entregar = vi.fn(() => { ronda = []; return of([]); });
    TestBed.configureTestingModule({ providers: [
      provideRouter([]),
      { provide: AuthService, useValue: { esMesero: () => true, esAdmin: () => false, esCajero: () => false,
        sesion: () => ({ username: 'ana' }) } },
      { provide: MesaService, useValue: { listarTodas: () => of([]) } },
      { provide: WaiterShiftService, useValue: { current: () => of({}) } },
      { provide: QrOperationsService, useValue: { listSessions: () => of([sesion, espera]), listPendingOrders: () => of([]) } },
      { provide: PedidoService, useValue: { obtenerColaServicioMesas: () => of([...ronda, ajeno]),
        recogerListosDeMesa: recoger, entregarRecogidosDeMesa: entregar } },
    ] });
    const fixture = TestBed.createComponent(Servicio);
    const view: HTMLElement = fixture.nativeElement;
    function click(label: string) {
      Array.from(view.querySelectorAll('button')).find(b => b.textContent.trim() === label)!.click();
      fixture.detectChanges();
    }
    fixture.detectChanges();
    expect(view.querySelectorAll('.listos article')).toHaveLength(1);
    expect(view.textContent).toContain('Liberar vacía');
    expect(view.textContent).not.toContain('Patio');
    click('Todo el salón');
    expect(view.querySelectorAll('.listos article')).toHaveLength(2);
    expect(view.querySelectorAll('.listos article')[1].querySelector('button')).toBeNull();
    click('Recoger todo');
    expect(recoger).toHaveBeenCalledExactlyOnceWith(8);
    expect(view.querySelectorAll('.entrega li')).toHaveLength(2);
    click('Entregado en mesa');
    expect(entregar).toHaveBeenCalledExactlyOnceWith(8);
    expect(view.querySelector('.entrega')?.textContent).toContain('Liberar mesa');
    fixture.destroy();
  });
});

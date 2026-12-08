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

  it('protege acciones de Columna 4 para mesas ajenas, cuenta sesiones sin pendientes y aplica SLA', () => {
    const hace12Min = new Date(Date.now() - 12 * 60000).toISOString();
    const sesionAjena = {
      id: 3, tableId: 15, tableNumber: 'VIP', status: 'ACTIVE',
      assignedWaiterUsername: 'luis', assignedWaiterName: 'Luis', pendingQrOrdersCount: 0, waitingMinutes: 0,
    };
    const esperaCritica = {
      id: 4, tableId: 16, tableNumber: 'Barra 1', status: 'WAITING_WAITER',
      assignedWaiterUsername: null, assignedWaiterName: null, pendingQrOrdersCount: 0, waitingMinutes: 12,
    };
    const itemAjenoRecogido = {
      id: 20, mesaId: 11, mesaNumero: 'Patio', waiterUsername: 'luis', waiterName: 'Luis',
      producto: { nombre: 'Mojito' }, cantidad: 1, notasPreparacion: 'Sin azúcar',
      fechaHoraEnvio: hace12Min, estadoPreparacion: 'RECOGIDO',
    };
    const itemPropioListo = {
      id: 21, mesaId: 8, mesaNumero: 'Terraza', waiterUsername: 'ana', waiterName: 'Ana',
      producto: { nombre: 'Chilcano' }, cantidad: 2, notasPreparacion: 'Con hielo extra',
      fechaHoraEnvio: hace12Min, estadoPreparacion: 'LISTO',
    };

    TestBed.configureTestingModule({ providers: [
      provideRouter([]),
      { provide: AuthService, useValue: { esMesero: () => true, esAdmin: () => false, esCajero: () => false,
        sesion: () => ({ username: 'ana' }) } },
      { provide: MesaService, useValue: { listarTodas: () => of([]) } },
      { provide: WaiterShiftService, useValue: { current: () => of({}) } },
      { provide: QrOperationsService, useValue: { listSessions: () => of([sesionAjena, esperaCritica]), listPendingOrders: () => of([]) } },
      { provide: PedidoService, useValue: { obtenerColaServicioMesas: () => of([itemAjenoRecogido, itemPropioListo]) } },
    ] });

    const fixture = TestBed.createComponent(Servicio);
    const view: HTMLElement = fixture.nativeElement;
    fixture.detectChanges();

    // SLA crítico (>= 10 min) y notas de preparación visibles
    expect(view.querySelector('.col-cobrar .card-critico')).not.toBeNull();
    expect(view.querySelector('.col-listos .card-critico')).not.toBeNull();
    expect(view.querySelector('.col-listos')?.textContent).toContain('Con hielo extra');

    // En modo "Todo el salón", las tarjetas ajenas en Columna 4 no muestran botones de acción
    Array.from(view.querySelectorAll('button')).find(b => b.textContent.trim() === 'Todo el salón')!.click();
    fixture.detectChanges();
    const entregaCol = view.querySelector('.entrega')!;
    expect(entregaCol.querySelector('.col-badge')?.textContent?.trim()).toBe('2');
    expect(entregaCol.querySelectorAll('button')).toHaveLength(0);
    fixture.destroy();
  });
});

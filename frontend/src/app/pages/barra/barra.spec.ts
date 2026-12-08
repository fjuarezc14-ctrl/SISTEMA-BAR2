import { TestBed } from '@angular/core/testing';
import { of, Subject } from 'rxjs';
import { DetallePedido } from '../../models/detalle-pedido.model';
import { AuthService } from '../../services/auth.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PedidoService } from '../../services/pedido.service';
import { ProductoService } from '../../services/producto.service';
import { Barra } from './barra';

describe('Despacho KDS', () => {
  it('un clic entrega la cerveza, conserva el cóctel y descarta una lectura anterior', () => {
    const producto = { id: 1, nombre: 'Cerveza', precioVenta: 10, stockActual: 4, stockMinimo: 1,
      disponible: true, categoria: { id: 1, nombre: 'Barra', activo: true } };
    const beer: DetallePedido = { id: 1, producto, cantidad: 1, precioUnitario: 10, subtotal: 10,
      requiresPreparation: false, estadoPreparacion: 'PENDIENTE', fechaHoraEnvio: new Date().toISOString() };
    const sour = { ...beer, id: 2, requiresPreparation: true, producto: { ...producto, id: 2, nombre: 'Sour' } };
    const listo = { ...sour, id: 3, mesaId: 4, estadoPreparacion: 'LISTO' };
    const recoger = vi.fn(() => of({ ...listo, estadoPreparacion: 'RECOGIDO' }));
    const pending = new Subject<DetallePedido[]>();
    const entregar = vi.fn(() => of({ ...beer, estadoPreparacion: 'ENTREGADO' }));
    const cola = vi.fn().mockReturnValueOnce(of([beer, sour, listo])).mockReturnValue(pending);
    TestBed.configureTestingModule({ providers: [
      { provide: PedidoService, useValue: { obtenerColaBarraFifo: cola, marcarEntregado: entregar, marcarRecogido: recoger } },
      { provide: ProductoService, useValue: { listarTodos: () => of([]) } },
      { provide: AuthService, useValue: { esAdmin: () => false, esBartender: () => true } },
      { provide: NotificacionService, useValue: { mostrar: vi.fn() } },
    ] });
    const fixture = TestBed.createComponent(Barra);
    fixture.detectChanges();
    fixture.componentInstance.cargarColaBarra(true);
    const buttons: HTMLButtonElement[] = Array.from(fixture.nativeElement.querySelectorAll('.ticket-pie button'));
    expect(buttons[0].textContent).toContain('Despachar');
    expect(buttons[1].textContent).toContain('Iniciar');
    expect(buttons[2].textContent).toContain('Recoger');
    buttons[2].click();
    expect(recoger).toHaveBeenCalledExactlyOnceWith(listo.id);
    buttons[0].click();
    pending.next([beer, sour]);
    expect(entregar).toHaveBeenCalledExactlyOnceWith(beer.id);
    expect(fixture.componentInstance.items().map(item => item.id)).toEqual([sour.id]);
  });
});

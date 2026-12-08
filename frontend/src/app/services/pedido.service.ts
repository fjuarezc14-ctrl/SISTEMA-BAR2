import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { Pedido, CrearPedidoRequest } from '../models/pedido.model';
import { DetallePedido, CambiarEstadoDetalleRequest, AnularItemRequest } from '../models/detalle-pedido.model';

@Injectable({
  providedIn: 'root'
})
export class PedidoService {
  private http = inject(HttpClient);
  private api = `${environment.apiUrl}/v1/pedidos`;

  // 1. Listar todas las comandas registradas
  listarTodos(): Observable<Pedido[]> {
    return this.http.get<Pedido[]>(this.api);
  }

  // 2. Obtener una comanda puntual por ID con su detalle de ítems
  obtenerPorId(id: number): Observable<Pedido> {
    return this.http.get<Pedido>(`${this.api}/${id}`);
  }

  // 3. Obtener comanda activa de una mesa (para visualizarla o sumar más rondas)
  obtenerComandaActivaPorMesa(mesaId: number): Observable<Pedido> {
    return this.http.get<Pedido>(`${this.api}/mesa/${mesaId}/activa`);
  }

  // 4. Cola FIFO en tiempo real para la pantalla KDS de los Bartenders
  obtenerColaBarraFifo(): Observable<DetallePedido[]> {
    return this.http.get<DetallePedido[]>(`${this.api}/barra/fifo`);
  }

  // 4b. Ventas rápidas (sin mesa) pendientes de cobro en Caja
  listarVentasRapidasPendientes(): Observable<Pedido[]> {
    return this.http.get<Pedido[]>(`${this.api}/ventas-rapidas/pendientes`);
  }

  // 4c. Comandas activas de todas las mesas en una sola llamada (salón en vivo)
  listarActivosEnMesas(): Observable<Pedido[]> {
    return this.http.get<Pedido[]>(`${this.api}/mesas/activos`);
  }

  // 4d. Cola de servicio en vivo para el Tablero Kanban de meseros
  obtenerColaServicioMesas(): Observable<DetallePedido[]> {
    return this.http.get<DetallePedido[]>(`${this.api}/servicio/cola`);
  }

  // 5. Registrar comanda (en mesa o venta rápida en barra)
  registrarComanda(req: CrearPedidoRequest): Observable<Pedido> {
    return this.http.post<Pedido>(this.api, req);
  }

  // 6. Cambiar estado de preparación del trago en el KDS (PENDIENTE -> EN_PREPARACION -> LISTO)
  cambiarEstadoPreparacion(detalleId: number, req: CambiarEstadoDetalleRequest): Observable<DetallePedido> {
    return this.http.patch<DetallePedido>(`${this.api}/detalles/${detalleId}/estado`, req);
  }

  // 6a. Recoger un ítem LISTO en barra (LISTO -> RECOGIDO, sale del KDS de barra)
  marcarRecogido(detalleId: number): Observable<DetallePedido> {
    return this.http.patch<DetallePedido>(`${this.api}/detalles/${detalleId}/recoger`, {});
  }

  // 6a-bis. Recoger en bloque todos los ítems LISTO de una mesa
  recogerListosDeMesa(mesaId: number): Observable<DetallePedido[]> {
    return this.http.patch<DetallePedido[]>(`${this.api}/mesa/${mesaId}/recoger-listos`, {});
  }

  // 6b. Despachar un ítem LISTO/RECOGIDO (pasa a ENTREGADO)
  marcarEntregado(detalleId: number): Observable<DetallePedido> {
    return this.http.patch<DetallePedido>(`${this.api}/detalles/${detalleId}/entregar`, {});
  }

  // 6c. Entregar en bloque todos los ítems LISTO/RECOGIDO de una comanda
  entregarTodosListos(pedidoId: number): Observable<Pedido> {
    return this.http.patch<Pedido>(`${this.api}/${pedidoId}/entregar-listos`, {});
  }

  // 6d. Entregar en bloque todos los ítems RECOGIDO de una mesa
  entregarRecogidosDeMesa(mesaId: number): Observable<DetallePedido[]> {
    return this.http.patch<DetallePedido[]>(`${this.api}/mesa/${mesaId}/entregar-recogidos`, {});
  }

  // 7. Anulación de un ítem individual de la comanda (requiere PIN de Administrador)
  anularItem(detalleId: number, req: AnularItemRequest): Observable<void> {
    return this.http.post<void>(`${this.api}/detalles/${detalleId}/anular`, req);
  }

  // 8. Cancelación completa de la comanda y liberación de mesa (requiere PIN de Administrador)
  cancelarComandaCompleta(id: number, req: AnularItemRequest): Observable<void> {
    return this.http.post<void>(`${this.api}/${id}/cancelar`, req);
  }
}

import { Component, computed, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { PanelLateral } from '../../components/panel-lateral/panel-lateral';
import { extraerErrorApi } from '../../models/api-error';
import { DetallePedido } from '../../models/detalle-pedido.model';
import { Producto } from '../../models/producto.model';
import { AuthService } from '../../services/auth.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PedidoService } from '../../services/pedido.service';
import { ProductoService } from '../../services/producto.service';
import { BusinessProfileService } from '../../services/business-profile.service';

type FiltroEstacion = 'TODAS' | 'BARRA' | 'COCINA';

@Component({
  selector: 'app-barra',
  imports: [CommonModule, FormsModule, PanelLateral],
  templateUrl: './barra.html',
  styleUrl: './barra.css',
})
export class Barra implements OnInit, OnDestroy {
  private pedidoService = inject(PedidoService);
  private productoService = inject(ProductoService);
  protected businessProfile = inject(BusinessProfileService);
  private notif = inject(NotificacionService);
  protected auth = inject(AuthService);

  // Lista de ítems en cola FIFO (pendientes, en preparación y listos sin entregar)
  items = signal<DetallePedido[]>([]);
  cargando = signal<boolean>(false);
  filtro = signal<string>('TODOS');
  estacionFiltro = signal<FiltroEstacion>('TODAS');
  horaActual = signal<number>(Date.now());

  // Ítems con una petición en curso (evita doble toque)
  procesandoIds = signal<Set<number>>(new Set());

  // Disponibilidad de la carta ("Agotado en barra") en panel lateral: los tickets siguen a la vista
  panelDisponibilidad = signal<boolean>(false);
  productos = signal<Producto[]>([]);
  busquedaDisp = signal<string>('');
  soloAgotados = signal<boolean>(false);
  cambiandoDisp = signal<Set<number>>(new Set());

  totalAgotados = computed(() => this.productos().filter((p) => !p.disponible).length);

  // Productos de la estación elegida en el KDS; los agotados primero para reactivarlos rápido
  productosPanel = computed(() => {
    const e = this.estacionFiltro();
    const q = this.busquedaDisp().trim().toLowerCase();
    return this.productos()
      .filter((p) => e === 'TODAS' || (p.categoria?.estacion === 'COCINA' ? 'COCINA' : 'BARRA') === e)
      .filter((p) => !this.soloAgotados() || !p.disponible)
      .filter((p) => !q || p.nombre.toLowerCase().includes(q) || (p.categoria?.nombre ?? '').toLowerCase().includes(q))
      .sort((a, b) => Number(a.disponible) - Number(b.disponible) || a.nombre.localeCompare(b.nombre));
  });

  private lecturaCola?: Subscription;
  private intervaloActualizacion: ReturnType<typeof setInterval> | null = null;
  private intervaloHora: ReturnType<typeof setInterval> | null = null;

  // Solo Bartender y Admin pueden operar el KDS (el backend responde 403 al resto)
  puedeOperar = computed(() => this.auth.esAdmin() || this.auth.esBartender());

  // Estación de cada ítem (los tickets antiguos sin estación se tratan como BARRA)
  estacionDe(item: DetallePedido): 'BARRA' | 'COCINA' {
    return item.estacion === 'COCINA' ? 'COCINA' : 'BARRA';
  }

  // Ítems de la estación seleccionada: las métricas y filtros se calculan sobre esta lista
  itemsEstacion = computed(() => {
    const e = this.estacionFiltro();
    if (e === 'TODAS') return this.items();
    return this.items().filter((i) => this.estacionDe(i) === e);
  });

  totalBarra = computed(() => this.items().filter((i) => this.estacionDe(i) === 'BARRA').length);
  totalCocina = computed(() => this.items().filter((i) => this.estacionDe(i) === 'COCINA').length);

  // Cómputos de métricas (sobre la estación elegida)
  totalCola = computed(() => this.itemsEstacion().length);
  pendientes = computed(() => this.itemsEstacion().filter((i) => i.estadoPreparacion === 'PENDIENTE').length);
  enPreparacion = computed(() => this.itemsEstacion().filter((i) => i.estadoPreparacion === 'EN_PREPARACION').length);
  listos = computed(() => this.itemsEstacion().filter((i) => i.estadoPreparacion === 'LISTO').length);

  // Subtítulo en vivo: tamaño de la cola y espera del ticket más antiguo aún sin preparar
  resumenCola = computed(() => {
    const cola = this.itemsEstacion();
    if (cola.length === 0) return 'Sin pedidos en cola';
    const enEspera = cola.filter((i) => i.estadoPreparacion !== 'LISTO');
    if (enEspera.length === 0) {
      return `${cola.length} ${cola.length === 1 ? 'listo' : 'listos'} para recoger`;
    }
    const maxMin = Math.max(...enEspera.map((i) => this.calcularMinutosEspera(i.fechaHoraEnvio)));
    return `${cola.length} en cola · el más antiguo espera ${maxMin} min`;
  });

  // Ítems filtrados por estado dentro de la estación
  itemsFiltrados = computed(() => {
    const f = this.filtro();
    if (f === 'TODOS') return this.itemsEstacion();
    return this.itemsEstacion().filter((i) => i.estadoPreparacion === f);
  });

  ngOnInit(): void {
    this.businessProfile.ensureLoaded();
    this.cargarColaBarra();
    // La carta se carga desde el inicio para mostrar cuántos productos hay agotados en el botón
    if (this.puedeOperar()) this.cargarProductos();

    // Polling cada 10 s solo con la pestaña visible (no gasta red ni batería en segundo plano)
    this.intervaloActualizacion = setInterval(() => {
      if (!document.hidden) this.cargarColaBarra(true);
    }, 10000);

    // Actualizador de minutos transcurridos cada 30 segundos
    this.intervaloHora = setInterval(() => {
      this.horaActual.set(Date.now());
    }, 30000);
  }

  ngOnDestroy(): void {
    this.lecturaCola?.unsubscribe();
    if (this.intervaloActualizacion) clearInterval(this.intervaloActualizacion);
    if (this.intervaloHora) clearInterval(this.intervaloHora);
  }

  // Etiqueta de origen del ticket: mesa o mostrador (con referencia del cliente si la hay)
  destino(item: DetallePedido): string {
    if (item.mesaNumero) return `🪑 ${item.mesaNumero}`;
    if (item.referenciaCliente) return `⚡ Mostrador · ${item.referenciaCliente}`;
    return item.pedidoId ? `⚡ Mostrador #${item.pedidoId}` : '⚡ Mostrador';
  }

  // Venta directa ya cobrada en caja: solo falta prepararla y entregarla
  esPagado(item: DetallePedido): boolean {
    return item.pedidoEstado === 'PAGADO';
  }

  // Cargar cola FIFO de barra
  cargarColaBarra(silencioso: boolean = false): void {
    if (this.procesandoIds().size > 0 || (silencioso && this.lecturaCola && !this.lecturaCola.closed)) return;
    this.lecturaCola?.unsubscribe();
    if (!silencioso) this.cargando.set(true);
    this.lecturaCola = this.pedidoService.obtenerColaBarraFifo().subscribe({
      next: (data) => {
        this.items.set(data);
        if (!silencioso) this.cargando.set(false);
      },
      error: () => {
        if (!silencioso) {
          this.cargando.set(false);
          this.notif.mostrar('Error al sincronizar la cola KDS de barra.');
        }
      },
    });
  }

  isDirectDispatch(item: DetallePedido): boolean {
    return (item.requiresPreparation ?? item.producto.requiresPreparation) === false;
  }

  // Los productos de despacho directo se marcan listos desde la cola de pendientes.
  avanzarEstado(item: DetallePedido): void {
    if (this.procesandoIds().has(item.id)) return;

    let siguiente: string;
    if (item.estadoPreparacion === 'PENDIENTE' || item.estadoPreparacion === 'EN_PREPARACION') {
      siguiente = 'LISTO';
    } else return; // LISTO se despacha con entregar(); nunca retrocede por un toque

    this.marcarProcesando(item.id, true);
    this.pedidoService.cambiarEstadoPreparacion(item.id, { estadoPreparacion: siguiente }).subscribe({
      next: (actualizado) => {
        this.marcarProcesando(item.id, false);
        this.items.update((lista) =>
          lista.map((i) => (i.id === actualizado.id ? { ...i, ...actualizado } : i))
        );
        const mensaje =
          siguiente === 'LISTO'
            ? `✓ ${item.producto.nombre} marcado como LISTO para despacho.`
            : `▶ ${item.producto.nombre} en preparación.`;
        this.notif.mostrar(mensaje);
      },
      error: (e) => {
        this.marcarProcesando(item.id, false);
        const msg = extraerErrorApi(e, 'Error al cambiar estado.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Despacho final LISTO -> ENTREGADO: el ticket sale de la cola activa
  entregar(item: DetallePedido): void {
    const directoPendiente = this.isDirectDispatch(item) && item.estadoPreparacion === 'PENDIENTE';
    if (this.procesandoIds().has(item.id) || (!directoPendiente && item.estadoPreparacion !== 'LISTO')) return;
    this.marcarProcesando(item.id, true);
    const despacho = item.mesaId != null
      ? this.pedidoService.marcarRecogido(item.id)
      : this.pedidoService.marcarEntregado(item.id);
    despacho.subscribe({
      next: () => {
        this.marcarProcesando(item.id, false);
        this.items.update((lista) => lista.filter((i) => i.id !== item.id));
        this.notif.mostrar(`✓ ${item.producto.nombre} ${item.mesaId != null ? 'recogido para la mesa' : 'entregado en mostrador'}.`);
      },
      error: (e) => {
        this.marcarProcesando(item.id, false);
        const msg = extraerErrorApi(e, 'No se pudo registrar la entrega.');
        if (msg) this.notif.mostrar(msg);
        this.cargarColaBarra(true);
      },
    });
  }

  private marcarProcesando(id: number, activo: boolean): void {
    if (activo) {
      this.lecturaCola?.unsubscribe();
      this.cargando.set(false);
    }
    this.procesandoIds.update((set) => {
      const copia = new Set(set);
      if (activo) copia.add(id);
      else copia.delete(id);
      return copia;
    });
  }

  // Panel de disponibilidad: se abre refrescando la carta
  abrirPanelDisponibilidad(): void {
    this.panelDisponibilidad.set(true);
    this.cargarProductos();
  }

  cerrarPanelDisponibilidad(): void {
    this.panelDisponibilidad.set(false);
    this.busquedaDisp.set('');
    this.soloAgotados.set(false);
  }

  cargarProductos(): void {
    const conCocina = !!this.businessProfile.profile().kitchenEnabled;
    this.productoService.listarTodos().subscribe({
      next: (p) => this.productos.set(
        p.filter((item) => !item.soloInsumo && (conCocina || (item.categoria?.estacion ?? 'BARRA').toUpperCase() !== 'COCINA')),
      ),
      error: (e) => {
        const mensaje = extraerErrorApi(e, 'No se pudo consultar la disponibilidad de la carta.');
        if (mensaje) this.notif.mostrar(mensaje);
      },
    });
  }

  alternarDisponibilidad(p: Producto): void {
    if (this.cambiandoDisp().has(p.id)) return;
    this.cambiandoDisp.update((s) => new Set(s).add(p.id));
    const liberar = () =>
      this.cambiandoDisp.update((s) => {
        const n = new Set(s);
        n.delete(p.id);
        return n;
      });
    this.productoService.cambiarDisponibilidad(p.id, !p.disponible).subscribe({
      next: (actualizado) => {
        liberar();
        this.productos.update((lista) => lista.map((x) => (x.id === actualizado.id ? actualizado : x)));
        this.notif.mostrar(
          actualizado.disponible
            ? `${actualizado.nombre} vuelve a estar disponible.`
            : `${actualizado.nombre} marcado como AGOTADO en barra.`
        );
      },
      error: (e) => {
        liberar();
        const msg = extraerErrorApi(e, 'No se pudo cambiar la disponibilidad.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Calcular minutos transcurridos desde que se envió
  calcularMinutosEspera(fechaIso: string): number {
    if (!fechaIso) return 0;
    const tiempoEnvio = new Date(fechaIso).getTime();
    const diffMs = this.horaActual() - tiempoEnvio;
    return Math.max(0, Math.floor(diffMs / 60000));
  }

  // Alerta de retardo si supera 10 minutos (solo mientras el ítem no está listo)
  esRetardoCritico(fechaIso: string): boolean {
    return this.calcularMinutosEspera(fechaIso) >= 10;
  }
}

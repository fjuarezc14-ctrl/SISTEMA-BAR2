import { EditableNumber } from '../../directives/editable-number';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { ConfirmacionPin, ModalPinAdmin } from '../../components/modal-pin-admin/modal-pin-admin';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { extraerErrorApi } from '../../models/api-error';
import { Categoria } from '../../models/categoria.model';
import { DetallePedido, ItemPedidoRequest } from '../../models/detalle-pedido.model';
import { Mesa } from '../../models/mesa.model';
import { CrearPedidoRequest, Pedido } from '../../models/pedido.model';
import { Producto } from '../../models/producto.model';
import { AuthService } from '../../services/auth.service';
import { CategoriaService } from '../../services/categoria.service';
import { CajaService } from '../../services/caja.service';
import { BusinessProfileService } from '../../services/business-profile.service';
import { MesaService } from '../../services/mesa.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PedidoService } from '../../services/pedido.service';
import { ProductoService } from '../../services/producto.service';

interface ItemCarrito {
  producto: Producto;
  cantidad: number;
  notas: string;
}

@Component({
  selector: 'app-comandas',
  imports: [EditableNumber, CommonModule, FormsModule, RouterLink, ModalPinAdmin],
  templateUrl: './comandas.html',
  styleUrl: './comandas.css',
})
export class Comandas implements OnInit {
  private route = inject(ActivatedRoute);
  private router = inject(Router);
  private mesaService = inject(MesaService);
  private categoriaService = inject(CategoriaService);
  private cajaService = inject(CajaService);
  protected businessProfile = inject(BusinessProfileService);

  cajaAbierta = signal<boolean>(true);
  private productoService = inject(ProductoService);
  private pedidoService = inject(PedidoService);
  private notif = inject(NotificacionService);
  protected auth = inject(AuthService);

  // Catálogos
  mesas = signal<Mesa[]>([]);
  categorias = signal<Categoria[]>([]);
  productos = signal<Producto[]>([]);

  // Selección activa
  mesaSeleccionadaId = signal<number | null>(null);
  // Pedido sin mesa solo con activación explícita (evita "ventas rápidas" por accidente)
  modoSinMesa = signal<boolean>(false);
  referenciaCliente = signal<string>('');
  categoriaSeleccionadaId = signal<number | null>(null);
  busqueda = signal<string>('');
  comensales = signal<number>(2);

  // Carrito de comanda en preparación
  carrito = signal<ItemCarrito[]>([]);
  enviando = signal<boolean>(false);
  cargando = signal<boolean>(false);

  // Comanda activa preexistente en la mesa (si hay)
  comandaActivaMesa = signal<Pedido | null>(null);

  // Modal de anulación (ítem o comanda completa) con PIN de Administrador
  anulacion = signal<{ tipo: 'ITEM' | 'COMANDA'; id: number; nombre: string } | null>(null);
  anulando = signal<boolean>(false);

  // Ítems con entrega en curso
  entregandoIds = signal<Set<number>>(new Set());

  // El backend solo permite despachar a Mesero, Bartender y Admin (el cajero vería 403)
  puedeEntregar = computed(() => this.auth.esAdmin() || this.auth.esMesero());

  // Cómputo: Mesa seleccionada
  mesaActual = computed(() => {
    const id = this.mesaSeleccionadaId();
    if (!id) return null;
    return this.mesas().find((m) => m.id === id) || null;
  });

  // Cómputo: Productos filtrados por categoría y búsqueda
  productosFiltrados = computed(() => {
    let prods = this.productos();
    if (!this.businessProfile.profile().kitchenEnabled) {
      prods = prods.filter((p) => (p.categoria?.estacion ?? 'BARRA').toUpperCase() !== 'COCINA');
    }
    const catId = this.categoriaSeleccionadaId();
    const q = this.busqueda().trim().toLowerCase();

    if (catId) {
      prods = prods.filter((p) => p.categoria?.id === catId);
    }
    if (q) {
      prods = prods.filter((p) => p.nombre.toLowerCase().includes(q));
    }
    return [...prods].sort((a, b) => a.nombre.localeCompare(b.nombre, 'es'));
  });

  // Cómputos del carrito
  totalItems = computed(() => this.carrito().reduce((acc, item) => acc + item.cantidad, 0));
  totalMonto = computed(() =>
    this.carrito().reduce((acc, item) => acc + item.cantidad * item.producto.precioVenta, 0)
  );

  /** En celular y tablet el ticket queda debajo del catálogo: desplaza directo hasta él. */
  irAlTicket(): void {
    document.getElementById('ticket-comanda')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  ngOnInit(): void {
    this.cargarCatalogos();
    this.businessProfile.ensureLoaded();
    this.cajaService.hayTurnoAbierto().subscribe({
      next: (res) => this.cajaAbierta.set(!!res?.anyShiftOpen),
      error: () => {},
    });

    // Si viene mesaId en queryParams, seleccionarla directamente
    this.route.queryParamMap.subscribe((params) => {
      const mesaIdParam = params.get('mesaId');
      if (mesaIdParam) {
        const id = parseInt(mesaIdParam, 10);
        this.modoSinMesa.set(false);
        this.seleccionarMesa(id);
      }
    });
  }

  // Carga inicial de datos
  cargarCatalogos(): void {
    this.cargando.set(true);
    this.mesaService.listarTodas().subscribe((m) => {
      const pendiente = this.mesaSeleccionadaId();
      this.mesas.set(m);
      if (pendiente != null) {
        this.mesaSeleccionadaId.set(null);
        queueMicrotask(() => this.mesaSeleccionadaId.set(pendiente));
      }
    });
    this.categoriaService.listarActivas().subscribe((c) => {
      const conCocina = !!this.businessProfile.profile().kitchenEnabled;
      this.categorias.set(conCocina ? c : c.filter((cat) => (cat.estacion ?? 'BARRA').toUpperCase() !== 'COCINA'));
    });
    this.productoService.listarDisponibles().subscribe({
      next: (p: Producto[]) => {
        this.productos.set(p);
        this.cargando.set(false);
      },
      error: () => this.cargando.set(false),
    });
  }

  // Cambiar mesa activa y verificar si ya tiene pedido en curso
  seleccionarMesa(id: number | null): void {
    this.mesaSeleccionadaId.set(id);
    this.comandaActivaMesa.set(null);

    if (id) {
      this.pedidoService.obtenerComandaActivaPorMesa(id).subscribe({
        next: (pedido) => this.comandaActivaMesa.set(pedido),
        error: () => this.comandaActivaMesa.set(null),
      });
    }
  }

  // Alterna entre pedido en mesa y pedido en barra sin mesa (requiere referencia del cliente)
  alternarModoSinMesa(): void {
    if (this.auth.esAdmin() || this.auth.esCajero()) {
      this.router.navigate(['/caja'], { queryParams: { modo: 'mostrador' } });
      return;
    }
    const activar = !this.modoSinMesa();
    this.modoSinMesa.set(activar);
    if (activar) {
      this.seleccionarMesa(null);
    } else {
      this.referenciaCliente.set('');
    }
  }

  // Agregar trago al carrito
  agregarProducto(producto: Producto): void {
    const enCarrito = this.carrito().find((i) => i.producto.id === producto.id)?.cantidad ?? 0;
    if (enCarrito + 1 > producto.stockActual) {
      this.notif.mostrar(`Stock insuficiente de ${producto.nombre} (disponible: ${producto.stockActual}).`);
      return;
    }
    this.carrito.update((items) => {
      const index = items.findIndex((i) => i.producto.id === producto.id);
      if (index >= 0) {
        const copia = [...items];
        copia[index] = { ...copia[index], cantidad: copia[index].cantidad + 1 };
        return copia;
      } else {
        return [...items, { producto, cantidad: 1, notas: '' }];
      }
    });
  }

  // Modificar cantidad (+1 o -1)
  modificarCantidad(productoId: number, delta: number): void {
    if (delta > 0) {
      const prod = this.productos().find((p) => p.id === productoId);
      const actual = this.carrito().find((i) => i.producto.id === productoId)?.cantidad ?? 0;
      if (prod && actual + delta > prod.stockActual) {
        this.notif.mostrar(`Stock insuficiente de ${prod.nombre} (disponible: ${prod.stockActual}).`);
        return;
      }
    }
    this.carrito.update((items) => {
      return items
        .map((i) => {
          if (i.producto.id === productoId) {
            const nuevaCantidad = i.cantidad + delta;
            return nuevaCantidad > 0 ? { ...i, cantidad: nuevaCantidad } : null;
          }
          return i;
        })
        .filter((i): i is ItemCarrito => i !== null);
    });
  }

  // Eliminar producto del carrito
  eliminarItem(productoId: number): void {
    this.carrito.update((items) => items.filter((i) => i.producto.id !== productoId));
  }

  // Limpiar todo el carrito
  limpiarCarrito(): void {
    this.carrito.set([]);
  }

  // Enviar comanda a barra/cocina
  enviarComanda(): void {
    if (this.enviando()) return;
    if (!this.cajaAbierta()) {
      this.notif.mostrar('La caja está cerrada. Pide al cajero abrir turno antes de enviar pedidos.', 'error');
      return;
    }
    if (this.carrito().length === 0) {
      this.notif.mostrar('Añade al menos un producto a la comanda.');
      return;
    }
    this.enviando.set(true);

    const itemsReq: ItemPedidoRequest[] = this.carrito().map((item) => ({
      productoId: item.producto.id,
      cantidad: item.cantidad,
      notasPreparacion: item.notas.trim() ? item.notas.trim() : undefined,
    }));

    const sinMesa = this.modoSinMesa() || !this.mesaSeleccionadaId();
    const refAuto = this.referenciaCliente().trim() || `Mozo: ${this.auth.sesion()?.username ?? 'Salón'}`;
    const req: CrearPedidoRequest = {
      mesaId: sinMesa ? null : this.mesaSeleccionadaId(),
      tipoPedido: sinMesa ? 'VENTA_RAPIDA' : 'MESA',
      numeroComensales: Math.max(1, Number(this.comensales()) || 1),
      referenciaCliente: sinMesa ? refAuto : undefined,
      items: itemsReq,
    };

    this.pedidoService.registrarComanda(req).subscribe({
      next: (pedidoCreado) => {
        this.enviando.set(false);
        this.limpiarCarrito();
        const mesa = this.mesaActual();
        const destinoTexto = sinMesa ? `Barra · ${req.referenciaCliente}` : mesa ? mesa.numeroMesa : 'Mesa';
        this.notif.mostrar(`🚀 Comanda #${pedidoCreado.id} enviada a Barra/Cocina con éxito (${destinoTexto}).`);
        this.seleccionarMesa(null);
        this.referenciaCliente.set('');

        // Refrescar stock de la carta y estado de las mesas
        this.productoService.listarDisponibles().subscribe((p) => this.productos.set(p));
        this.mesaService.listarTodas().subscribe((m) => {
      const pendiente = this.mesaSeleccionadaId();
      this.mesas.set(m);
      if (pendiente != null) {
        this.mesaSeleccionadaId.set(null);
        queueMicrotask(() => this.mesaSeleccionadaId.set(pendiente));
      }
    });

        // Recargar estado de mesa
        if (this.mesaSeleccionadaId()) {
          this.seleccionarMesa(this.mesaSeleccionadaId());
        }
      },
      error: (e) => {
        this.enviando.set(false);
        const msg = extraerErrorApi(e, 'Error al enviar la comanda a barra.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Actualiza las notas de un ítem del carrito sin mutar el estado del signal
  actualizarNotas(productoId: number, notas: string): void {
    this.carrito.update((items) =>
      items.map((i) => (i.producto.id === productoId ? { ...i, notas } : i))
    );
  }

  // Abre el modal de anulación (requiere PIN de Administrador)
  abrirAnulacion(tipo: 'ITEM' | 'COMANDA', id: number, nombre: string): void {
    this.anulacion.set({ tipo, id, nombre });
  }

  // El modal ya validó motivo y PIN (4 dígitos) antes de emitir
  confirmarAnulacion(req: ConfirmacionPin): void {
    const a = this.anulacion();
    if (!a || this.anulando()) return;
    this.anulando.set(true);
    const peticion =
      a.tipo === 'ITEM'
        ? this.pedidoService.anularItem(a.id, req)
        : this.pedidoService.cancelarComandaCompleta(a.id, req);

    peticion.subscribe({
      next: () => {
        this.anulando.set(false);
        this.anulacion.set(null);
        this.notif.mostrar(a.tipo === 'ITEM' ? `Ítem ${a.nombre} anulado.` : 'Comanda cancelada.');
        this.productoService.listarDisponibles().subscribe((p) => this.productos.set(p));
        this.mesaService.listarTodas().subscribe((m) => {
      const pendiente = this.mesaSeleccionadaId();
      this.mesas.set(m);
      if (pendiente != null) {
        this.mesaSeleccionadaId.set(null);
        queueMicrotask(() => this.mesaSeleccionadaId.set(pendiente));
      }
    });
        this.seleccionarMesa(this.mesaSeleccionadaId());
      },
      error: (e) => {
        this.anulando.set(false);
        const msg = extraerErrorApi(e, 'No se pudo completar la anulación.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Despachar desde la comanda un ítem ya LISTO
  entregarItem(d: DetallePedido): void {
    if (this.entregandoIds().has(d.id)) return;
    this.entregandoIds.update((s) => new Set(s).add(d.id));
    const fin = () =>
      this.entregandoIds.update((s) => {
        const c = new Set(s);
        c.delete(d.id);
        return c;
      });
    this.pedidoService.marcarEntregado(d.id).subscribe({
      next: () => {
        fin();
        this.notif.mostrar(`✓ ${d.producto.nombre} entregado.`);
        this.seleccionarMesa(this.mesaSeleccionadaId());
      },
      error: (e) => {
        fin();
        const msg = extraerErrorApi(e, 'No se pudo registrar la entrega.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  etiquetaEstado(estado: string): string {
    switch (estado) {
      case 'PENDIENTE': return 'Pendiente';
      case 'EN_PREPARACION': return 'En preparación';
      case 'LISTO': return 'Listo';
      case 'ENTREGADO': return 'Entregado';
      default: return estado;
    }
  }
}
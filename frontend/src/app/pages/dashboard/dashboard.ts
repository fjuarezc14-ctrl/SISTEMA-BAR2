import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { catchError, forkJoin, of } from 'rxjs';
import { DetallePedido } from '../../models/detalle-pedido.model';
import { Mesa } from '../../models/mesa.model';
import { Producto } from '../../models/producto.model';
import { TurnoCaja } from '../../models/turno-caja.model';
import { Venta } from '../../models/venta.model';
import { AuthService } from '../../services/auth.service';
import { CajaService } from '../../services/caja.service';
import { MesaService } from '../../services/mesa.service';
import { PedidoService } from '../../services/pedido.service';
import { ProductoService } from '../../services/producto.service';
import { VentaService } from '../../services/venta.service';

@Component({
  selector: 'app-dashboard',
  imports: [CommonModule, RouterLink],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.css',
})
export class Dashboard implements OnInit {
  protected auth = inject(AuthService);
  private ventaService = inject(VentaService);
  private mesaService = inject(MesaService);
  private productoService = inject(ProductoService);
  private pedidoService = inject(PedidoService);
  private cajaService = inject(CajaService);
  private router = inject(Router);

  // Estados de datos
  cargando = signal<boolean>(true);
  todasLasVentas = signal<Venta[]>([]);
  mesas = signal<Mesa[]>([]);
  productos = signal<Producto[]>([]);
  stockBajo = signal<Producto[]>([]);
  colaBarra = signal<DetallePedido[]>([]);
  turno = signal<TurnoCaja | null>(null);

  // Permisos por rol para los accesos directos
  puedeCaja = computed(() => this.auth.esAdmin() || this.auth.esCajero());
  puedeBarra = computed(() => this.auth.esAdmin() || this.auth.esBartender());
  // Cifras de dinero del turno solo para el Administrador (el cajero hace arqueo ciego)
  verFinanzas = computed(() => this.auth.esAdmin());

  // Ventas del turno actual (excluye anuladas y ventas de otras cajas/turnos)
  ventas = computed(() => {
    const t = this.turno();
    if (!t) return [] as Venta[];
    return this.todasLasVentas().filter(
      (v) =>
        v.estado !== 'ANULADA' &&
        (v.cashShiftId != null ? v.cashShiftId === t.id : (v.fechaHoraEmision ?? '') >= t.fechaApertura)
    );
  });

  // Cómputos ejecutivos
  totalVentasMonto = computed(() =>
    this.ventas().reduce((acc, v) => acc + (v.totalVenta || 0), 0)
  );

  totalTickets = computed(() => this.ventas().length);

  ticketPromedio = computed(() => {
    const cant = this.totalTickets();
    return cant > 0 ? this.totalVentasMonto() / cant : 0;
  });

  totalMesas = computed(() => this.mesas().length);
  mesasLibres = computed(() => this.mesas().filter((m) => m.estado === 'LIBRE').length);
  mesasOcupadas = computed(() => this.mesas().filter((m) => m.estado === 'OCUPADA').length);
  mesasPidiendoCuenta = computed(() => this.mesas().filter((m) => m.estado === 'PIDIENDO_CUENTA').length);

  porcentajeOcupacion = computed(() => {
    const tot = this.totalMesas();
    if (tot === 0) return 0;
    const ocupadas = this.mesasOcupadas() + this.mesasPidiendoCuenta();
    return Math.round((ocupadas / tot) * 100);
  });

  pedidosPendientesBarra = computed(() =>
    this.colaBarra().filter((d) => d.estadoPreparacion === 'PENDIENTE').length
  );

  pedidosEnPreparacion = computed(() =>
    this.colaBarra().filter((d) => d.estadoPreparacion === 'EN_PREPARACION').length
  );

  pedidosListos = computed(() =>
    this.colaBarra().filter((d) => d.estadoPreparacion === 'LISTO').length
  );

  // Distribución de Métodos de Pago (solo ventas del turno)
  totalesPorMetodo = computed(() => {
    let efectivo = 0;
    let yape = 0;
    let tarjeta = 0;

    for (const v of this.ventas()) {
      if (v.pagos && v.pagos.length > 0) {
        for (const p of v.pagos) {
          if (p.metodoPago === 'EFECTIVO') efectivo += p.montoPagado;
          else if (p.metodoPago === 'YAPE' || p.metodoPago === 'PLIN') yape += p.montoPagado;
          else if (p.metodoPago === 'TARJETA') tarjeta += p.montoPagado;
        }
      }
    }

    const granTotal = efectivo + yape + tarjeta || 1;
    return {
      efectivo,
      yape,
      tarjeta,
      pctEfectivo: Math.round((efectivo / granTotal) * 100),
      pctYape: Math.round((yape / granTotal) * 100),
      pctTarjeta: Math.round((tarjeta / granTotal) * 100),
    };
  });

  // Top 5 tragos más vendidos en el turno (vacío si todavía no hay ventas)
  topTragos = computed(() => {
    const mapa = new Map<string, { nombre: string; cantidad: number; total: number }>();

    for (const v of this.ventas()) {
      if (v.detalles) {
        for (const d of v.detalles) {
          const nombreProd = d.producto?.nombre || 'Bebida';
          const actual = mapa.get(nombreProd) ?? {
            nombre: nombreProd,
            cantidad: 0,
            total: 0,
          };
          actual.cantidad += d.cantidad;
          actual.total += d.subtotal;
          mapa.set(nombreProd, actual);
        }
      }
    }

    const lista = Array.from(mapa.values()).sort((a, b) => b.cantidad - a.cantidad);
    const maxCant = lista.length > 0 ? lista[0].cantidad || 1 : 1;
    return lista.slice(0, 5).map((item) => ({
      ...item,
      porcentaje: Math.round((item.cantidad / maxCant) * 100),
    }));
  });

  // Últimas 5 ventas para el feed de actividad (más recientes primero)
  ventasRecientes = computed(() => {
    return [...this.ventas()].sort((a, b) => b.id - a.id).slice(0, 5);
  });

  ngOnInit(): void {
    this.cargarDatosDashboard();
  }

  cargarDatosDashboard(): void {
    this.cargando.set(true);

    // Todas las peticiones en paralelo; cada una tolera su propio error (ej. caja cerrada = 404)
    forkJoin({
      mesas: this.mesaService.listarTodas().pipe(catchError(() => of([] as Mesa[]))),
      // /ventas exige rol Admin o Cajero: no se pide para otros roles (evita el banner 403)
      ventas: this.verFinanzas()
        ? this.ventaService.listarTodas().pipe(catchError(() => of([] as Venta[])))
        : of([] as Venta[]),
      productos: this.productoService.listarTodos().pipe(catchError(() => of([] as Producto[]))),
      stockBajo: this.productoService.obtenerProductosConStockBajo().pipe(catchError(() => of([] as Producto[]))),
      cola: this.pedidoService.obtenerColaBarraFifo().pipe(catchError(() => of([] as DetallePedido[]))),
      turno: this.cajaService.obtenerTurnoActual().pipe(catchError(() => of(null))),
    }).subscribe((r) => {
      this.mesas.set(r.mesas);
      this.todasLasVentas.set(r.ventas);
      this.productos.set(r.productos);
      this.stockBajo.set(r.stockBajo);
      this.colaBarra.set(r.cola);
      this.turno.set(r.turno && r.turno.estado === 'ABIERTO' ? r.turno : null);
      this.cargando.set(false);
    });
  }

  obtenerSaludo(): string {
    const hora = new Date().getHours();
    if (hora < 12) return 'Buenos días';
    if (hora < 19) return 'Buenas tardes';
    return 'Buenas noches';
  }

  obtenerIconoZona(numeroMesa: string): string {
    const n = numeroMesa.toUpperCase();
    if (n.includes('VIP') || n.includes('BARRA')) return '🍸';
    if (n.includes('TERRAZA')) return '⛱️';
    return '🍽️';
  }

  irAMesas(): void {
    this.router.navigate(['/mesas']);
  }

  irAComanda(): void {
    this.router.navigate(['/caja/pedidos']);
  }

  irABarra(): void {
    this.router.navigate(['/barra']);
  }

  irACaja(): void {
    this.router.navigate(['/caja']);
  }
}

import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { Comprobante } from '../../../components/comprobante/comprobante';
import { ConfirmacionPin, ModalPinAdmin } from '../../../components/modal-pin-admin/modal-pin-admin';
import { PanelLateral } from '../../../components/panel-lateral/panel-lateral';
import { extraerErrorApi } from '../../../models/api-error';
import { TurnoCaja } from '../../../models/turno-caja.model';
import { etiquetaComprobante, Venta } from '../../../models/venta.model';
import { CajaService } from '../../../services/caja.service';
import { NotificacionService } from '../../../services/notificacion.service';
import { VentaService } from '../../../services/venta.service';

type Periodo = 'TURNO' | 'HOY' | 'TODAS';
type FiltroTipo = 'TODOS' | 'BOLETA' | 'FACTURA' | 'TICKET_VENTA';
type FiltroEstado = 'TODOS' | 'EMITIDA' | 'ANULADA';

const PAGINA = 50;

// Fecha local en formato yyyy-mm-dd (las fechas del backend llegan en hora de Lima)
function hoyLocal(): string {
  const d = new Date();
  const dos = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${dos(d.getMonth() + 1)}-${dos(d.getDate())}`;
}

/**
 * Caja › Comprobantes: historial de boletas, facturas y tickets con buscador y filtros.
 * El detalle se abre en un panel lateral (reimprimir / anular) sin perder la lista de vista.
 */
@Component({
  selector: 'app-caja-comprobantes',
  imports: [DatePipe, FormsModule, PanelLateral, Comprobante, ModalPinAdmin],
  templateUrl: './caja-comprobantes.html',
  styleUrl: './caja-comprobantes.css',
})
export class CajaComprobantes implements OnInit {
  private ventaService = inject(VentaService);
  private cajaService = inject(CajaService);
  private notif = inject(NotificacionService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);

  protected readonly etiqueta = etiquetaComprobante;

  ventas = signal<Venta[]>([]);
  turno = signal<TurnoCaja | null>(null);
  cargando = signal<boolean>(false);

  // Filtros
  busqueda = signal<string>('');
  periodo = signal<Periodo>('TURNO');
  filtroTipo = signal<FiltroTipo>('TODOS');
  filtroEstado = signal<FiltroEstado>('TODOS');
  limite = signal<number>(PAGINA);

  // Detalle y anulación
  seleccionada = signal<Venta | null>(null);
  anulando = signal<Venta | null>(null);
  procesandoAnulacion = signal<boolean>(false);

  turnoAbierto = computed(() => this.turno()?.estado === 'ABIERTO');

  filtradas = computed(() => {
    const q = this.busqueda().trim().toLowerCase();
    const periodo = this.periodo();
    const tipo = this.filtroTipo();
    const estado = this.filtroEstado();
    const t = this.turno();
    const hoy = hoyLocal();
    return this.ventas().filter((v) => {
      const fecha = v.fechaHoraEmision ?? '';
      if (periodo === 'TURNO' && (!t || t.estado !== 'ABIERTO' || fecha < t.fechaApertura)) return false;
      if (periodo === 'HOY' && !fecha.startsWith(hoy)) return false;
      if (tipo !== 'TODOS' && v.tipoComprobante !== tipo) return false;
      if (estado !== 'TODOS' && v.estado !== estado) return false;
      if (q) {
        const texto = [
          `${v.serieComprobante}-${v.numeroComprobante}`,
          v.nombreCliente ?? '',
          v.numeroDocumentoCliente ?? '',
          v.pedido?.referenciaCliente ?? '',
        ]
          .join(' ')
          .toLowerCase();
        if (!texto.includes(q)) return false;
      }
      return true;
    });
  });

  visibles = computed(() => this.filtradas().slice(0, this.limite()));

  // Resumen del filtro actual: las anuladas no suman al total
  resumen = computed(() => {
    const lista = this.filtradas();
    const emitidas = lista.filter((v) => v.estado !== 'ANULADA');
    return {
      cantidad: lista.length,
      anuladas: lista.length - emitidas.length,
      total: emitidas.reduce((acc, v) => acc + (v.totalVenta || 0), 0),
    };
  });

  ngOnInit(): void {
    this.cargar(true);
  }

  // inicial: decide el periodo por defecto y abre el comprobante pedido por ?venta=<id>
  cargar(inicial = false): void {
    this.cargando.set(true);
    forkJoin({
      ventas: this.ventaService.listarTodas(),
      turno: this.cajaService.obtenerTurnoActualOpcional(true),
    }).subscribe({
      next: ({ ventas, turno }) => {
        this.ventas.set([...ventas].sort((a, b) => b.id - a.id));
        this.turno.set(turno);
        this.cargando.set(false);
        // Mantiene el panel con la versión más reciente del comprobante abierto
        const abierta = this.seleccionada();
        if (abierta) this.seleccionada.set(this.ventas().find((v) => v.id === abierta.id) ?? null);
        if (inicial) {
          if (turno?.estado !== 'ABIERTO') this.periodo.set('TODAS');
          const id = Number(this.route.snapshot.queryParamMap.get('venta'));
          const pedida = id ? this.ventas().find((v) => v.id === id) : undefined;
          if (pedida) {
            this.periodo.set('TODAS');
            this.seleccionada.set(pedida);
          }
        }
      },
      error: (e) => {
        this.cargando.set(false);
        const msg = extraerErrorApi(e, 'No se pudo cargar el historial de comprobantes.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Cualquier cambio de filtro vuelve a la primera página
  cambiarFiltro(aplicar: () => void): void {
    aplicar();
    this.limite.set(PAGINA);
  }

  verMas(): void {
    this.limite.update((n) => n + PAGINA);
  }

  abrir(v: Venta): void {
    this.seleccionada.set(v);
    this.router.navigate([], { relativeTo: this.route, queryParams: { venta: v.id }, replaceUrl: true });
  }

  cerrarPanel(): void {
    // Con el modal de PIN encima, Escape solo cierra el modal
    if (this.anulando()) return;
    this.seleccionada.set(null);
    this.router.navigate([], { relativeTo: this.route, queryParams: {}, replaceUrl: true });
  }

  // Solo se anulan comprobantes emitidos en el turno abierto (el backend lo valida también)
  puedeAnular(v: Venta): boolean {
    const t = this.turno();
    return v.estado === 'EMITIDA' && !!t && t.estado === 'ABIERTO' && (v.fechaHoraEmision ?? '') >= t.fechaApertura;
  }

  imprimir(): void {
    window.print();
  }

  confirmarAnulacion(datos: ConfirmacionPin): void {
    const v = this.anulando();
    if (!v || this.procesandoAnulacion()) return;
    this.procesandoAnulacion.set(true);
    this.ventaService.anularVenta(v.id, datos).subscribe({
      next: (anulada) => {
        this.procesandoAnulacion.set(false);
        this.anulando.set(null);
        this.ventas.update((lista) => lista.map((x) => (x.id === anulada.id ? anulada : x)));
        if (this.seleccionada()?.id === anulada.id) this.seleccionada.set(anulada);
        this.notif.mostrar(
          `Comprobante ${anulada.serieComprobante}-${anulada.numeroComprobante} anulado: stock devuelto y caja actualizada.`,
          'exito'
        );
        this.cargar();
      },
      error: (e) => {
        this.procesandoAnulacion.set(false);
        const msg = extraerErrorApi(e, 'No se pudo anular el comprobante.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  etiquetaMetodo(metodo: string): string {
    switch (metodo) {
      case 'EFECTIVO': return '💵 Efectivo';
      case 'YAPE': return '📱 Yape';
      case 'PLIN': return '📱 Plin';
      case 'TARJETA': return '💳 Tarjeta';
      default: return metodo;
    }
  }
}

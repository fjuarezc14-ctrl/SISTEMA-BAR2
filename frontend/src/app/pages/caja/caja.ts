import { EditableNumber } from '../../directives/editable-number';
import { Component, computed, effect, inject, OnDestroy, OnInit, signal, untracked } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { WaiterHandoversPanel } from './waiter-handovers-panel';
import { CashOpeningForm } from '../../components/cash-opening-form/cash-opening-form';
import { Comprobante } from '../../components/comprobante/comprobante';
import { QrOrdersPanel } from '../../components/qr-orders-panel/qr-orders-panel';
import { extraerErrorApi } from '../../models/api-error';
import { Categoria } from '../../models/categoria.model';
import { Mesa } from '../../models/mesa.model';
import { Pedido } from '../../models/pedido.model';
import { Producto } from '../../models/producto.model';
import { CashRegisterStatus } from '../../models/cash-register.model';
import { AperturaCajaRequest, OpeningChecklist, ResumenPendientesCaja, TurnoCaja } from '../../models/turno-caja.model';
import { CobrarVentaRequest, ItemPagoRequest, TipoComprobante, Venta } from '../../models/venta.model';
import { AuthService } from '../../services/auth.service';
import { CajaService } from '../../services/caja.service';
import { BusinessProfileService } from '../../services/business-profile.service';
import { CashRegisterService } from '../../services/cash-register.service';
import { CategoriaService } from '../../services/categoria.service';
import { MesaService } from '../../services/mesa.service';
import { NotificacionService } from '../../services/notificacion.service';
import { PedidoService } from '../../services/pedido.service';
import { ProductoService } from '../../services/producto.service';
import { WaiterShiftService } from '../../services/waiter-shift.service';
import { QrOperationsService } from '../../services/qr-operations.service';
import { QrOrderSummary } from '../../models/kiosk.model';
import { VentaService } from '../../services/venta.service';

type MetodoCaja = 'EFECTIVO' | 'YAPE' | 'PLIN' | 'TARJETA' | 'MIXTO';
type ModoPos = 'CUENTA' | 'MOSTRADOR';

interface ItemMostrador {
  producto: Producto;
  cantidad: number;
  notas: string;
}

// Redondeo a centavos para comparaciones exactas de dinero
const aCentavos = (n: number): number => Math.round((Number(n) || 0) * 100);
// Monto redondeado a 2 decimales: lo que se valida es exactamente lo que se envía al backend (BigDecimal exacto)
const aSoles = (n: number): number => aCentavos(n) / 100;

const INTERVALO_VIVO_MS = 10000;
// Desde este monto la boleta debe identificar al cliente con DNI y nombre (el backend aplica la misma regla)
const MONTO_BOLETA_CON_DNI = 700;
const PATRON_DNI = /^\d{8}$/;
const PATRON_RUC = /^(10|15|17|20)\d{9}$/;

@Component({
  selector: 'app-caja',
  imports: [EditableNumber, CommonModule, FormsModule, RouterLink, Comprobante, QrOrdersPanel, CashOpeningForm, WaiterHandoversPanel],
  templateUrl: './caja.html',
  styleUrl: './caja.css',
})
export class Caja implements OnInit, OnDestroy {
  protected auth = inject(AuthService);
  private cajaService = inject(CajaService);
  protected businessProfile = inject(BusinessProfileService);
  private waiterShiftService = inject(WaiterShiftService);
  private cashRegisterService = inject(CashRegisterService);
  private ventaService = inject(VentaService);
  private mesaService = inject(MesaService);
  private pedidoService = inject(PedidoService);
  private productoService = inject(ProductoService);
  private categoriaService = inject(CategoriaService);
  private notif = inject(NotificacionService);
  private route = inject(ActivatedRoute);
  private qrOps = inject(QrOperationsService);

  // Estado del turno activo de caja
  turno = signal<TurnoCaja | null>(null);
  // Multicaja: el turno es del operador logueado (el Administrador sin turno propio solo supervisa el último abierto)
  isOwnShift = computed(() => {
    const t = this.turno();
    return !!t && t.usuario?.username === this.auth.sesion()?.username;
  });
  physicalShiftOpen = computed(() => this.turno()?.estado === 'ABIERTO' && this.isOwnShift()
    && !this.turno()?.cashRegister?.virtualChannel);
  private readonly personalShiftOpen = signal(false);
  cajaAbierta = computed(() => this.physicalShiftOpen() || this.personalShiftOpen());
  cargando = signal<boolean>(false);
  showWaiterHandovers = signal(false);
  mostrarResumenTurno = signal(false);

  toggleWaiterHandovers(): void {
    this.showWaiterHandovers.update(open => !open);
  }

  // Modo del punto de venta: cobrar una cuenta existente o vender directo en mostrador
  modoPos = signal<ModoPos>('CUENTA');

  // Cuentas disponibles para cobrar: mesas con comanda POS activa y ventas rápidas pendientes
  mesas = signal<Mesa[]>([]);
  pedidosMesas = signal<Pedido[]>([]);
  ventasRapidas = signal<Pedido[]>([]);
  mesasConCuentaPos = computed(() => {
    const idsConPos = new Set(
      this.pedidosMesas()
        .map((p) => p.mesa?.id)
        .filter((id): id is number => id != null)
    );
    return this.mesas().filter((m) => idsConPos.has(m.id));
  });
  // Valor del selector: 'M:<id>' (mesa) o 'V:<id>' (venta rápida)
  seleccion = signal<string | null>(null);
  private mesaIdPendiente: number | null = null;

  // Cuenta cargada para cobrar
  preCuenta = signal<Pedido | null>(null);
  qrPaymentPendiente = signal<QrOrderSummary | null>(null);
  cargandoPreCuenta = signal<boolean>(false);

  // --- Venta directa en mostrador ---
  productosDisponibles = signal<Producto[]>([]);
  categoriasActivas = signal<Categoria[]>([]);
  busquedaMostrador = signal<string>('');
  categoriaMostrador = signal<number | null>(null);
  carritoMostrador = signal<ItemMostrador[]>([]);
  refMostrador = signal<string>('Mostrador');

  productosMostrador = computed(() => {
    let lista = this.productosDisponibles();
    if (!this.businessProfile.profile().kitchenEnabled) {
      lista = lista.filter((p) => (p.categoria?.estacion ?? 'BARRA').toUpperCase() !== 'COCINA');
    }
    const cat = this.categoriaMostrador();
    const q = this.busquedaMostrador().trim().toLowerCase();
    if (cat) lista = lista.filter((p) => p.categoria?.id === cat);
    if (q) lista = lista.filter((p) => p.nombre.toLowerCase().includes(q));
    return [...lista].sort((a, b) => a.nombre.localeCompare(b.nombre, 'es'));
  });

  // Total del carrito sumado en centavos (sin errores de coma flotante)
  totalMostrador = computed(
    () => this.carritoMostrador().reduce((acc, i) => acc + aCentavos(i.producto.precioVenta) * i.cantidad, 0) / 100
  );
  unidadesMostrador = computed(() => this.carritoMostrador().reduce((acc, i) => acc + i.cantidad, 0));

  // Parámetros de cobro (Ticket por defecto; Boleta/Factura bajo solicitud)
  tipoComprobante = signal<TipoComprobante>('TICKET_VENTA');
  // Cliente del comprobante: DNI + nombre (boleta) o RUC + razón social + dirección (factura)
  documentoCliente = signal<string>('');
  nombreCliente = signal<string>('');
  direccionCliente = signal<string>('');
  metodoPago = signal<MetodoCaja>('EFECTIVO');
  digitalMixto = signal<'YAPE' | 'PLIN'>('YAPE');

  montoEfectivo = signal<number>(0);
  efectivoRecibido = signal<number>(0);
  montoYape = signal<number>(0);
  referenciaYape = signal<string>('');
  montoTarjeta = signal<number>(0);
  referenciaTarjeta = signal<string>('');

  cobrando = signal<boolean>(false);
  // Candado: confirmar cobro con ítems aún en preparación
  confirmarCobroPendiente = signal<boolean>(false);

  // Modales
  modalApertura = signal<boolean>(false);
  openingChecklist = signal<OpeningChecklist | null>(null);
  loadingOpeningChecklist = signal(false);
  // Multicaja: cajas disponibles y la elegida para abrir el turno
  cashRegisters = signal<CashRegisterStatus[]>([]);
  selectedRegisterId = signal<number | null>(null);
  loadingRegisters = signal<boolean>(false);
  freeRegisters = computed(() => this.cashRegisters().filter((r) => r.active && !r.occupied));

  closingShiftId = signal<number | null>(null);
  conteoCiegoInput = signal<number>(0);
  guardando = signal<boolean>(false);
  // Candado: cuentas abiertas al cerrar turno
  pendientesCierre = signal<ResumenPendientesCaja | null>(null);
  cargandoPendientes = signal<boolean>(false);
  confirmarCierreForzado = signal<boolean>(false);
  hayPendientesCierre = computed(() => {
    const p = this.pendientesCierre();
    return !!p && (p.mesasAbiertas > 0 || p.ventasRapidasPendientes > 0);
  });

  // Comprobante emitido para visualización / impresión
  ventaEmitida = signal<Venta | null>(null);

  private intervaloVivo: ReturnType<typeof setInterval> | null = null;

  // Total a cobrar según el modo
  totalPagar = computed(() =>
    this.modoPos() === 'MOSTRADOR' ? this.totalMostrador() : +((this.preCuenta()?.totalAcumulado ?? 0) - (this.preCuenta()?.reservationCredit ?? 0)).toFixed(2)
  );

  // La boleta desde S/ 700 exige DNI y nombre del cliente
  boletaRequiereDni = computed(
    () => this.tipoComprobante() === 'BOLETA' && aCentavos(this.totalPagar()) >= MONTO_BOLETA_CON_DNI * 100
  );

  // Validación de los datos del cliente según el comprobante (null = todo correcto)
  errorCliente = computed<string | null>(() => {
    const tipo = this.tipoComprobante();
    const doc = this.documentoCliente().trim();
    const nombre = this.nombreCliente().trim();
    if (tipo === 'FACTURA') {
      if (!PATRON_RUC.test(doc)) return 'Ingresa un RUC de 11 dígitos (empieza en 10, 15, 17 o 20).';
      if (!nombre) return 'Ingresa la razón social del cliente para la factura.';
    } else if (tipo === 'BOLETA') {
      if (doc && !PATRON_DNI.test(doc)) return 'El DNI debe tener 8 dígitos.';
      if (doc && !nombre) return 'Ingresa el nombre del cliente para la boleta con DNI.';
      if (!doc && this.boletaRequiereDni()) return 'Boletas desde S/ 700.00 requieren DNI y nombre del cliente.';
    }
    return null;
  });

  // El aviso se muestra cuando el cajero empezó a llenar los datos o cuando son obligatorios
  mostrarErrorCliente = computed(
    () =>
      !!this.errorCliente() &&
      (this.tipoComprobante() === 'FACTURA' ||
        this.boletaRequiereDni() ||
        !!this.documentoCliente().trim() ||
        !!this.nombreCliente().trim())
  );

  // Hay algo que cobrar en el modo actual
  hayCuentaParaCobrar = computed(() =>
    this.modoPos() === 'MOSTRADOR' ? this.carritoMostrador().length > 0 : this.preCuenta() !== null
  );

  // Candado de cobro: ítems de la cuenta aún en barra/cocina o listos sin entregar
  itemsEnColaCobro = computed(() =>
    (this.preCuenta()?.detalles ?? []).filter(
      (d) => d.estadoPreparacion === 'PENDIENTE' || d.estadoPreparacion === 'EN_PREPARACION'
    )
  );
  itemsListosSinEntregarCobro = computed(() =>
    (this.preCuenta()?.detalles ?? []).filter((d) => d.estadoPreparacion === 'LISTO')
  );

  vueltoCalculado = computed(() => {
    const total = this.totalPagar();
    if (this.metodoPago() === 'EFECTIVO') {
      const rec = this.efectivoRecibido();
      return rec > total ? rec - total : 0;
    }
    if (this.metodoPago() === 'MIXTO') {
      const efectivoPorCubrir = this.montoEfectivo();
      const rec = this.efectivoRecibido();
      return rec > efectivoPorCubrir ? rec - efectivoPorCubrir : 0;
    }
    return 0;
  });

  // Diferencia entre el total y lo distribuido en pago dividido (positivo = falta, negativo = sobra)
  restanteMixto = computed(() => {
    // Se redondea cada parte por separado (igual que en procesarCobro) para que la suma coincida con el backend
    const suma = aCentavos(this.montoEfectivo()) + aCentavos(this.montoYape()) + aCentavos(this.montoTarjeta());
    return (aCentavos(this.totalPagar()) - suma) / 100;
  });

  // Validador de suma exacta en pago mixto
  sumaPagosValida = computed(() => {
    const total = this.totalPagar();
    if (total <= 0) return total === 0 && this.modoPos() !== 'MOSTRADOR' && (this.preCuenta()?.reservationCredit ?? 0) > 0;

    const m = this.metodoPago();
    if (m === 'EFECTIVO') {
      return aCentavos(this.efectivoRecibido()) >= aCentavos(total);
    }
    if (m === 'YAPE' || m === 'PLIN' || m === 'TARJETA') {
      return true;
    }
    if (m === 'MIXTO') {
      const partes = [this.montoEfectivo(), this.montoYape(), this.montoTarjeta()];
      if (partes.some((p) => !Number.isFinite(Number(p)) || Number(p) < 0)) return false;
      return (
        this.restanteMixto() === 0 &&
        aCentavos(this.efectivoRecibido()) >= aCentavos(this.montoEfectivo())
      );
    }
    return false;
  });

  // Al cambiar el carrito de mostrador se ajustan los montos de pago, sin pisar un billete mayor ya digitado
  private totalMostradorPrevio = 0;
  private sincronizarPagoMostrador = effect(() => {
    const total = this.totalMostrador();
    if (this.modoPos() !== 'MOSTRADOR') return;
    untracked(() => {
      const previo = this.totalMostradorPrevio;
      this.totalMostradorPrevio = total;
      const metodo = this.metodoPago();
      if (metodo === 'EFECTIVO') {
        const rec = this.efectivoRecibido();
        if (aCentavos(rec) === aCentavos(previo) || aCentavos(rec) < aCentavos(total)) {
          this.efectivoRecibido.set(total);
        }
      } else if (metodo === 'MIXTO') {
        this.montoEfectivo.set(total);
        this.efectivoRecibido.set(total);
        this.montoYape.set(0);
        this.montoTarjeta.set(0);
      }
    });
  });

  // Métodos rápidos para asignación de billetes y denominaciones
  asignarEfectivoExacto(): void {
    const total = this.totalPagar();
    this.efectivoRecibido.set(total);
  }

  sumarEfectivo(denominacion: number): void {
    this.efectivoRecibido.update((actual) => +((Number(actual) || 0) + denominacion).toFixed(2));
  }

  establecerEfectivo(monto: number): void {
    this.efectivoRecibido.set(monto);
  }

  limpiarEfectivo(): void {
    this.efectivoRecibido.set(0);
  }

  // Cambia el método de pago y reinicia los montos según corresponda
  cambiarMetodo(metodo: MetodoCaja): void {
    this.metodoPago.set(metodo);
    const total = this.totalPagar();
    if (metodo === 'MIXTO') {
      this.montoEfectivo.set(total);
      this.efectivoRecibido.set(total);
      this.montoYape.set(0);
      this.montoTarjeta.set(0);
    } else if (metodo === 'EFECTIVO') {
      this.efectivoRecibido.set(total);
    }
  }

  // Cambia entre cobrar una cuenta y vender en mostrador; reajusta la pasarela al nuevo total
  cambiarModo(modo: ModoPos): void {
    if (this.modoPos() === modo) return;
    this.modoPos.set(modo);
    if (modo === 'MOSTRADOR' && this.productosDisponibles().length === 0) {
      this.cargarCatalogo();
    }
    this.totalMostradorPrevio = this.totalMostrador();
    this.cambiarMetodo(this.metodoPago());
  }

  ngOnInit(): void {
    this.verificarTurnoCaja(this.route.snapshot.queryParamMap.get('openShift') === 'true');
    this.businessProfile.ensureLoaded();
    this.cargarCuentas();
    if (this.route.snapshot.queryParamMap.get('modo') === 'mostrador') {
      this.cambiarModo('MOSTRADOR');
    }

    // Si viene mesaId o qrPaymentId en queryParams, se selecciona en el POS
    this.route.queryParamMap.subscribe((params) => {
      const qrPaymentParam = params.get('qrPaymentId');
      if (qrPaymentParam) {
        const qrId = parseInt(qrPaymentParam, 10);
        if (!Number.isNaN(qrId)) {
          this.modoPos.set('CUENTA');
          this.cargarOrdenQrParaPos(qrId);
          return;
        }
      }
      const mesaIdParam = params.get('mesaId');
      if (mesaIdParam) {
        this.modoPos.set('CUENTA');
        this.mesaIdPendiente = parseInt(mesaIdParam, 10);
        if (this.cajaAbierta()) {
          this.seleccionar('M:' + this.mesaIdPendiente);
          this.mesaIdPendiente = null;
        }
      }
    });

    // Caja en vivo: refresca cuentas y ventas sin tocar montos, referencias ni el carrito de mostrador
    this.intervaloVivo = setInterval(() => {
      if (document.hidden || !this.cajaAbierta() || this.cobrando() || this.closingShiftId() !== null || this.modalApertura()) {
        return;
      }
      this.cargarCuentas();
    }, INTERVALO_VIVO_MS);
  }

  ngOnDestroy(): void {
    if (this.intervaloVivo) clearInterval(this.intervaloVivo);
  }

  // Consulta si hay sesión de caja abierta
  verificarTurnoCaja(openShiftRequested = false): void {
    this.cargando.set(true);
    if (this.auth.esMesero()) {
      this.waiterShiftService.current().subscribe({
        next: ({ shift }) => {
          this.personalShiftOpen.set(shift?.status === 'OPEN');
          this.cargando.set(false);
          this.selectPendingTable();
        },
        error: error => {
          this.personalShiftOpen.set(false);
          this.cargando.set(false);
          const message = extraerErrorApi(error, 'No se pudo consultar tu turno personal.');
          if (message) this.notif.mostrar(message, 'error');
        },
      });
      return;
    }
    // El administrador también puede cobrar con un turno personal abierto (sin caja física)
    if (this.auth.esAdmin()) {
      this.waiterShiftService.current().subscribe({
        next: ({ shift }) => this.personalShiftOpen.set(shift?.status === 'OPEN'),
        error: () => this.personalShiftOpen.set(false),
      });
    }
    this.cajaService.obtenerTurnoActualOpcional(this.auth.esAdmin()).subscribe({
      next: (t) => {
        this.turno.set(t && t.usuario?.username === this.auth.sesion()?.username ? t : null);
        this.cargando.set(false);
        if (openShiftRequested && !this.physicalShiftOpen()) this.openShiftModal();
        this.selectPendingTable();
      },
      error: () => {
        this.turno.set(null);
        this.cargando.set(false);
        if (openShiftRequested) this.openShiftModal();
        this.selectPendingTable();
      },
    });
  }

  // Mesas con comanda POS activa y ventas rápidas pendientes de cobro
  private selectPendingTable(): void {
    if (this.mesaIdPendiente === null || !this.cajaAbierta()) return;
    this.seleccionar('M:' + this.mesaIdPendiente);
    this.mesaIdPendiente = null;
  }

  cargarCuentas(): void {
    this.mesaService.listarTodas().subscribe({
      next: (m) => this.mesas.set(m),
      error: () => {},
    });
    this.pedidoService.listarActivosEnMesas().subscribe({
      next: (orders) => this.pedidosMesas.set(this.auth.esMesero()
          ? orders.filter(order => order.usuario?.username === this.auth.sesion()?.username) : orders),
      error: () => this.pedidosMesas.set([]),
    });
    if (this.auth.esMesero()) return;
    this.pedidoService.listarVentasRapidasPendientes().subscribe({
      next: (v) => this.ventasRapidas.set(v),
      error: () => this.ventasRapidas.set([]),
    });
  }

  totalComandaDeMesa(mesaId: number): number {
    return this.pedidosMesas().find((p) => p.mesa?.id === mesaId)?.totalAcumulado ?? 0;
  }

  onQrUpdated(): void {
    this.verificarTurnoCaja();
    this.cargarCuentas();
  }

  // Catálogo disponible para la venta en mostrador
  cargarCatalogo(): void {
    this.productoService.listarDisponibles().subscribe({
      next: (p) => this.productosDisponibles.set(p),
      error: () => this.notif.mostrar('No se pudo cargar la carta para la venta en mostrador.'),
    });
    this.categoriaService.listarActivas().subscribe({
      next: (c) => this.categoriasActivas.set(c),
      error: () => {},
    });
  }

  // --- Carrito de mostrador (respeta el stock disponible) ---

  agregarMostrador(p: Producto): void {
    const actual = this.carritoMostrador().find((i) => i.producto.id === p.id)?.cantidad ?? 0;
    if (actual + 1 > p.stockActual) {
      this.notif.mostrar(`Stock insuficiente de ${p.nombre} (disponible: ${p.stockActual}).`);
      return;
    }
    this.carritoMostrador.update((items) => {
      const i = items.findIndex((x) => x.producto.id === p.id);
      if (i >= 0) {
        const copia = [...items];
        copia[i] = { ...copia[i], cantidad: copia[i].cantidad + 1 };
        return copia;
      }
      return [...items, { producto: p, cantidad: 1, notas: '' }];
    });
  }

  modificarMostrador(productoId: number, delta: number): void {
    const item = this.carritoMostrador().find((i) => i.producto.id === productoId);
    if (!item) return;
    if (delta > 0 && item.cantidad + delta > item.producto.stockActual) {
      this.notif.mostrar(`Stock insuficiente de ${item.producto.nombre} (disponible: ${item.producto.stockActual}).`);
      return;
    }
    this.carritoMostrador.update((items) =>
      items
        .map((i) => (i.producto.id === productoId ? { ...i, cantidad: i.cantidad + delta } : i))
        .filter((i) => i.cantidad > 0)
    );
  }

  quitarMostrador(productoId: number): void {
    this.carritoMostrador.update((items) => items.filter((i) => i.producto.id !== productoId));
  }

  notasMostrador(productoId: number, notas: string): void {
    this.carritoMostrador.update((items) => items.map((i) => (i.producto.id === productoId ? { ...i, notas } : i)));
  }

  // Selecciona una cuenta (mesa o venta rápida) y carga su detalle sin modificar su estado
  seleccionar(valor: string | null): void {
    this.seleccion.set(valor);
    this.qrPaymentPendiente.set(null);
    this.preCuenta.set(null);
    if (!valor) return;

    const [tipo, idTxt] = valor.split(':');
    const id = parseInt(idTxt, 10);
    this.cargandoPreCuenta.set(true);

    const peticion =
      tipo === 'M' ? this.pedidoService.obtenerComandaActivaPorMesa(id) : this.pedidoService.obtenerPorId(id);

    peticion.subscribe({
      next: (orden) => {
        this.preCuenta.set(orden);
        this.cargandoPreCuenta.set(false);
        const total = this.totalPagar();
        this.montoEfectivo.set(total);
        this.efectivoRecibido.set(total);
        this.montoYape.set(0);
        this.montoTarjeta.set(0);
      },
      error: (e) => {
        this.cargandoPreCuenta.set(false);
        const msg = extraerErrorApi(e, 'No se pudo cargar la cuenta seleccionada.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Abre el modal de apertura cargando las cajas y preseleccionando la primera caja física libre
  openShiftModal(): void {
    this.modalApertura.set(true);
    this.selectOpeningRegister(null);
    this.loadingRegisters.set(true);
    this.cashRegisterService.list().subscribe({
      next: (registers) => {
        this.cashRegisters.set(registers.filter((r) => r.active && !r.virtualChannel));
        this.loadingRegisters.set(false);
        const freeRegisters = this.freeRegisters();
        if (this.modalApertura()) this.selectOpeningRegister(freeRegisters[0]?.id ?? null);
      },
      error: (e) => {
        this.loadingRegisters.set(false);
        const msg = extraerErrorApi(e, 'No se pudieron cargar las cajas.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  private openingChecklistRequest = 0;

  selectOpeningRegister(registerId: number | null): void {
    const requestId = ++this.openingChecklistRequest;
    this.selectedRegisterId.set(registerId);
    this.openingChecklist.set(null);
    this.loadingOpeningChecklist.set(registerId !== null);
    if (registerId === null) return;
    this.cajaService.openingChecklist(registerId).subscribe({
      next: checklist => {
        if (requestId !== this.openingChecklistRequest) return;
        this.openingChecklist.set(checklist);
        this.loadingOpeningChecklist.set(false);
      },
      error: error => {
        if (requestId !== this.openingChecklistRequest) return;
        this.loadingOpeningChecklist.set(false);
        const message = extraerErrorApi(error, 'No se pudieron consultar las verificaciones de apertura.');
        if (message) this.notif.mostrar(message);
      },
    });
  }

  confirmarApertura(request: AperturaCajaRequest): void {
    const cashRegisterId = this.selectedRegisterId();
    if (cashRegisterId === null || !this.openingChecklist() || this.guardando()) return;
    this.guardando.set(true);
    this.cajaService.abrirTurno({ ...request, cashRegisterId }).subscribe({
      next: (turnoNuevo) => {
        this.guardando.set(false);
        this.turno.set(turnoNuevo);
        this.modalApertura.set(false);
        const caja = turnoNuevo.cashRegister ? ` en ${turnoNuevo.cashRegister.code}` : '';
        this.notif.mostrar(`Turno abierto${caja} con fondo inicial de S/ ${turnoNuevo.fondoInicial.toFixed(2)}.`);
        this.verificarTurnoCaja();
      },
      error: (e) => {
        this.guardando.set(false);
        const msg = extraerErrorApi(e, 'Error al abrir caja.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Abre el modal de cierre consultando antes las cuentas aún sin cobrar
  abrirCierre(): void {
    const turno = this.turno();
    if (!turno || !this.physicalShiftOpen()) return;
    this.confirmarCierreForzado.set(false);
    this.pendientesCierre.set(null);
    this.closingShiftId.set(turno.id);
    this.consultarPendientes();
  }

  private consultarPendientes(): void {
    this.cargandoPendientes.set(true);
    this.cajaService.obtenerResumenPendientes().subscribe({
      next: (r) => {
        this.pendientesCierre.set(r);
        this.cargandoPendientes.set(false);
      },
      error: () => this.cargandoPendientes.set(false),
    });
  }

  // Cierra el turno con arqueo ciego (calcula diferencias)
  confirmarCierre(): void {
    const shiftId = this.closingShiftId();
    if (shiftId === null) return;
    const conteo = Number(this.conteoCiegoInput());
    if (!Number.isFinite(conteo) || conteo < 0) {
      this.notif.mostrar('Ingresa el efectivo contado (0 o mayor).');
      return;
    }
    if (this.hayPendientesCierre() && !this.confirmarCierreForzado()) {
      this.notif.mostrar('Hay cuentas abiertas: cóbralas o confirma el cierre marcando la casilla.');
      return;
    }
    if (this.guardando()) return;
    this.guardando.set(true);
    this.cajaService
      .cerrarTurno({ shiftId, conteoEfectivoCiego: conteo, forzarCierre: this.confirmarCierreForzado() })
      .subscribe({
        next: (turnoLiquidado) => {
          this.guardando.set(false);
          this.turno.set(turnoLiquidado);
          this.closingShiftId.set(null);
          this.conteoCiegoInput.set(0);
          this.pendientesCierre.set(null);
          this.confirmarCierreForzado.set(false);
          this.preCuenta.set(null);
          this.seleccion.set(null);
          this.carritoMostrador.set([]);
          const dif = turnoLiquidado.diferencia ?? 0;
          const textoDif = dif === 0 ? 'Sin diferencia (Cuadre Exacto)' : `Diferencia de S/ ${dif.toFixed(2)}`;
          this.notif.mostrar(`Turno cerrado con éxito. ${textoDif}.`);
        },
        error: (e) => {
          this.guardando.set(false);
          const msg = extraerErrorApi(e, 'Error al cerrar caja.');
          if (msg) this.notif.mostrar(msg);
          if (e?.status === 404 || e?.status === 409) this.refreshAfterCloseConflict(shiftId);
        },
      });
  }

  private refreshAfterCloseConflict(shiftId: number): void {
    this.confirmarCierreForzado.set(false);
    this.cajaService.obtenerTurnoActual().subscribe({
      next: (turno) => {
        this.turno.set(turno);
        if (this.closingShiftId() !== shiftId) return;
        if (turno.id === shiftId && this.cajaAbierta()) {
          this.consultarPendientes();
        } else {
          this.closingShiftId.set(null);
        }
      },
      error: (e) => {
        if (e?.status === 404) {
          this.turno.set(null);
          this.closingShiftId.set(null);
        }
      },
    });
  }

  // Pagos según el método elegido (montos redondeados a centavos)
  private construirPagos(total: number): ItemPagoRequest[] {
    const pagos: ItemPagoRequest[] = [];
    if (total === 0) return pagos;
    const metodo = this.metodoPago();
    if (metodo === 'EFECTIVO') {
      pagos.push({
        metodoPago: 'EFECTIVO',
        montoPagado: aSoles(total),
        montoRecibido: aSoles(this.efectivoRecibido()),
      });
    } else if (metodo === 'YAPE' || metodo === 'PLIN') {
      pagos.push({
        metodoPago: metodo,
        montoPagado: aSoles(total),
        referenciaOperacion: this.referenciaYape().trim() || undefined,
      });
    } else if (metodo === 'TARJETA') {
      pagos.push({
        metodoPago: 'TARJETA',
        montoPagado: aSoles(total),
        referenciaOperacion: this.referenciaTarjeta().trim() || undefined,
      });
    } else if (metodo === 'MIXTO') {
      if (aCentavos(this.montoEfectivo()) > 0) {
        pagos.push({
          metodoPago: 'EFECTIVO',
          montoPagado: aSoles(this.montoEfectivo()),
          montoRecibido: aSoles(this.efectivoRecibido()),
        });
      }
      if (aCentavos(this.montoYape()) > 0) {
        pagos.push({
          metodoPago: this.digitalMixto(),
          montoPagado: aSoles(this.montoYape()),
          referenciaOperacion: this.referenciaYape().trim() || undefined,
        });
      }
      if (aCentavos(this.montoTarjeta()) > 0) {
        pagos.push({
          metodoPago: 'TARJETA',
          montoPagado: aSoles(this.montoTarjeta()),
          referenciaOperacion: this.referenciaTarjeta().trim() || undefined,
        });
      }
    }
    return pagos;
  }

  // Ejecuta la transacción de cobro (forzar: el cajero ya confirmó cobrar con ítems en preparación)
  procesarCobro(forzar: boolean = false): void {
    const mostrador = this.modoPos() === 'MOSTRADOR';
    if (!this.hayCuentaParaCobrar()) {
      this.notif.mostrar(mostrador ? 'Agrega al menos un producto a la venta.' : 'Selecciona una cuenta para cobrar.');
      return;
    }
    if (!this.sumaPagosValida()) {
      this.notif.mostrar('Los montos ingresados no cubren exactamente el total de la cuenta.');
      return;
    }
    if (this.cobrando()) return;
    const errorCliente = this.errorCliente();
    if (errorCliente) {
      this.notif.mostrar(errorCliente);
      return;
    }
    // Candado: no cobrar sin advertir que la cuenta aún tiene ítems en barra/cocina
    if (!mostrador && !forzar && this.itemsEnColaCobro().length > 0) {
      this.confirmarCobroPendiente.set(true);
      return;
    }
    this.confirmarCobroPendiente.set(false);

    const total = this.totalPagar();
    const tipo = this.tipoComprobante();
    // El ticket no identifica al cliente; boleta y factura envían sus datos
    const cliente =
      tipo === 'TICKET_VENTA'
        ? {}
        : {
            documentoCliente: this.documentoCliente().trim() || null,
            nombreCliente: this.nombreCliente().trim() || null,
            direccionCliente: tipo === 'FACTURA' ? this.direccionCliente().trim() || null : null,
          };
    const req: CobrarVentaRequest = mostrador
      ? {
          pedidoId: null,
          itemsDirectos: this.carritoMostrador().map((i) => ({
            productoId: i.producto.id,
            cantidad: i.cantidad,
            notasPreparacion: i.notas.trim() || undefined,
          })),
          referenciaCliente: this.refMostrador().trim() || 'Mostrador',
          tipoComprobante: tipo,
          ...cliente,
          pagos: this.construirPagos(total),
        }
      : {
          pedidoId: this.preCuenta()!.id,
          tipoComprobante: tipo,
          ...cliente,
          pagos: this.construirPagos(total),
        };

    const qrActivo = !mostrador ? this.qrPaymentPendiente() : null;
    this.cobrando.set(true);
    if (qrActivo) {
      this.qrOps.settleInPos(qrActivo.qrPaymentId, req.pagos, {
        tipoComprobante: req.tipoComprobante,
        documentoCliente: req.documentoCliente,
        nombreCliente: req.nombreCliente,
        direccionCliente: req.direccionCliente,
      }).subscribe({
        next: (settled) => {
          this.cobrando.set(false);
          this.qrPaymentPendiente.set(null);
          this.preCuenta.set(null);
          this.seleccion.set(null);
          this.referenciaYape.set('');
          this.referenciaTarjeta.set('');
          this.limpiarCliente();
          this.notif.mostrar(`✓ Orden QR #${settled.orderId} (${settled.tableNumber}) cobrada y enviada a barra.`);
          this.verificarTurnoCaja();
          this.cargarCuentas();
        },
        error: (e) => {
          this.cobrando.set(false);
          const msg = extraerErrorApi(e, 'Error al cobrar la orden QR.');
          if (msg) this.notif.mostrar(msg);
        },
      });
      return;
    }

    this.ventaService.cobrarCuenta(req).subscribe({
      next: (venta) => {
        this.cobrando.set(false);
        this.ventaEmitida.set(venta);
        // Evita arrastrar referencias de la venta anterior
        this.referenciaYape.set('');
        this.referenciaTarjeta.set('');
        this.limpiarCliente();
        if (mostrador) {
          this.carritoMostrador.set([]);
          this.refMostrador.set('Mostrador');
          this.cargarCatalogo();
          this.notif.mostrar(
            `✓ Venta en mostrador cobrada (${venta.serieComprobante}-${venta.numeroComprobante}). Enviada a Barra como PAGADO.`
          );
        } else {
          this.preCuenta.set(null);
          this.seleccion.set(null);
          this.notif.mostrar(`✓ Cobro procesado. Comprobante ${venta.serieComprobante}-${venta.numeroComprobante} emitido.`);
        }
        this.verificarTurnoCaja();
        this.cargarCuentas();
      },
      error: (e) => {
        this.cobrando.set(false);
        const msg = extraerErrorApi(e, 'Error al procesar el cobro.');
        if (msg) this.notif.mostrar(msg);
        if (e?.status === 409) this.verificarTurnoCaja();
        if (mostrador) this.cargarCatalogo(); // el stock pudo cambiar
      },
    });
  }

  // Cambia el tipo de comprobante; el ticket no lleva datos de cliente
  seleccionarComprobante(tipo: TipoComprobante): void {
    if (this.tipoComprobante() === tipo) return;
    // DNI y RUC no son intercambiables: al pasar entre boleta y factura se limpia el documento
    if (tipo !== 'TICKET_VENTA' && this.tipoComprobante() !== 'TICKET_VENTA') {
      this.limpiarCliente();
    }
    this.tipoComprobante.set(tipo);
  }

  limpiarCliente(): void {
    this.documentoCliente.set('');
    this.nombreCliente.set('');
    this.direccionCliente.set('');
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

  private cargarOrdenQrParaPos(qrPaymentId: number): void {
    this.cargandoPreCuenta.set(true);
    this.qrOps.getOrder(qrPaymentId).subscribe({
      next: (qr) => {
        this.cargandoPreCuenta.set(false);
        this.qrPaymentPendiente.set(qr);
        const pedidoVirtual: Pedido = {
          id: qr.orderId,
          mesa: { id: qr.tableId, numeroMesa: qr.tableNumber, capacidad: 1, estado: 'OCUPADA' },
          usuario: {
            id: qr.assignedWaiterId ?? 0,
            nombreCompleto: qr.assignedWaiterName ?? 'Kiosco QR',
            username: qr.assignedWaiterUsername ?? 'kiosk',
            rol: 'ROLE_MESERO',
            activo: true,
          },
          numeroComensales: 1,
          tipoPedido: 'MESA',
          estado: qr.orderStatus,
          totalAcumulado: qr.totalAmount + (qr.reservationCredit ?? 0),
          reservationCredit: qr.reservationCredit,
          fechaHoraApertura: qr.createdAt,
          detalles: qr.items.map((it, idx) => ({
            id: idx + 1,
            producto: { id: idx + 1, nombre: it.productName, precioVenta: it.subtotal / Math.max(1, it.quantity) } as Producto,
            cantidad: it.quantity,
            precioUnitario: it.subtotal / Math.max(1, it.quantity),
            subtotal: it.subtotal,
            estadoPreparacion: it.preparationStatus,
            fechaHoraEnvio: qr.createdAt,
            notasPreparacion: it.notes ?? undefined,
          })),
        };
        this.preCuenta.set(pedidoVirtual);
        this.cambiarMetodo(this.metodoPago());
      },
      error: (e) => {
        this.cargandoPreCuenta.set(false);
        const msg = extraerErrorApi(e, 'No se pudo cargar la orden QR en el POS.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  // Imprimir comprobante
  imprimirTicket(): void {
    window.print();
  }
}

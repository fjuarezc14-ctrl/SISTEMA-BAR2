import { SECCIONES_INVENTARIO, SeccionInventario } from './inventory-sections';
import { EditableNumber } from '../../directives/editable-number';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink, RouterLinkActive } from '@angular/router';
import { PanelLateral } from '../../components/panel-lateral/panel-lateral';
import { map } from 'rxjs/operators';
import { extraerErrorApi } from '../../models/api-error';
import { Categoria, CategoriaDTO } from '../../models/categoria.model';
import { Compra, ItemCompraRequest, RegistrarCompraRequest } from '../../models/compra.model';
import { Merma, RegistrarMermaRequest } from '../../models/merma.model';
import { Producto, ProductoDTO } from '../../models/producto.model';
import { Proveedor, ProveedorDTO } from '../../models/proveedor.model';
import { CategoriaService } from '../../services/categoria.service';
import { CompraService } from '../../services/compra.service';
import { NotificacionService } from '../../services/notificacion.service';
import { ProductoService } from '../../services/producto.service';
import { ProveedorService } from '../../services/proveedor.service';

type StockFilter = 'all' | 'low' | 'out' | 'available' | 'category';

function searchText(value: string): string {
  return value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();
}

@Component({
  selector: 'app-inventario',
  imports: [EditableNumber, CommonModule, FormsModule, RouterLink, RouterLinkActive, PanelLateral],
  templateUrl: './inventario.html',
  styleUrl: './inventario.css',
})
export class Inventario implements OnInit {
  private productoService = inject(ProductoService);
  private categoriaService = inject(CategoriaService);
  private proveedorService = inject(ProveedorService);
  private compraService = inject(CompraService);
  private notif = inject(NotificacionService);

  // Pestaña activa
  private route = inject(ActivatedRoute);

  // La pestaña activa la define la URL (/inventario/<seccion>): sobrevive a recargas y al botón Atrás
  private seccion = toSignal(this.route.paramMap.pipe(map((p) => p.get('seccion'))), { initialValue: null });
  pestana = computed<SeccionInventario>(() => {
    const s = this.seccion();
    return SECCIONES_INVENTARIO.includes(s as SeccionInventario) ? (s as SeccionInventario) : 'stock';
  });

  // Listas principales
  productos = signal<Producto[]>([]);
  compras = signal<Compra[]>([]);
  mermas = signal<Merma[]>([]);
  proveedores = signal<Proveedor[]>([]);
  // Activas (selector de producto) y todas (pestaña de administración de categorías)
  categorias = signal<Categoria[]>([]);
  categoriasTodas = signal<Categoria[]>([]);

  cargando = signal<boolean>(false);
  guardando = signal<boolean>(false);
  filtroStock = signal('');
  stockFilter = signal<StockFilter>('all');
  categoryFilter = signal<number | null>(null);
  readonly stockFilters: ReadonlyArray<{ value: StockFilter; label: string }> = [
    { value: 'all', label: 'Todos' },
    { value: 'low', label: 'Stock bajo' },
    { value: 'out', label: 'Agotados' },
    { value: 'available', label: 'Disponibles' },
    { value: 'category', label: 'Por categoría' },
  ];

  // Modales
  modalProducto = signal<boolean>(false);
  // null = crear; id = editar ese producto
  productoEditandoId = signal<number | null>(null);
  nuevoProd = signal<ProductoDTO>({
    nombre: '',
    categoriaId: 1,
    precioVenta: 15,
    costoReferencial: 8,
    stockActual: 10,
    stockMinimo: 5,
    disponible: true,
    requiresPreparation: true,
  });

  adjustingProductId = signal<number | null>(null);
  deltaAjuste = signal<number | null>(null);

  modalCompra = signal<boolean>(false);
  nuevaCompraProveedorId = signal(0);
  purchaseProductSearch = signal('');
  supplierSearch = signal('');
  wasteProductSearch = signal('');
  nuevaCompraFactura = signal<string>('');
  nuevaCompraItems = signal<ItemCompraRequest[]>([]);

  modalMerma = signal<boolean>(false);
  nuevaMerma = signal<RegistrarMermaRequest>({
    productoId: 0,
    cantidad: 1,
    motivo: 'ROTURA',
    observacion: '',
  });

  modalProveedor = signal<boolean>(false);
  proveedorEditandoId = signal<number | null>(null);

  // Categorías: crear / editar
  modalCategoria = signal<boolean>(false);
  categoriaEditandoId = signal<number | null>(null);
  formCategoria = signal<CategoriaDTO>({ nombre: '', descripcion: '', estacion: 'BARRA' });
  nuevoProv = signal<ProveedorDTO>({
    rucDni: '',
    razonSocial: '',
    telefono: '',
    email: '',
    direccion: '',
    contactoNombre: '',
  });

  // Opciones de categoría del modal de producto: activas + la actual si está inactiva (para no perderla al editar)
  categoriasParaProducto = computed(() => {
    const activas = this.categorias();
    const idActual = this.nuevoProd().categoriaId;
    if (activas.some((c) => c.id === idActual)) return activas;
    const actual = this.categoriasTodas().find((c) => c.id === idActual);
    return actual ? [...activas, actual] : activas;
  });

  stockSummary = computed(() => {
    const summary = { total: 0, low: 0, out: 0, available: 0, value: 0 };
    for (const product of this.productos()) {
      summary.total++;
      const status = this.stockStatus(product);
      if (status === 'low') summary.low++;
      if (status === 'out') summary.out++;
      if (product.disponible && status !== 'out') summary.available++;
      summary.value += product.stockActual * (product.costoReferencial ?? 0);
    }
    return summary;
  });

  productosFiltrados = computed(() => {
    const filter = this.stockFilter();
    const category = this.categoryFilter();
    return this.searchProducts(this.filtroStock()).filter(product => {
      switch (filter) {
        case 'low':
        case 'out': return this.stockStatus(product) === filter;
        case 'available': return product.disponible && this.stockStatus(product) !== 'out';
        case 'category': return category === null || product.categoria?.id === category;
        default: return true;
      }
    });
  });

  purchaseProducts = computed(() =>
    this.searchProducts(this.purchaseProductSearch(), this.nuevaCompraItems().map(item => item.productoId))
  );
  wasteProducts = computed(() =>
    this.searchProducts(this.wasteProductSearch(), [this.nuevaMerma().productoId])
  );
  purchaseSuppliers = computed(() => {
    const term = searchText(this.supplierSearch());
    return this.proveedores().filter(supplier =>
      supplier.id === this.nuevaCompraProveedorId() ||
      searchText(`${supplier.razonSocial} ${supplier.rucDni}`).includes(term)
    );
  });
  purchaseTotal = computed(() =>
    this.nuevaCompraItems().reduce((total, item) => total + this.purchaseSubtotal(item), 0)
  );
  wasteProduct = computed(() => this.productos().find(product => product.id === this.nuevaMerma().productoId));

  stockStatus(product: Producto): 'out' | 'low' | 'ok' {
    if (product.stockActual <= 0) return 'out';
    return product.stockActual <= product.stockMinimo ? 'low' : 'ok';
  }

  selectStockFilter(filter: StockFilter): void {
    this.stockFilter.set(filter);
    if (filter !== 'category') this.categoryFilter.set(null);
  }

  private searchProducts(query: string, selected: readonly number[] = []): Producto[] {
    const term = searchText(query);
    return this.productos().filter(product => selected.includes(product.id) ||
      searchText(`${product.nombre} ${product.categoria?.nombre ?? ''}`).includes(term));
  }

  startAdjustment(product: Producto): void {
    this.deltaAjuste.set(null);
    this.adjustingProductId.set(product.id);
  }

  cancelAdjustment(): void {
    this.adjustingProductId.set(null);
    this.deltaAjuste.set(null);
  }

  ngOnInit(): void {
    this.cargarDatosGenerales();
  }

  private mostrarError(e: any, fallback: string): void {
    const msg = extraerErrorApi(e, fallback);
    if (msg) this.notif.mostrar(msg);
  }

  cargarDatosGenerales(): void {
    this.cargando.set(true);
    this.productoService.listarTodos().subscribe({
      next: (products) => {
        this.productos.set(products);
        this.cargando.set(false);
      },
      error: (error) => {
        this.cargando.set(false);
        this.mostrarError(error, 'No se pudieron cargar los productos.');
      },
    });
    this.cargarCategorias();
    this.proveedorService.listarTodos().subscribe({
      next: (suppliers) => this.proveedores.set(suppliers),
      error: (error) => this.mostrarError(error, 'No se pudieron cargar los proveedores.'),
    });
    this.compraService.listarCompras().subscribe({
      next: (cp) => this.compras.set([...cp].sort((a, b) => b.id - a.id)),
      error: (error) => this.mostrarError(error, 'No se pudieron cargar las compras.'),
    });
    this.compraService.listarMermas().subscribe({
      next: (m) => this.mermas.set([...m].sort((a, b) => b.id - a.id)),
      error: (error) => this.mostrarError(error, 'No se pudieron cargar las mermas.'),
    });
  }

  // Categorías activas (selector) y todas (pestaña de administración)
  cargarCategorias(): void {
    this.categoriaService.listarActivas().subscribe({
      next: (c) => {
        this.categorias.set(c);
        if (this.productoEditandoId() === null && c.length > 0 && !c.some((x) => x.id === this.nuevoProd().categoriaId)) {
          this.nuevoProd.update((np) => ({ ...np, categoriaId: c[0].id }));
        }
      },
      error: () => {},
    });
    this.categoriaService.listarTodas().subscribe({
      next: (c) => this.categoriasTodas.set(c),
      error: () => {},
    });
  }

  // --- Productos: crear y editar ---

  private productoVacio(): ProductoDTO {
    return {
      nombre: '',
      categoriaId: this.categorias()[0]?.id ?? 1,
      precioVenta: 15,
      costoReferencial: 8,
      stockActual: 10,
      stockMinimo: 5,
      disponible: true,
      requiresPreparation: true,
    };
  }

  abrirModalNuevoProducto(): void {
    this.productoEditandoId.set(null);
    this.nuevoProd.set(this.productoVacio());
    this.modalProducto.set(true);
  }

  abrirModalEditarProducto(p: Producto): void {
    this.productoEditandoId.set(p.id);
    this.nuevoProd.set({
      nombre: p.nombre,
      categoriaId: p.categoria?.id ?? this.categorias()[0]?.id ?? 1,
      descripcion: p.descripcion,
      imagenUrl: p.imagenUrl,
      precioVenta: p.precioVenta,
      costoReferencial: p.costoReferencial ?? 0,
      stockActual: p.stockActual,
      stockMinimo: p.stockMinimo,
      disponible: p.disponible,
      requiresPreparation: p.requiresPreparation !== false,
    });
    this.modalProducto.set(true);
  }

  cerrarModalProducto(): void {
    this.modalProducto.set(false);
    this.productoEditandoId.set(null);
  }

  // Guardar producto: crea o actualiza según productoEditandoId
  guardarProducto(): void {
    if (this.guardando()) return;
    const dto = this.nuevoProd();
    if (!dto.nombre.trim()) {
      this.notif.mostrar('Ingresa el nombre comercial del producto.');
      return;
    }
    if (!Number.isFinite(Number(dto.precioVenta)) || Number(dto.precioVenta) <= 0) {
      this.notif.mostrar('El precio de venta debe ser mayor a 0.');
      return;
    }
    if (Number(dto.stockActual ?? 0) < 0 || Number(dto.stockMinimo ?? 0) < 0) {
      this.notif.mostrar('El stock inicial y mínimo no pueden ser negativos.');
      return;
    }

    const editandoId = this.productoEditandoId();
    if (editandoId !== null) {
      this.actualizarProducto(editandoId, dto);
      return;
    }

    this.guardando.set(true);
    const payload: ProductoDTO = {
      ...dto,
      nombre: dto.nombre.trim(),
      precioVenta: Number(dto.precioVenta),
      costoReferencial: Number(dto.costoReferencial ?? 0),
      stockActual: Number(dto.stockActual ?? 0),
      stockMinimo: Number(dto.stockMinimo ?? 5),
      disponible: Number(dto.stockActual ?? 0) > 0,
    };

    this.productoService.crear(payload).subscribe({
      next: (creado) => {
        this.guardando.set(false);
        this.productos.update((list) => [...list, creado]);
        this.cerrarModalProducto();
        this.nuevoProd.set(this.productoVacio());
        this.notif.mostrar(`Producto ${creado.nombre} agregado al catálogo.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'Error al crear producto.');
      },
    });
  }

  // Edición: el stock no se toma del formulario (pudo cambiar por ventas mientras el modal estaba abierto).
  // Se lee el producto fresco y se reenvía su stock y disponibilidad actuales; el stock se corrige con "Ajustar Stock".
  private actualizarProducto(id: number, dto: ProductoDTO): void {
    this.guardando.set(true);
    this.productoService.obtenerPorId(id).subscribe({
      next: (fresco) => {
        const payload: ProductoDTO = {
          categoriaId: Number(dto.categoriaId),
          nombre: dto.nombre.trim(),
          descripcion: dto.descripcion,
          imagenUrl: dto.imagenUrl,
          precioVenta: Number(dto.precioVenta),
          costoReferencial: Number(dto.costoReferencial ?? 0),
          stockActual: fresco.stockActual,
          requiresPreparation: dto.requiresPreparation,
          stockMinimo: Number(dto.stockMinimo ?? fresco.stockMinimo),
          // Se conserva la disponibilidad actual, salvo que no quede stock
          disponible: fresco.stockActual === 0 ? false : fresco.disponible,
        };
        this.productoService.actualizar(id, payload).subscribe({
          next: (actualizado) => {
            this.guardando.set(false);
            this.productos.update((list) => list.map((x) => (x.id === actualizado.id ? actualizado : x)));
            this.cerrarModalProducto();
            this.notif.mostrar(`Producto ${actualizado.nombre} actualizado.`);
          },
          error: (e) => {
            this.guardando.set(false);
            this.mostrarError(e, 'Error al actualizar el producto.');
          },
        });
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'No se pudo leer el producto para editarlo.');
      },
    });
  }

  // --- Categorías: crear, editar y activar/desactivar ---

  abrirModalNuevaCategoria(): void {
    this.categoriaEditandoId.set(null);
    this.formCategoria.set({ nombre: '', descripcion: '', estacion: 'BARRA' });
    this.modalCategoria.set(true);
  }

  abrirModalEditarCategoria(c: Categoria): void {
    this.categoriaEditandoId.set(c.id);
    this.formCategoria.set({ nombre: c.nombre, descripcion: c.descripcion ?? '', estacion: c.estacion ?? 'BARRA', activo: c.activo });
    this.modalCategoria.set(true);
  }

  guardarCategoria(): void {
    if (this.guardando()) return;
    const f = this.formCategoria();
    if (!f.nombre.trim()) {
      this.notif.mostrar('El nombre de la categoría es obligatorio.');
      return;
    }
    const id = this.categoriaEditandoId();
    const actual = id !== null ? this.categoriasTodas().find((c) => c.id === id) : undefined;
    const dto: CategoriaDTO = {
      nombre: f.nombre.trim(),
      descripcion: (f.descripcion ?? '').trim(),
      estacion: f.estacion ?? 'BARRA',
      // Siempre se envía el estado actual: el DTO del backend asume activo=true y reactivaría una categoría inactiva
      activo: actual ? actual.activo : true,
    };
    this.guardando.set(true);
    const peticion = id === null ? this.categoriaService.crear(dto) : this.categoriaService.actualizar(id, dto);
    peticion.subscribe({
      next: (c) => {
        this.guardando.set(false);
        this.modalCategoria.set(false);
        this.cargarCategorias();
        this.notif.mostrar(id === null ? `Categoría ${c.nombre} creada.` : `Categoría ${c.nombre} actualizada.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'No se pudo guardar la categoría.');
      },
    });
  }

  alternarEstadoCategoria(c: Categoria): void {
    if (this.guardando()) return;
    this.guardando.set(true);
    this.categoriaService.cambiarEstado(c.id, !c.activo).subscribe({
      next: () => {
        this.guardando.set(false);
        this.cargarCategorias();
        this.notif.mostrar(`Categoría ${c.nombre} ${c.activo ? 'desactivada' : 'activada'}.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'No se pudo cambiar el estado de la categoría.');
      },
    });
  }

  // La visibilidad en carta es independiente de las existencias.
  alternarDisponibilidad(p: Producto): void {
    if (this.guardando()) return;
    this.guardando.set(true);
    this.productoService.cambiarDisponibilidad(p.id, !p.disponible).subscribe({
      next: (actualizado) => {
        this.guardando.set(false);
        this.productos.update((list) => list.map((x) => (x.id === actualizado.id ? actualizado : x)));
        this.notif.mostrar(
          actualizado.disponible
            ? `${actualizado.nombre} habilitado en la carta.`
            : `${actualizado.nombre} desactivado en la carta.`
        );
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'No se pudo cambiar la disponibilidad.');
      },
    });
  }

  alternarPreparacion(p: Producto): void {
    if (this.guardando()) return;
    this.guardando.set(true);
    this.productoService.cambiarPreparacion(p.id, p.requiresPreparation === false).subscribe({
      next: (actualizado) => {
        this.productos.update((list) => list.map((x) => (x.id === actualizado.id ? actualizado : x)));
        this.guardando.set(false);
        this.notif.mostrar(`${actualizado.nombre}: preparación actualizada.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'No se pudo cambiar la preparación.');
      },
    });
  }

  // Ajustar stock físico puntual (+N o -N) con protección contra null/NaN
  confirmarAjusteStock(): void {
    const prod = this.productos().find(product => product.id === this.adjustingProductId());
    const delta = Number(this.deltaAjuste());
    if (!prod || this.guardando()) return;
    if (!Number.isInteger(delta) || delta === 0) {
      this.notif.mostrar('Ingresa un número entero distinto de 0 para ajustar el stock.');
      return;
    }
    if (prod.stockActual + delta < 0) {
      this.notif.mostrar(`El stock resultante no puede ser negativo (actual: ${prod.stockActual}).`);
      return;
    }

    this.guardando.set(true);
    this.productoService.ajustarStock(prod.id, delta).subscribe({
      next: (actualizado) => {
        this.guardando.set(false);
        this.productos.update((list) =>
          list.map((p) => (p.id === actualizado.id ? actualizado : p))
        );
        this.cancelAdjustment();
        this.notif.mostrar(`Stock de ${actualizado.nombre} actualizado a ${actualizado.stockActual} unidades.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'Error al ajustar stock.');
      },
    });
  }

  openPurchase(product?: Producto): void {
    this.purchaseProductSearch.set('');
    this.supplierSearch.set('');
    this.nuevaCompraProveedorId.set(this.proveedores().length === 1 ? this.proveedores()[0].id : 0);
    this.nuevaCompraFactura.set('');
    this.nuevaCompraItems.set([]);
    this.agregarItemCompra(product);
    this.modalCompra.set(true);
  }

  openWaste(product?: Producto): void {
    this.wasteProductSearch.set('');
    this.nuevaMerma.set({ productoId: product?.id ?? 0, cantidad: 1, motivo: 'ROTURA', observacion: '' });
    this.modalMerma.set(true);
  }

  purchaseSubtotal(item: ItemCompraRequest): number {
    const amount = item.cantidad * item.costoUnitario;
    return Number.isFinite(amount) && amount > 0 ? Math.round((amount + Number.EPSILON) * 100) / 100 : 0;
  }

  selectPurchaseProduct(index: number, productId: number): void {
    const product = this.productos().find(entry => entry.id === productId);
    this.actualizarItemCompra(index, { productoId: productId, costoUnitario: product?.costoReferencial ?? 0 });
  }

  actualizarItemCompra(index: number, cambios: Partial<ItemCompraRequest>): void {
    this.nuevaCompraItems.update((items) =>
      items.map((it, i) => (i === index ? { ...it, ...cambios } : it))
    );
  }

  agregarItemCompra(product?: Producto): void {
    this.nuevaCompraItems.update(items => [
      ...items, { productoId: product?.id ?? 0, cantidad: 1, costoUnitario: product?.costoReferencial ?? 0 },
    ]);
  }

  eliminarItemCompra(index: number): void {
    this.nuevaCompraItems.update((items) => items.filter((_, i) => i !== index));
  }

  confirmarRegistroCompra(): void {
    if (this.guardando()) return;
    if (!this.proveedores().some(supplier => supplier.id === this.nuevaCompraProveedorId()) ||
        !this.nuevaCompraFactura().trim() || this.nuevaCompraItems().length === 0) {
      this.notif.mostrar('Selecciona un proveedor e ingresa el comprobante y al menos un producto.');
      return;
    }
    const itemsLimpios = this.nuevaCompraItems().map((it) => ({
      productoId: Number(it.productoId),
      cantidad: Number(it.cantidad),
      costoUnitario: Number(it.costoUnitario),
    }));
    if (itemsLimpios.some((it) => !this.productos().some(product => product.id === it.productoId) ||
        !Number.isInteger(it.cantidad) || it.cantidad < 1 || !Number.isFinite(it.costoUnitario) || it.costoUnitario <= 0)) {
      this.notif.mostrar('Revisa las cantidades (>= 1) y costos unitarios (> 0) de la compra.');
      return;
    }

    const req: RegistrarCompraRequest = {
      proveedorId: this.nuevaCompraProveedorId(),
      numeroFactura: this.nuevaCompraFactura().trim(),
      items: itemsLimpios,
    };

    this.guardando.set(true);
    this.compraService.registrarCompra(req).subscribe({
      next: (compra) => {
        this.guardando.set(false);
        this.modalCompra.set(false);
        this.cargarDatosGenerales();
        this.notif.mostrar(`Compra ${compra.numeroFactura} registrada. Stock actualizado.`, 'exito');
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'Error al registrar compra.');
      },
    });
  }

  // Registrar baja de mercadería / merma
  confirmarRegistroMerma(): void {
    if (this.guardando()) return;
    const req = this.nuevaMerma();
    const cant = Number(req.cantidad);
    if (!req.productoId || !Number.isInteger(cant) || cant < 1) {
      this.notif.mostrar('Ingresa una cantidad entera mayor o igual a 1 para registrar la merma.');
      return;
    }

    const product = this.wasteProduct();
    if (!product || cant > product.stockActual) {
      this.notif.mostrar('La merma no puede superar las existencias del producto.', 'error');
      return;
    }

    this.guardando.set(true);
    this.compraService.registrarMerma({ ...req, cantidad: cant }).subscribe({
      next: (merma) => {
        this.guardando.set(false);
        this.modalMerma.set(false);
        this.cargarDatosGenerales();
        this.notif.mostrar(`Merma registrada: -${merma.cantidad} ${merma.producto.nombre} (${merma.motivo}).`, 'exito');
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'Error al registrar merma.');
      },
    });
  }

  // --- Proveedores: crear, editar y eliminar ---

  abrirModalNuevoProveedor(): void {
    this.proveedorEditandoId.set(null);
    this.nuevoProv.set({ rucDni: '', razonSocial: '', telefono: '', email: '', direccion: '', contactoNombre: '' });
    this.modalProveedor.set(true);
  }

  abrirModalEditarProveedor(pr: Proveedor): void {
    this.proveedorEditandoId.set(pr.id);
    this.nuevoProv.set({
      rucDni: pr.rucDni,
      razonSocial: pr.razonSocial,
      telefono: pr.telefono ?? '',
      email: pr.email ?? '',
      direccion: pr.direccion ?? '',
      contactoNombre: pr.contactoNombre ?? '',
    });
    this.modalProveedor.set(true);
  }

  // El backend responde 409 si el proveedor tiene compras registradas (se muestra su mensaje)
  eliminarProveedor(pr: Proveedor): void {
    if (this.guardando()) return;
    if (!confirm(`¿Eliminar al proveedor ${pr.razonSocial}? Esta acción no se puede deshacer.`)) return;
    this.guardando.set(true);
    this.proveedorService.eliminar(pr.id).subscribe({
      next: () => {
        this.guardando.set(false);
        this.proveedores.update((list) => list.filter((x) => x.id !== pr.id));
        if (this.nuevaCompraProveedorId() === pr.id && this.proveedores().length > 0) {
          this.nuevaCompraProveedorId.set(this.proveedores()[0].id);
        }
        this.notif.mostrar(`Proveedor ${pr.razonSocial} eliminado.`);
      },
      error: (e) => {
        this.guardando.set(false);
        this.mostrarError(e, 'No se pudo eliminar el proveedor.');
      },
    });
  }

  // Crear o actualizar proveedor
  guardarProveedor(): void {
    if (this.guardando()) return;
    const dto = this.nuevoProv();
    if (!dto.rucDni.trim() || !dto.razonSocial.trim()) {
      this.notif.mostrar('El RUC/DNI y la razón social son obligatorios.');
      return;
    }

    const editandoId = this.proveedorEditandoId();
    const payload = { ...dto, rucDni: dto.rucDni.trim(), razonSocial: dto.razonSocial.trim() };
    this.guardando.set(true);
    const peticion =
      editandoId === null ? this.proveedorService.crear(payload) : this.proveedorService.actualizar(editandoId, payload);
    peticion
      .subscribe({
        next: (creado) => {
          this.guardando.set(false);
          if (editandoId === null) {
            this.proveedores.update((list) => [...list, creado]);
          } else {
            this.proveedores.update((list) => list.map((x) => (x.id === creado.id ? creado : x)));
          }
          if (this.proveedores().length === 1) {
            this.nuevaCompraProveedorId.set(creado.id);
          }
          this.modalProveedor.set(false);
          this.proveedorEditandoId.set(null);
          this.nuevoProv.set({ rucDni: '', razonSocial: '', telefono: '', email: '', direccion: '', contactoNombre: '' });
          this.notif.mostrar(
            editandoId === null ? `Proveedor ${creado.razonSocial} registrado.` : `Proveedor ${creado.razonSocial} actualizado.`
          );
        },
        error: (e) => {
          this.guardando.set(false);
          this.mostrarError(e, 'Error al registrar proveedor.');
        },
      });
  }
}

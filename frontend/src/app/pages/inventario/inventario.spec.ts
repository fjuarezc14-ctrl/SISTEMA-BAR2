import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { Categoria } from '../../models/categoria.model';
import { Producto } from '../../models/producto.model';
import { CategoriaService } from '../../services/categoria.service';
import { CompraService } from '../../services/compra.service';
import { ProductoService } from '../../services/producto.service';
import { ProveedorService } from '../../services/proveedor.service';
import { Inventario } from './inventario';

const drinks: Categoria = { id: 1, nombre: 'Cócteles', activo: true };
const products: Producto[] = [
  { id: 1, nombre: 'Pisco', categoria: drinks, precioVenta: 12, costoReferencial: 3, stockActual: 10, stockMinimo: 2, disponible: false },
  { id: 2, nombre: 'Ron', categoria: drinks, precioVenta: 12, costoReferencial: 2, stockActual: 2, stockMinimo: 2, disponible: true },
  { id: 3, nombre: 'Agua', categoria: { ...drinks, id: 2, nombre: 'Sin alcohol' }, precioVenta: 6, stockActual: 0, stockMinimo: 2, disponible: true },
];

describe('Inventario', () => {
  function setup() {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ seccion: 'stock' })) } },
        { provide: ProductoService, useValue: {
          listarTodos: () => of(products),
          actualizar: vi.fn(() => of({ ...products[0], nombre: 'Pisco peruano', stockActual: 7, disponible: true })),
          cambiarPreparacion: vi.fn((id: number, requiresPreparation: boolean) =>
            of({ ...products.find(product => product.id === id)!, requiresPreparation })),
        } },
        { provide: CategoriaService, useValue: { listarActivas: () => of([drinks]), listarTodas: () => of([drinks]) } },
        { provide: CompraService, useValue: { listarCompras: () => of([]), listarMermas: () => of([]) } },
        { provide: ProveedorService, useValue: { listarTodos: () => of([]) } },
      ],
    });
    const fixture = TestBed.createComponent(Inventario);
    fixture.detectChanges();
    return fixture;
  }

  it('combina la búsqueda por categoría con el semáforo sin confundir carta y stock', () => {
    const { componentInstance: page } = setup();
    expect(page.stockSummary()).toEqual({ total: 3, low: 1, out: 1, available: 1, value: 34 });
    page.filtroStock.set('cocteles');
    page.selectStockFilter('low');
    expect(page.productosFiltrados().map(product => product.id)).toEqual([2]);
    page.selectStockFilter('out');
    expect(page.productosFiltrados()).toEqual([]);
    page.filtroStock.set('');
    page.selectStockFilter('category');
    page.categoryFilter.set(2);
    expect(page.productosFiltrados().map(product => product.id)).toEqual([3]);
  });

  it('editar el nombre conserva el stock y la disponibilidad vigentes en el servidor', () => {
    const page = setup().componentInstance;
    page.abrirModalEditarProducto(products[0]);
    page.nuevoProd.update(p => ({ ...p, nombre: 'Pisco peruano' }));
    page.guardarProducto();
    const [[id, payload]] = vi.mocked(TestBed.inject(ProductoService).actualizar).mock.calls;
    expect(id).toBe(products[0].id);
    expect(payload).not.toHaveProperty('stockActual');
    expect(payload).not.toHaveProperty('disponible');
    expect(page.productos()[0]).toMatchObject({ nombre: 'Pisco peruano', stockActual: 7, disponible: true });
  });

  it('abre una compra desde la fila, conserva el producto y recalcula el total', () => {
    const fixture = setup();
    const button = [...fixture.nativeElement.querySelectorAll('tbody tr:first-child button') as NodeListOf<HTMLButtonElement>]
      .find(candidate => candidate.textContent.trim() === 'Compra');
    expect(button).toBeDefined();
    button!.click();
    const page = fixture.componentInstance;
    expect(page.modalCompra()).toBe(true);
    expect(page.nuevaCompraItems()).toEqual([{ productoId: 1, cantidad: 1, costoUnitario: 3 }]);
    page.actualizarItemCompra(0, { cantidad: 4, costoUnitario: 2.15 });
    expect(page.purchaseTotal()).toBe(8.6);
    page.openWaste(products[1]);
    expect(page.nuevaMerma().productoId).toBe(2);
  });

  it('cambia la preparación desde la fila sin cambiar el stock ni la disponibilidad', () => {
    const fixture = setup();
    const toggle: HTMLButtonElement = fixture.nativeElement.querySelector(
      'button[role="switch"][aria-label*="preparación en barra/cocina: Pisco"]',
    );
    expect(toggle.getAttribute('aria-checked')).toBe('true');
    toggle.click();
    fixture.detectChanges();
    expect(TestBed.inject(ProductoService).cambiarPreparacion).toHaveBeenCalledWith(1, false);
    expect(toggle.getAttribute('aria-checked')).toBe('false');
    expect(fixture.componentInstance.productos()[0]).toMatchObject({
      stockActual: 10, disponible: false, requiresPreparation: false,
    });
  });
});

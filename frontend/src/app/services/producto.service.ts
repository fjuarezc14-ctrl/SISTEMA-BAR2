import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { Producto, ProductoDTO } from '../models/producto.model';

@Injectable({
  providedIn: 'root'
})
export class ProductoService {
  private http = inject(HttpClient);
  private api = `${environment.apiUrl}/v1/productos`;

  // 1. Listar todos los productos (para inventario y administración)
  listarTodos(): Observable<Producto[]> {
    return this.http.get<Producto[]>(this.api);
  }

  // 2. Listar productos disponibles (para comanderas y carta digital)
  listarDisponibles(): Observable<Producto[]> {
    return this.http.get<Producto[]>(`${this.api}/disponibles`);
  }

  // 3. Listar productos disponibles filtrados por categoría (filtro táctil)
  listarPorCategoria(categoriaId: number): Observable<Producto[]> {
    return this.http.get<Producto[]>(`${this.api}/categoria/${categoriaId}`);
  }

  // 4. Búsqueda rápida por nombre (autocompletado en comanderas)
  buscarPorNombre(filtro: string): Observable<Producto[]> {
    const params = new HttpParams().set('filtro', filtro);
    return this.http.get<Producto[]>(`${this.api}/buscar`, { params });
  }

  // 5. Alerta dinámica de stock bajo (stockActual <= stockMinimo)
  obtenerProductosConStockBajo(): Observable<Producto[]> {
    return this.http.get<Producto[]>(`${this.api}/stock-bajo`);
  }

  // 6. Obtener producto puntual por ID
  obtenerPorId(id: number): Observable<Producto> {
    return this.http.get<Producto>(`${this.api}/${id}`);
  }

  // 7. Crear nuevo producto en la carta (solo Administrador)
  crear(dto: ProductoDTO): Observable<Producto> {
    return this.http.post<Producto>(this.api, dto);
  }

  // 8. Actualizar precios, umbral de alerta o datos del producto (solo Administrador)
  actualizar(id: number, dto: ProductoDTO): Observable<Producto> {
    return this.http.put<Producto>(`${this.api}/${id}`, dto);
  }

  // 9. Bloqueo o activación rápida de disponibilidad ("Agotado en barra", Admin o Bartender)
  cambiarDisponibilidad(id: number, disponible: boolean): Observable<Producto> {
    const params = new HttpParams().set('disponible', disponible.toString());
    return this.http.patch<Producto>(`${this.api}/${id}/disponibilidad`, null, { params });
  }

  cambiarPreparacion(id: number, requierePreparacion: boolean): Observable<Producto> {
    const params = new HttpParams().set('requierePreparacion', requierePreparacion);
    return this.http.patch<Producto>(`${this.api}/${id}/preparacion`, null, { params });
  }

  // 10. Ajuste manual de stock por diferencia de inventario (+N o -N, solo Administrador)
  ajustarStock(id: number, delta: number): Observable<Producto> {
    const params = new HttpParams().set('delta', delta.toString());
    return this.http.patch<Producto>(`${this.api}/${id}/ajustar-stock`, null, { params });
  }
}

import { Categoria } from './categoria.model';

export interface Producto {
  preparadoPorReceta?: boolean;
  soloInsumo?: boolean;
  id: number;
  categoria: Categoria;
  nombre: string;
  descripcion?: string;
  imagenUrl?: string;
  precioVenta: number;
  costoReferencial?: number;
  stockActual: number;
  stockMinimo: number;
  disponible: boolean;
  requiresPreparation?: boolean | null;
}

export interface ProductoDTO {
  id?: number;
  categoriaId: number;
  categoriaNombre?: string;
  nombre: string;
  descripcion?: string;
  imagenUrl?: string;
  precioVenta: number;
  costoReferencial?: number;
  stockActual?: number;
  stockMinimo?: number;
  disponible?: boolean;
  requiresPreparation?: boolean | null;
}
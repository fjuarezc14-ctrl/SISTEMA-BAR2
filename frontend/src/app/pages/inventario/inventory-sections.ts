export const SECCIONES_INVENTARIO = ['stock', 'categorias', 'compras', 'mermas', 'proveedores'] as const;
export type SeccionInventario = (typeof SECCIONES_INVENTARIO)[number];

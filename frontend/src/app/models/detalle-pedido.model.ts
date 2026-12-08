import { Producto } from './producto.model';

export type EstadoPreparacion =
  | 'HOLD'
  | 'PENDIENTE'
  | 'EN_PREPARACION'
  | 'LISTO'
  | 'RECOGIDO'
  | 'ENTREGADO'
  | 'ANULADO';

export interface ItemPedidoRequest {
  productoId: number;
  cantidad: number;
  notasPreparacion?: string;
}

export interface CambiarEstadoDetalleRequest {
  estadoPreparacion: EstadoPreparacion | string;
}

export interface AnularItemRequest {
  motivo: string;
  pinAdmin: string;
}

export interface DetallePedido {
  requiresPreparation?: boolean | null;
  id: number;
  producto: Producto;
  cantidad: number;
  precioUnitario: number;
  subtotal: number;
  notasPreparacion?: string;
  estadoPreparacion: EstadoPreparacion | string;
  fechaHoraEnvio: string;
  // Origen del ticket (expuesto por el backend para el KDS de barra y tablero de servicio)
  pedidoId?: number | null;
  tipoPedido?: string | null;
  mesaId?: number | null;
  mesaNumero?: string | null;
  tableSessionId?: number | null;
  waiterId?: number | null;
  waiterName?: string | null;
  // Estado de la comanda padre (PAGADO en ventas directas de mostrador)
  pedidoEstado?: string | null;
  referenciaCliente?: string | null;
  estacion?: 'BARRA' | 'COCINA' | string | null;
}

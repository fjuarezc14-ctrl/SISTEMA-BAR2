import { Mesa } from './mesa.model';
import { DetallePedido, ItemPedidoRequest } from './detalle-pedido.model';
import { Usuario } from './usuario.model';

export type EstadoPedido = 'PENDIENTE' | 'EN_PREPARACION' | 'LISTO' | 'ENTREGADO' | 'PAGADO' | 'ANULADO';

export interface CrearPedidoRequest {
  mesaId?: number | null;
  tipoPedido?: 'MESA' | 'VENTA_RAPIDA' | string;
  numeroComensales?: number;
  // Obligatoria en la UI para pedidos sin mesa (ej. "Barra - Carlos")
  referenciaCliente?: string | null;
  items: ItemPedidoRequest[];
}

export interface Pedido {
  id: number;
  mesa?: Mesa | null;
  usuario: Pick<Usuario, 'id' | 'nombreCompleto' | 'username'> | Usuario;
  fechaHoraApertura: string;
  tipoPedido: string;
  numeroComensales: number;
  estado: EstadoPedido | string;
  reservationCredit?: number;
  totalAcumulado: number;
  referenciaCliente?: string | null;
  detalles: DetallePedido[];
}

export type { DetallePedido, ItemPedidoRequest };

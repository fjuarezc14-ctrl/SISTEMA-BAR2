import { Pedido } from './pedido.model';
import { ItemPedidoRequest } from './detalle-pedido.model';
import { Pago, ItemPagoRequest } from './pago.model';
import { DetalleVenta } from './detalle-venta.model';

export type TipoComprobante = 'BOLETA' | 'TICKET_VENTA' | 'FACTURA';

export interface CobrarVentaRequest {
  pedidoId?: number | null;
  tipoComprobante?: TipoComprobante | string;
  pagos: ItemPagoRequest[];
  itemsDirectos?: ItemPedidoRequest[];
  // Referencia para Barra en ventas directas de mostrador (por defecto "Mostrador")
  referenciaCliente?: string | null;
  // Cliente: DNI y nombre en boleta (obligatorio desde S/ 700); RUC, razón social y dirección en factura
  documentoCliente?: string | null;
  nombreCliente?: string | null;
  direccionCliente?: string | null;
}

// Cuerpo de POST /ventas/{id}/anular (mismo formato que la anulación de ítems)
export interface AnularVentaRequest {
  motivo: string;
  pinAdmin: string;
}

export interface Venta {
  id: number;
  cashShiftId?: number | null;
  pedido?: Pedido;
  serieComprobante: string;
  numeroComprobante: string;
  tipoComprobante: TipoComprobante | string;
  fechaHoraEmision: string;
  subtotal: number;
  igv: number;
  totalVenta: number;
  estado: string;
  detalles: DetalleVenta[];
  pagos: Pago[];
  tipoDocumentoCliente?: 'DNI' | 'RUC' | string | null;
  numeroDocumentoCliente?: string | null;
  nombreCliente?: string | null;
  direccionCliente?: string | null;
  motivoAnulacion?: string | null;
  fechaHoraAnulacion?: string | null;
  anuladaPor?: { username: string; nombreCompleto?: string } | null;
  comprobante?: string;
}

// Nombre legible del comprobante para pantallas e impresión
export function etiquetaComprobante(tipo: string | null | undefined): string {
  switch (tipo) {
    case 'BOLETA': return 'Boleta de Venta Electrónica';
    case 'FACTURA': return 'Factura Electrónica';
    case 'TICKET_VENTA': return 'Ticket de Venta';
    default: return tipo ?? '';
  }
}

export type { Pago, ItemPagoRequest, DetalleVenta };

export interface Mesa {
  id: number;
  numeroMesa: string;
  capacidad: number;
  estado: 'LIBRE' | 'OCUPADA' | 'PIDIENDO_CUENTA' | string;
  qrToken?: string;
  qrEnabled?: boolean;
}

export interface MesaDTO {
  id?: number;
  numeroMesa: string;
  capacidad: number;
  estado?: string;
}

export interface AbrirMesaRequest {
  numeroComensales: number;
}
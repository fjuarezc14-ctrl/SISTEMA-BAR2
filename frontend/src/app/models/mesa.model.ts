export interface Mesa {
  id: number;
  numeroMesa: string;
  capacidad: number;
  capacidadMaxima?: number | null;
  zoneName?: string | null;
  reservable?: boolean | null;
  estado: 'LIBRE' | 'OCUPADA' | 'PIDIENDO_CUENTA' | string;
  qrToken?: string;
  qrEnabled?: boolean;
}

export interface MesaDTO {
  id?: number;
  numeroMesa: string;
  capacidad: number;
  capacidadMaxima?: number | null;
  zoneName?: string | null;
  reservable?: boolean | null;
  estado?: string;
}

export interface AbrirMesaRequest {
  numeroComensales: number;
}
export interface Usuario {
  id: number;
  nombreCompleto: string;
  username: string;
  pin?: string;
  tienePin?: boolean;
  rol: 'ROLE_ADMIN' | 'ROLE_MESERO' | 'ROLE_BARTENDER' | 'ROLE_CAJERO' | string;
  activo: boolean;
  fechaCreacion: string;
  modulosPermitidos?: string[];
}

export interface UsuarioDTO {
  id?: number;
  nombreCompleto: string;
  username: string;
  password?: string;
  pin?: string;
  rol: string;
  activo?: boolean;
  modulosPermitidos?: string[];
}

export interface PinLoginRequest {
  pin: string;
}
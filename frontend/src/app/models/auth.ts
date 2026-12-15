// ng generate interface models/auth

// Cuerpo de POST /api/auth/login (LoginRequest del backend)
export interface LoginRequest {
  username: string;
  password: string;
}

// Respuesta de login (AuthResponse del backend); rol: 'ROLE_ADMIN' | 'ROLE_USER'
export interface AuthResponse {
  token: string;
  tokenType: string;
  username: string;
  rol: string;
  modulosPermitidos?: string[];
}

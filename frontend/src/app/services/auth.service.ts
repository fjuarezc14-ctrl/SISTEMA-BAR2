import { HttpClient } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthResponse } from '../models/auth';
import { PinLoginRequest } from '../models/usuario.model';

const CLAVE = 'sesion';

@Injectable({
  providedIn: 'root'
})
export class AuthService {
  private http = inject(HttpClient);
  private _sesion = signal<AuthResponse | null>(this.leer());

  readonly sesion = this._sesion.asReadonly();

  readonly logueado = computed(() => this._sesion() !== null);

  readonly rolActual = computed(() => this._sesion()?.rol ?? null);

  readonly esAdmin = computed(() => this._sesion()?.rol === 'ROLE_ADMIN');
  readonly esBartender = computed(() => this._sesion()?.rol === 'ROLE_BARTENDER');
  readonly esMesero = computed(() => this._sesion()?.rol === 'ROLE_MESERO');
  readonly esCajero = computed(() => this._sesion()?.rol === 'ROLE_CAJERO');
  readonly esHost = computed(() => this._sesion()?.rol === 'ROLE_HOST');

  // Módulos por defecto según el rol cuando el usuario no tiene permisos personalizados
  static modulosPorDefectoDeRol(rol: string | null): string[] {
    switch (rol) {
      case 'ROLE_ADMIN':
        return ['DASHBOARD', 'REPORTES', 'SERVICIO', 'MESAS', 'PEDIDOS', 'BARRA', 'CAJA', 'PUERTA', 'INVENTARIO', 'USUARIOS', 'CONFIGURACION'];
      case 'ROLE_MESERO':
        return ['SERVICIO', 'MESAS', 'PEDIDOS'];
      case 'ROLE_BARTENDER':
        return ['BARRA'];
      case 'ROLE_CAJERO':
        return ['MESAS', 'PEDIDOS', 'CAJA', 'PUERTA'];
      case 'ROLE_HOST':
        return ['PUERTA'];
      default:
        return [];
    }
  }

  tieneModulo(modulo: string): boolean {
    if (this.esAdmin()) return true;
    const custom = this._sesion()?.modulosPermitidos;
    if (custom && custom.length > 0) {
      return custom.includes(modulo);
    }
    return AuthService.modulosPorDefectoDeRol(this.rolActual()).includes(modulo);
  }

  // Estación de trabajo de cada rol: a dónde aterriza tras el login y a dónde vuelve si entra a una ruta prohibida.
  // Debe ser una ruta que el propio rol pueda abrir (si no, los guards entrarían en bucle).
  rutaInicialPorRol(): string {
    switch (this.rolActual()) {
      case 'ROLE_ADMIN':
        return '/dashboard';
      case 'ROLE_MESERO':
        return '/servicio';
      case 'ROLE_BARTENDER':
        return '/barra';
      case 'ROLE_CAJERO':
        return '/caja';
      case 'ROLE_HOST':
        return '/puerta';
      default:
        return '/login';
    }
  }

  // Espejo de los guards de app.routes.ts: evita mandar a un returnUrl que el rol no puede abrir
  puedeAccederARuta(url: string): boolean {
    const base = url.split('?')[0].split('#')[0];
    if (['/mi-turno', '/mi-turno/', '/mozo/turno', '/mozo/turno/', '/caja/mi-turno', '/caja/mi-turno/'].includes(base)) {
      return this.esMesero() || this.esAdmin();
    }
    if (this.esAdmin()) return true;
    if (base === '/servicio' || base === '/servicio/' || base.startsWith('/mesas') || base.startsWith('/comandas') || base.startsWith('/caja/pedidos')) {
      return this.esMesero() || this.esCajero();
    }
    if (base.startsWith('/barra')) return this.esBartender();
    if (base.startsWith('/puerta')) return this.esHost() || this.esCajero();
    // El Consolidado Multicaja es exclusivo del Administrador (ya resuelto arriba)
    if (base.startsWith('/caja/consolidated')) return false;
    if (base === '/caja' || base === '/caja/') return this.esCajero() || this.esMesero();
    if (base.startsWith('/caja')) return this.esCajero();
    return false;
  }

  // POST /api/auth/login (Login tradicional con usuario y contraseña)
  login(username: string, password: string): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${environment.apiUrl}/auth/login`, { username, password })
      .pipe(tap((r) => this.guardar(r)));
  }

  // POST /api/auth/pin-login (Login táctil para personal del bar con PIN de 4 dígitos)
  pinLogin(pin: string): Observable<AuthResponse> {
    const req: PinLoginRequest = { pin };
    return this.http
      .post<AuthResponse>(`${environment.apiUrl}/auth/pin-login`, req)
      .pipe(tap((r) => this.guardar(r)));
  }

  // SEMANA 9: true si hay sesión con JWT sin vencer; si venció, la cierra
  sesionVigente(): boolean {
    const t = this.token();
    if (!t) return false;
    if (this.vencido(t)) {
      this.logout();
      return false;
    }
    return true;
  }

  // Borra la sesión del signal y de localStorage
  logout(): void {
    this._sesion.set(null);
    try {
      localStorage.removeItem(CLAVE);
    } catch {}
  }

  // Devuelve el JWT actual o null
  token(): string | null {
    return this._sesion()?.token ?? null;
  }

  // Persiste la sesión en memoria y en localStorage
  private guardar(r: AuthResponse): void {
    this._sesion.set(r);
    try {
      localStorage.setItem(CLAVE, JSON.stringify(r));
    } catch {}
  }

  // SEMANA 9: lee el claim exp (segundos) del payload del JWT; sin exp o ilegible se trata como vencido
  private vencido(token: string): boolean {
    try {
      const parts = token.split('.');
      if (parts.length < 2) return true;
      let base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
      while (base64.length % 4 !== 0) {
        base64 += '=';
      }
      const jsonStr = decodeURIComponent(
        atob(base64)
          .split('')
          .map((c) => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2))
          .join('')
      );
      const payload = JSON.parse(jsonStr);
      return typeof payload.exp !== 'number' || payload.exp * 1000 <= Date.now();
    } catch {
      return true;
    }
  }

  // Recupera la sesión guardada al recargar la página; descarta un JWT ya vencido
  private leer(): AuthResponse | null {
    try {
      const txt = localStorage.getItem(CLAVE);
      const r = txt ? (JSON.parse(txt) as AuthResponse) : null;
      return r && !this.vencido(r.token) ? r : null;
    } catch {
      return null;
    }
  }
}

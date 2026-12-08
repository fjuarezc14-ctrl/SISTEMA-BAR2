import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { ActivatedRouteSnapshot, provideRouter, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { AuthService } from '../services/auth.service';
import { adminGuard } from './admin-guard';
import { authGuard } from './auth-guard';
import { roleGuard } from './role-guard';
import { routes } from '../app.routes';
import { seccionValida } from './seccion-guard';
import { UrlSegment } from '@angular/router';

// JWT de prueba sin firma válida: el frontend solo lee el claim exp
function jwtVigente(): string {
  const b64 = (o: object) => btoa(JSON.stringify(o)).replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_');
  return `${b64({ alg: 'HS256' })}.${b64({ sub: 'x', exp: Math.floor(Date.now() / 1000) + 3600 })}.firma`;
}

// Misma protección que app.routes.ts
const RUTAS: Record<string, any[]> = {
  '/dashboard': [authGuard, adminGuard],
  '/servicio': routes.find(route => route.path === 'servicio')!.canActivate ?? [],
  '/mesas': [roleGuard(['ROLE_ADMIN', 'ROLE_MESERO', 'ROLE_CAJERO'])],
  '/barra': [roleGuard(['ROLE_ADMIN', 'ROLE_BARTENDER'])],
  '/puerta': [roleGuard(['ROLE_ADMIN', 'ROLE_HOST', 'ROLE_CAJERO'])],
  '/caja': [roleGuard(['ROLE_ADMIN', 'ROLE_CAJERO', 'ROLE_MESERO'])],
  // Sub-vistas de Caja: heredan el guard de la ruta padre
  '/caja/pedidos': [roleGuard(['ROLE_ADMIN', 'ROLE_MESERO', 'ROLE_CAJERO'])],
  '/caja/mi-turno': [roleGuard(['ROLE_ADMIN', 'ROLE_MESERO'])],
  '/caja/comprobantes': [roleGuard(['ROLE_ADMIN', 'ROLE_CAJERO'])],
  '/caja/turnos': [roleGuard(['ROLE_ADMIN', 'ROLE_CAJERO'])],
  // Consolidado Multicaja: guard del padre + guard propio de Administrador
  '/caja/consolidated': [roleGuard(['ROLE_ADMIN', 'ROLE_CAJERO']), adminGuard],
  '/inventario': [authGuard, adminGuard],
  '/usuarios': [authGuard, adminGuard],
  // Pestañas con dirección propia: heredan los guards de la ruta padre
  '/inventario/compras': [authGuard, adminGuard],
  '/usuarios/anulaciones': [authGuard, adminGuard],
  '/settings/cash-registers': [authGuard, adminGuard],
  '/settings/payment-methods': [authGuard, adminGuard],
};

const INICIO: Record<string, string> = {
  ROLE_ADMIN: '/dashboard',
  ROLE_MESERO: '/servicio',
  ROLE_BARTENDER: '/barra',
  ROLE_CAJERO: '/caja',
  ROLE_HOST: '/puerta',
};

describe('navegación por rol', () => {
  function iniciarComo(rol: string | null): { auth: AuthService; router: Router } {
    localStorage.clear();
    if (rol) {
      localStorage.setItem('sesion', JSON.stringify({ token: jwtVigente(), tokenType: 'Bearer', username: 'u', rol }));
    }
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient()] });
    return { auth: TestBed.inject(AuthService), router: TestBed.inject(Router) };
  }

  // Ejecuta los guards de una ruta en orden; devuelve true o la URL a la que redirigen
  function evaluar(router: Router, url: string): true | string {
    for (const guard of RUTAS[url]) {
      const r = TestBed.runInInjectionContext(() =>
        guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
      );
      if (r instanceof UrlTree) return router.serializeUrl(r);
      if (r !== true) throw new Error('Guard con resultado inesperado');
    }
    return true;
  }

  afterEach(() => localStorage.clear());

  for (const rol of Object.keys(INICIO)) {
    it(`${rol}: aterriza en ${INICIO[rol]} y nunca entra en bucle`, () => {
      const { auth, router } = iniciarComo(rol);
      expect(auth.rutaInicialPorRol()).toBe(INICIO[rol]);
      // Su estación de trabajo siempre es accesible
      expect(evaluar(router, INICIO[rol])).toBe(true);

      for (const url of Object.keys(RUTAS)) {
        const r = evaluar(router, url);
        // puedeAccederARuta debe coincidir con los guards reales
        expect(auth.puedeAccederARuta(url)).toBe(r === true);
        if (r !== true) {
          // Una ruta prohibida redirige a la estación del rol, que a su vez es accesible (sin bucle)
          expect(r).toBe(INICIO[rol]);
          expect(evaluar(router, r)).toBe(true);
        }
      }
    });
  }

  it('carga el turno de mozo y pedidos de forma diferida dentro de Caja', () => {
    const caja = routes.find(route => route.path === 'caja')!;
    expect(caja.children?.find(route => route.path === 'mi-turno')?.loadComponent).toBeDefined();
    expect(caja.children?.find(route => route.path === 'pedidos')?.loadComponent).toBeDefined();
    for (const role of Object.keys(INICIO)) {
      const { auth, router } = iniciarComo(role);
      expect(evaluar(router, '/caja/mi-turno') === true).toBe(role === 'ROLE_MESERO' || role === 'ROLE_ADMIN');
      expect(auth.puedeAccederARuta('/caja/mi-turno?origen=mesas')).toBe(role === 'ROLE_MESERO' || role === 'ROLE_ADMIN');
    }
  });

  it('solo el Administrador puede abrir el Panel Ejecutivo', () => {
    for (const rol of Object.keys(INICIO)) {
      const { router } = iniciarComo(rol);
      expect(evaluar(router, '/dashboard') === true).toBe(rol === 'ROLE_ADMIN');
    }
  });

  it('sin sesión, toda ruta protegida va al login con returnUrl', () => {
    const { auth, router } = iniciarComo(null);
    expect(auth.rutaInicialPorRol()).toBe('/login');
    for (const url of Object.keys(RUTAS)) {
      expect(evaluar(router, url)).toBe(`/login?returnUrl=${encodeURIComponent(url)}`);
    }
  });

  it('puedeAccederARuta ignora query params', () => {
    const { auth } = iniciarComo('ROLE_MESERO');
    expect(auth.puedeAccederARuta('/caja/pedidos?mesaId=3')).toBe(true);
    expect(auth.puedeAccederARuta('/comandas?mesaId=3')).toBe(true);
    expect(auth.puedeAccederARuta('/caja?mesaId=3')).toBe(true);
  });

  it('Caja usa rutas hijas protegidas por el guard del padre', () => {
    const caja = routes.find((r) => r.path === 'caja')!;
    expect(caja.canActivate?.length).toBe(1);
    expect((caja.children ?? []).map((c) => c.path)).toEqual(['', 'pedidos', 'mi-turno', 'comprobantes', 'turnos', 'consolidated']);
    // El cobro directo es accesible al mesero; las vistas de caja física y turno tienen permisos propios.
    const conGuard = (caja.children ?? []).filter((c) => c.canActivate);
    expect(conGuard.map((c) => c.path)).toEqual(['pedidos', 'mi-turno', 'comprobantes', 'turnos', 'consolidated']);
    expect(conGuard.find(route => route.path === 'consolidated')?.canActivate).toEqual([adminGuard]);
  });

  it('Inventario y Personal: cada pestaña tiene URL propia y una sección desconocida vuelve a la primera', () => {
    for (const [pagina, porDefecto] of [['inventario', 'stock'], ['usuarios', 'personal']]) {
      const r = routes.find((x) => x.path === pagina)!;
      expect(r.canActivate?.length).toBe(2);
      const hijas = r.children ?? [];
      expect(hijas[0].path).toBe(':seccion');
      expect(hijas[0].canMatch?.length).toBe(1);
      expect(hijas[1]).toEqual({ path: '**', redirectTo: porDefecto });
    }
  });

  it('seccionValida solo acepta secciones conocidas de un segmento', () => {
    const guard = seccionValida(['stock', 'compras']);
    const seg = (...p: string[]) => p.map((x) => new UrlSegment(x, {}));
    expect(guard({} as any, seg('compras'), {} as any)).toBe(true);
    expect(guard({} as any, seg('inventada'), {} as any)).toBe(false);
    expect(guard({} as any, seg('stock', 'extra'), {} as any)).toBe(false);
  });
});

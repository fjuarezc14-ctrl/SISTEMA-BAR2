import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from './auth.service';

function makeJwt(expOffsetSec: number): string {
  const header = btoa(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const payload = btoa(JSON.stringify({ sub: 'admin', exp: Math.floor(Date.now() / 1000) + expOffsetSec }));
  return `${header}.${payload}.sig`;
}

describe('AuthService (QA Fase 3)', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    localStorage.clear();
  });

  it('reconoce token vigente vs expirado y calcula ruta inicial por rol', () => {
    expect(service.sesionVigente()).toBe(false);
    localStorage.setItem('sesion', JSON.stringify({
      token: makeJwt(-60),
      username: 'u1',
      nombreCompleto: 'U1',
      rol: 'ROLE_ADMIN',
    }));
    // Recrear instancia leyendo localStorage expirado
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const s2 = TestBed.inject(AuthService);
    expect(s2.sesionVigente()).toBe(false);

    localStorage.setItem('sesion', JSON.stringify({
      token: makeJwt(3600),
      username: 'b1',
      nombreCompleto: 'Bartender',
      rol: 'ROLE_BARTENDER',
    }));
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const s3 = TestBed.inject(AuthService);
    expect(s3.sesionVigente()).toBe(true);
    expect(s3.esBartender()).toBe(true);
    expect(s3.rutaInicialPorRol()).toBe('/barra');
  });

  it('respeta modulosPermitidos cuando está definido y deniega rutas no autorizadas', () => {
    localStorage.setItem('sesion', JSON.stringify({
      token: makeJwt(3600),
      username: 'm1',
      nombreCompleto: 'Mesero Restringido',
      rol: 'ROLE_MESERO',
      modulosPermitidos: ['MESAS'],
    }));
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const s = TestBed.inject(AuthService);
    expect(s.tieneModulo('MESAS')).toBe(true);
    expect(s.tieneModulo('CAJA')).toBe(false);
    expect(s.puedeAccederARuta('/dashboard')).toBe(false);
  });
});

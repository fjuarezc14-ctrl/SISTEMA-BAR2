import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { SecureImageService } from './secure-image.service';

describe('SecureImageService (QA Fase 3)', () => {
  let service: SecureImageService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(SecureImageService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('rechaza rutas fuera de /api/ para evitar fugas de JWT o SSRF', () => {
    expect(() => service.toApiUrl('https://evil.example/a.png')).toThrow('Ruta de imagen no permitida');
    expect(() => service.toApiUrl('/uploads/x.png')).toThrow('Ruta de imagen no permitida');
    expect(service.toApiUrl('/api/v1/files/payment-receipts/abc.png')).toBe(
      `${environment.apiUrl}/v1/files/payment-receipts/abc.png`,
    );
  });

  it('descarga blob y revoca Object URL', () => {
    const revokeSpy = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});
    const createSpy = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:qa-url');
    let result = '';
    service.loadObjectUrl('/api/v1/files/reservation-receipts/1').subscribe((u) => (result = u));
    const req = httpMock.expectOne(`${environment.apiUrl}/v1/files/reservation-receipts/1`);
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['img'], { type: 'image/png' }));
    expect(result).toBe('blob:qa-url');
    service.revoke(result);
    expect(revokeSpy).toHaveBeenCalledWith('blob:qa-url');
    createSpy.mockRestore();
    revokeSpy.mockRestore();
  });
});

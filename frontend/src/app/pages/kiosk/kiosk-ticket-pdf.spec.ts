import { downloadSessionAccountPdf } from './kiosk-ticket-pdf';

describe('KioskTicketPdf (QA Fase 3)', () => {
  it('no descarga nada si la lista de órdenes está vacía', () => {
    const createSpy = vi.spyOn(URL, 'createObjectURL');
    downloadSessionAccountPdf([], 'Pista 01', null);
    expect(createSpy).not.toHaveBeenCalled();
    createSpy.mockRestore();
  });

  it('genera un PDF %PDF-1.4 válido para órdenes pagadas acumulativas', async () => {
    let capturedBlob: Blob | null = null;
    const createSpy = vi.spyOn(URL, 'createObjectURL').mockImplementation((obj: Blob | MediaSource) => {
      capturedBlob = obj as Blob;
      return 'blob:pdf-qa';
    });
    const revokeSpy = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});

    downloadSessionAccountPdf(
      [
        {
          qrOrderId: 1,
          pedidoId: 10,
          createdAt: '2026-12-18T22:00:00',
          paymentMode: 'CASH',
          status: 'VERIFIED_AND_SETTLED',
          total: 56,
          assignedWaiterName: 'Carlos',
          items: [{ nombre: 'Pisco Sour', cantidad: 2, precioUnitario: 28, subtotal: 56, estadoPreparacion: 'ENTREGADO' }],
        } as any,
      ],
      'VIP 01',
      'Carlos',
    );

    expect(capturedBlob).not.toBeNull();
    const header = await capturedBlob!.slice(0, 8).text();
    expect(header.startsWith('%PDF-1.4')).toBe(true);
    expect(clickSpy).toHaveBeenCalledOnce();

    clickSpy.mockRestore();
    revokeSpy.mockRestore();
    createSpy.mockRestore();
  });
});

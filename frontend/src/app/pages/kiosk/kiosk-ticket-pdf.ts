import { PublicKioskOrder } from '../../models/kiosk.model';

/**
 * Genera y descarga la Cuenta Acumulativa en PDF para la mesa,
 * agrupando cronológicamente todas las rondas pagadas (Pedido 1, Pedido 2, ...).
 */
export function downloadSessionAccountPdf(
  paidOrders: PublicKioskOrder[],
  tableNumber: string,
  assignedWaiterName: string | null
): void {
  if (!paidOrders.length) return;

  // Orden cronológico: el primer pedido arriba (Pedido 1), luego Pedido 2...
  const chronological = [...paidOrders].sort(
    (a, b) => new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime()
  );

  const waiter =
    chronological[chronological.length - 1]?.assignedWaiterName ||
    assignedWaiterName ||
    'Equipo de Sala';

  const pages: string[] = [];
  let lines: { text: string; font: 'F1' | 'F2' | 'F3'; size: number; x: number; y: number }[] = [];
  let y = 758;

  const flushPage = () => {
    const stream = lines
      .map((l) => `BT /${l.font} ${l.size} Tf ${l.x} ${l.y} Td (${escapePdfString(l.text)}) Tj ET`)
      .join('\n');
    pages.push(stream);
    lines = [];
    y = 758;
  };

  const ensureSpace = (needed: number) => {
    if (y - needed < 56) {
      flushPage();
    }
  };

  const pushLine = (text: string, font: 'F1' | 'F2' | 'F3', size: number, x = 38, gap = 16) => {
    ensureSpace(gap);
    lines.push({ text: sanitizePdfText(text), font, size, x, y });
    y -= gap;
  };

  // Encabezado editorial
  pushLine('TAITA DISCO', 'F2', 18, 38, 18);
  pushLine('CUENTA DE MESA · CONSTANCIA ACUMULATIVA', 'F1', 9, 38, 18);
  pushLine('============================================================', 'F1', 9, 38, 16);
  pushLine(`Mesa: ${tableNumber}`, 'F2', 12, 38, 16);
  pushLine(`Atendido por: ${waiter}`, 'F1', 10, 38, 15);
  pushLine(`Actualizado: ${formatDateTime(new Date().toISOString())}`, 'F3', 9, 38, 18);
  pushLine('============================================================', 'F1', 9, 38, 18);

  let grandTotal = 0;

  chronological.forEach((order, index) => {
    const roundNumber = index + 1;
    grandTotal += Number(order.totalAmount || 0);

    ensureSpace(50);
    pushLine(
      `PEDIDO ${roundNumber}   (#${order.orderId} · ${formatTime(order.createdAt)})`,
      'F2',
      11,
      38,
      16
    );
    for (const item of order.items) {
      const left = `${item.quantity}x ${item.productName}`;
      const right = `S/ ${Number(item.subtotal).toFixed(2)}`;
      pushLine(`${padRight(left, 44)} ${right}`, 'F1', 10, 44, 14);
      if (item.notes) {
        pushLine(`Nota: ${item.notes}`, 'F3', 8.5, 52, 12);
      }
    }
    pushLine(
      `Subtotal Pedido ${roundNumber}: S/ ${Number(order.totalAmount).toFixed(2)}`,
      'F2',
      9.5,
      44,
      14
    );
    pushLine('------------------------------------------------------------', 'F1', 9, 38, 14);
  });

  ensureSpace(48);
  pushLine(`TOTAL ACUMULADO PAGADO: S/ ${grandTotal.toFixed(2)}`, 'F2', 13, 38, 22);
  pushLine('Gracias por visitarnos. Puedes descargar este PDF tras cada ronda.', 'F3', 9, 38, 14);

  if (lines.length > 0) {
    flushPage();
  }

  const pdfBytes = buildMultiPagePdf(pages);
  const blob = new Blob([pdfBytes], { type: 'application/pdf' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `Cuenta-${tableNumber.replace(/\s+/g, '-')}-Rondas-${chronological.length}.pdf`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function buildMultiPagePdf(pageStreams: string[]): Uint8Array<ArrayBuffer> {
  // Objetos base: 1=Catalog, 2=Pages, 3=F1, 4=F2, 5=F3; luego pares (Page, Content) por cada página
  const pageObjIds: number[] = [];
  const dynamicObjs: string[] = [];
  let nextId = 6;

  for (const stream of pageStreams) {
    const pageId = nextId++;
    const contentId = nextId++;
    pageObjIds.push(pageId);
    dynamicObjs.push(
      `${pageId} 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 420 800] /Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R >> >> /Contents ${contentId} 0 R >>\nendobj\n`
    );
    dynamicObjs.push(
      `${contentId} 0 obj\n<< /Length ${stream.length} >>\nstream\n${stream}\nendstream\nendobj\n`
    );
  }

  const objects: string[] = [
    '1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n',
    `2 0 obj\n<< /Type /Pages /Kids [${pageObjIds.map((id) => `${id} 0 R`).join(' ')}] /Count ${pageObjIds.length} >>\nendobj\n`,
    '3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n',
    '4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>\nendobj\n',
    '5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Oblique >>\nendobj\n',
    ...dynamicObjs,
  ];

  let body = '%PDF-1.4\n';
  const offsets: number[] = [0];
  for (const obj of objects) {
    offsets.push(body.length);
    body += obj;
  }

  const xrefStart = body.length;
  let xref = `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (let i = 1; i <= objects.length; i++) {
    xref += `${String(offsets[i]).padStart(10, '0')} 00000 n \n`;
  }

  const trailer = `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xrefStart}\n%%EOF`;
  const full = body + xref + trailer;

  const buffer = new ArrayBuffer(full.length);
  const bytes = new Uint8Array(buffer);
  for (let i = 0; i < full.length; i++) {
    bytes[i] = full.charCodeAt(i) & 0xff;
  }
  return bytes;
}

function formatDateTime(iso: string): string {
  const d = iso ? new Date(iso) : new Date();
  if (Number.isNaN(d.getTime())) return iso || '';
  return d.toLocaleString('es-PE', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
}

function formatTime(iso: string): string {
  const d = iso ? new Date(iso) : new Date();
  if (Number.isNaN(d.getTime())) return '';
  return d.toLocaleTimeString('es-PE', { hour: '2-digit', minute: '2-digit' });
}

function padRight(text: string, len: number): string {
  return text.length >= len ? text.slice(0, len - 1) + ' ' : text + ' '.repeat(len - text.length);
}

function sanitizePdfText(text: string): string {
  return text
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[^\x20-\x7E]/g, ' ');
}

function escapePdfString(text: string): string {
  return text.replace(/\\/g, '\\\\').replace(/\(/g, '\\(').replace(/\)/g, '\\)');
}

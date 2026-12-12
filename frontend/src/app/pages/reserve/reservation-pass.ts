import type { ReservationResponse } from '../../models/reservation-door.model';

export function tableLabel(pass: ReservationResponse): string {
  const tables = pass.assignedTables?.map(table => table.tableNumber).join(' + ') || pass.tableNumber;
  const zone = pass.assignedTables?.[0]?.zoneName || pass.zonePreference;
  return [zone, tables || 'Por asignar'].filter(Boolean).join(' · ');
}

// El pase visible y el PNG comparten el dibujo y la misma zona blanca de lectura.
export async function renderPass(pass: ReservationResponse, date: string, opening: string, cutoff: string) {
  const QRCode = (await import('qrcode')).default;
  const qr = await QRCode.toCanvas(pass.qrToken, { scale: 16, margin: 4 });
  const canvas = document.createElement('canvas');
  canvas.width = 1520;
  canvas.height = 2320;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Canvas no disponible');
  ctx.scale(2, 2);
  const root = document.documentElement;
  const style = getComputedStyle(root);
  const dark = root.dataset['theme'] === 'dark';
  const ink = style.getPropertyValue(dark ? '--bg-superficie' : '--texto-principal').trim();
  const accent = style.getPropertyValue('--color-primario').trim();
  const border = style.getPropertyValue('--color-borde').trim();
  const white = '#fff';
  const pending = pass.status === 'PENDING_APPROVAL';
  const text = (value: string, x: number, y: number, size: number, width: number,
                weight = 600, color = ink, align: CanvasTextAlign = 'left') => {
    ctx.fillStyle = color;
    ctx.font = weight + ' ' + size + 'px ' + getComputedStyle(document.body).fontFamily;
    ctx.textAlign = align;
    ctx.fillText(value, x, y, width);
  };
  ctx.fillStyle = white;
  ctx.fillRect(0, 0, 760, 1160);
  ctx.fillStyle = ink;
  ctx.fillRect(0, 0, 760, 186);
  ctx.fillStyle = accent;
  ctx.fillRect(0, 180, 760, 6);
  text('TAITA DISCO', 44, 62, 38, 326, 800, white);
  ctx.strokeStyle = white;
  ctx.lineWidth = 2;
  ctx.beginPath();
  ctx.roundRect(466, 24, 250, 54, 27);
  ctx.stroke();
  text(pending ? 'POR CONFIRMAR' : 'CONFIRMADA', 591, 59, 23, 220, 700, white, 'center');
  text(pass.reservationCode, 44, 144, 58, 672, 800, white);
  text(date, 44, 246, 36, 672, 800);
  const field = (label: string, value: string, x: number, y: number, width: number) => {
    text(label, x, y, 22, width, 500);
    text(value, x, y + 39, 31, width, 750);
  };
  field('Apertura', opening, 44, 300, 335);
  field('Llegada límite', cutoff, 414, 300, 302);
  field('Titular', pass.contactName, 44, 395, 500);
  field('Personas', String(pass.partySize), 564, 395, 152);
  field('Zona y mesas', tableLabel(pass), 44, 490, 672);
  field('Motivo', pass.occasion || 'Reserva', 44, 585, 340);
  field('Consumo mínimo', pass.minConsumption ? 'S/ ' + pass.minConsumption.toFixed(2) : 'Sin mínimo',
    414, 585, 302);

  ctx.strokeStyle = border;
  ctx.setLineDash([12, 9]);
  ctx.beginPath();
  ctx.moveTo(24, 670);
  ctx.lineTo(736, 670);
  ctx.stroke();
  ctx.globalCompositeOperation = 'destination-out';
  for (const edge of [0, 760]) {
    ctx.beginPath();
    ctx.arc(edge, 670, 23, 0, 2 * Math.PI);
    ctx.fill();
  }
  ctx.globalCompositeOperation = 'source-over';
  ctx.imageSmoothingEnabled = false;
  const modules = qr.width / 16;
  const size = Math.floor(640 / modules) * modules / 2;
  ctx.drawImage(qr, (760 - size) / 2, 840 - size / 2, size, size);
  const paid = pass.paymentStatus === 'PAID'
    ? (pass.paymentKind === 'CONSUMABLE' ? 'Consumible' : 'Mesa no consumible')
      + ' · Pagado S/ ' + pass.amountPaid?.toFixed(2) + ' · Saldo S/ ' + pass.balance?.toFixed(2)
    : null;
  text(paid ?? (pending ? 'Espera la aprobación del local' : 'Presenta este pase en puerta'),
    380, 1030, 28, 680, 700, ink, 'center');
  const notice = pass.noShowPolicyText || 'Si llegas después de la hora límite, se libera la mesa.';
  const lines: string[] = [];
  ctx.font = '500 23px ' + getComputedStyle(document.body).fontFamily;
  for (const word of notice.split(/\s+/)) {
    const last = lines.length - 1;
    if (last < 0 || ctx.measureText(lines[last] + ' ' + word).width > 680) lines.push(word);
    else lines[last] += ' ' + word;
  }
  const spacing = Math.min(29, 100 / lines.length);
  lines.forEach((line, i) => text(line, 380, 1050 + (i + 1) * spacing,
    Math.min(23, spacing), 680, 500, ink, 'center'));
  return canvas.toDataURL('image/png');
}

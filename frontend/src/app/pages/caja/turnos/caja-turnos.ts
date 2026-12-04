import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { PanelLateral } from '../../../components/panel-lateral/panel-lateral';
import { extraerErrorApi } from '../../../models/api-error';
import { TurnoCaja } from '../../../models/turno-caja.model';
import { CajaService } from '../../../services/caja.service';
import { NotificacionService } from '../../../services/notificacion.service';

/**
 * Caja › Turnos: historial de turnos y arqueos ciegos.
 * Los totales del sistema llegan en null para no-Administradores mientras el turno está abierto
 * (arqueo ciego), por eso se muestran como "Oculto".
 */
@Component({
  selector: 'app-caja-turnos',
  imports: [DatePipe, PanelLateral, RouterLink],
  templateUrl: './caja-turnos.html',
  styleUrl: './caja-turnos.css',
})
export class CajaTurnos implements OnInit {
  private cajaService = inject(CajaService);
  private notif = inject(NotificacionService);

  turnos = signal<TurnoCaja[]>([]);
  cargando = signal<boolean>(false);
  seleccionado = signal<TurnoCaja | null>(null);

  cerrados = computed(() => this.turnos().filter((t) => t.estado === 'CERRADO'));
  conDiferencia = computed(() => this.cerrados().filter((t) => (t.diferencia ?? 0) !== 0).length);

  ngOnInit(): void {
    this.cargar();
  }

  cargar(): void {
    this.cargando.set(true);
    this.cajaService.listarHistorial().subscribe({
      next: (h) => {
        this.turnos.set([...h].sort((a, b) => b.id - a.id));
        this.cargando.set(false);
      },
      error: (e) => {
        this.cargando.set(false);
        const msg = extraerErrorApi(e, 'No se pudo cargar el historial de turnos.');
        if (msg) this.notif.mostrar(msg);
      },
    });
  }

  soles(monto: number | null | undefined): string {
    return monto == null ? 'Oculto' : 'S/ ' + monto.toFixed(2);
  }

  // Total cobrado por el sistema en el turno (null si los montos están ocultos)
  totalSistema(t: TurnoCaja): number | null {
    if (t.totalEfectivoSistema == null || t.totalYapeSistema == null || t.totalTarjetaSistema == null) return null;
    return t.totalEfectivoSistema + t.totalYapeSistema + t.totalTarjetaSistema;
  }

  // Efectivo que debía haber en gaveta: fondo + cobros en efectivo
  efectivoEsperado(t: TurnoCaja): number | null {
    return t.totalEfectivoSistema == null ? null : t.fondoInicial + t.totalEfectivoSistema;
  }

  textoDiferencia(t: TurnoCaja): string {
    if (t.diferencia == null) return '-';
    if (t.diferencia === 0) return 'Cuadre exacto';
    return (t.diferencia > 0 ? 'Sobrante S/ ' : 'Faltante S/ ') + Math.abs(t.diferencia).toFixed(2);
  }
}

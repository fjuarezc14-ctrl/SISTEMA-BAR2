import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { catchError, Observable, of, switchMap } from 'rxjs';
import { environment } from '../../environments/environment';
import { TurnoCaja, AperturaCajaRequest, CierreCajaRequest, EstadoTurnoOperador, OpeningChecklist, ResumenPendientesCaja } from '../models/turno-caja.model';

@Injectable({
  providedIn: 'root'
})
export class CajaService {
  private http = inject(HttpClient);
  private api = `${environment.apiUrl}/v1/caja`;

  // 1. Obtener la sesión de caja activa actual
  obtenerTurnoActual(): Observable<TurnoCaja> {
    return this.http.get<TurnoCaja>(`${this.api}/turno-actual`);
  }

  // 1b. Consulta primero hayTurnoAbierto() para evitar 404 en consola cuando no hay caja abierta
  obtenerTurnoActualOpcional(paraAdmin = false): Observable<TurnoCaja | null> {
    return this.hayTurnoAbierto().pipe(
      switchMap((estado) =>
        estado.abierto || (paraAdmin && estado.anyShiftOpen)
          ? this.obtenerTurnoActual().pipe(catchError(() => of(null)))
          : of(null)
      ),
      catchError(() => of(null))
    );
  }

  // 2. ¿El operador tiene turno propio abierto? y ¿alguna caja del local está operando?
  hayTurnoAbierto(): Observable<EstadoTurnoOperador> {
    return this.http.get<EstadoTurnoOperador>(`${this.api}/hay-turno-abierto`);
  }

  // 3. Listar historial de turnos pasados con sus diferencias de arqueo
  listarHistorial(): Observable<TurnoCaja[]> {
    return this.http.get<TurnoCaja[]>(`${this.api}/historial`);
  }

  // 3b. Cuentas aún sin cobrar antes de cerrar turno
  obtenerResumenPendientes(): Observable<ResumenPendientesCaja> {
    return this.http.get<ResumenPendientesCaja>(`${this.api}/resumen-pendientes`);
  }

  openingChecklist(cashRegisterId: number): Observable<OpeningChecklist> {
    return this.http.get<OpeningChecklist>(`${this.api}/opening-checklist`, { params: { cashRegisterId } });
  }

  // 4. Apertura de caja con fondo inicial
  abrirTurno(req: AperturaCajaRequest): Observable<TurnoCaja> {
    return this.http.post<TurnoCaja>(`${this.api}/abrir`, req);
  }

  // 5. Cierre de turno con arqueo ciego (calcula la diferencia de efectivo)
  cerrarTurno(req: CierreCajaRequest): Observable<TurnoCaja> {
    return this.http.post<TurnoCaja>(`${this.api}/cerrar`, req);
  }
}

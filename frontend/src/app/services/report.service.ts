import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { environment } from '../../environments/environment';
import { ReportData, ReportFilter, ReportKind } from '../models/report.model';

@Injectable({ providedIn: 'root' })
export class ReportService {
  private http = inject(HttpClient);
  private url = `${environment.apiUrl}/v1/reports`;

  load(type: ReportKind, filter: ReportFilter) {
    return this.http.get<ReportData>(`${this.url}/${type}`, { params: this.params(filter) });
  }

  download(type: ReportKind, format: 'xlsx' | 'pdf', filter: ReportFilter) {
    return this.http.get(`${this.url}/${type}.${format}`, { params: this.params(filter), responseType: 'blob' });
  }

  private params(filter: ReportFilter): HttpParams {
    const params = new HttpParams().set('from', filter.from).set('to', filter.to);
    return filter.cashRegisterId === null ? params : params.set('cashRegisterId', filter.cashRegisterId);
  }
}

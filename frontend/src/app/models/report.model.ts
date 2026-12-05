export type ReportKind = 'cash' | 'waiter-cash' | 'sales' | 'staff' | 'admissions' | 'inventory';
export type ReportFormat = 'TEXT' | 'NUMBER' | 'DECIMAL' | 'MONEY' | 'PERCENT';
export type ReportCell = number | string | null;

export interface ReportFilter {
  from: string;
  to: string;
  cashRegisterId: number | null;
}

export interface ReportColumn {
  label: string;
  format: ReportFormat;
}

export interface ReportData {
  title: string;
  from: string;
  to: string;
  cashRegister: string;
  generatedAt: string;
  notes: string[];
  metrics: { column: ReportColumn; value: ReportCell }[];
  sections: { title: string; columns: ReportColumn[]; rows: ReportCell[][] }[];
}

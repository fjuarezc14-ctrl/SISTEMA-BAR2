import { countCash } from './cash-denomination-counter';

describe('CashDenominationCounter countCash (QA Fase 3)', () => {
  it('calcula sumas exactas en céntimos PEN sin error de punto flotante (0.10 + 0.20)', () => {
    expect(countCash({ '0.10': 1, '0.20': 1 })).toBe(0.3);
    expect(countCash({ '200': 2, '50': 1, '0.50': 3, '0.10': 7 })).toBe(452.2);
    expect(countCash({})).toBe(0);
  });
});

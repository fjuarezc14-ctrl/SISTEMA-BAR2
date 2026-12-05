import { Directive, ElementRef, inject } from '@angular/core';

@Directive({
  selector: 'input[type=number][appEditableNumber]',
  host: {
    '(focus)': 'clearInitialZero()',
    '(input)': 'normalizeInput()',
    '(blur)': 'restoreUntouchedZero()',
  },
})
export class EditableNumber {
  private readonly input = inject<ElementRef<HTMLInputElement>>(ElementRef).nativeElement;
  private zeroCleared = false;

  clearInitialZero(): void {
    if (!this.input.readOnly && this.input.value === '0') {
      this.input.value = '';
      this.zeroCleared = true;
    }
  }

  normalizeInput(): void {
    this.zeroCleared = false;
    const value = this.input.value;
    const normalized = value.replace(/^(-?)0+(?=\d)/, '$1');
    if (normalized !== value) this.input.value = normalized;
  }

  restoreUntouchedZero(): void {
    if (this.zeroCleared && this.input.value === '') this.input.value = '0';
    this.zeroCleared = false;
  }
}

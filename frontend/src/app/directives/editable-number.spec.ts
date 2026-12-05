import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { EditableNumber } from './editable-number';

@Component({
  imports: [FormsModule, EditableNumber],
  template: '<input type="number" appEditableNumber [(ngModel)]="amount">',
})
class TestField {
  amount: number | null = 0;
}

async function renderField() {
  const fixture = TestBed.createComponent(TestField);
  fixture.detectChanges();
  await fixture.whenStable();
  return { fixture, input: fixture.nativeElement.querySelector('input') as HTMLInputElement };
}

describe('EditableNumber', () => {
  it('quita el cero al editar y normaliza los ceros iniciales sin cambiar el importe', async () => {
    const { fixture, input } = await renderField();
    input.dispatchEvent(new Event('focus'));
    expect(input.value).toBe('');
    input.value = '0200';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    expect(input.value).toBe('200');
    expect(fixture.componentInstance.amount).toBe(200);
  });

  it('restaura el cero si el usuario sale sin editar y conserva los decimales', async () => {
    const { fixture, input } = await renderField();
    input.dispatchEvent(new Event('focus'));
    input.dispatchEvent(new Event('blur'));
    expect(input.value).toBe('0');
    expect(fixture.componentInstance.amount).toBe(0);

    input.dispatchEvent(new Event('focus'));
    input.value = '0.5';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    expect(input.value).toBe('0.5');
    expect(fixture.componentInstance.amount).toBe(0.5);
  });
});

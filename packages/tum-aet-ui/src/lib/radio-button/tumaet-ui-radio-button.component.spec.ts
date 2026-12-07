import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { By } from '@angular/platform-browser';
import { Component, signal } from '@angular/core';
import { FormControl, FormsModule, ReactiveFormsModule } from '@angular/forms';
import { TumAetUiRadioButtonComponent, TumAetUiRadioButtonSelectEvent } from './tumaet-ui-radio-button.component';

describe('TumAetUiRadioButtonComponent', () => {
    let fixture: ComponentFixture<TumAetUiRadioButtonComponent>;
    let component: TumAetUiRadioButtonComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [TumAetUiRadioButtonComponent],
        }).compileComponents();
        fixture = TestBed.createComponent(TumAetUiRadioButtonComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('value', 'a');
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    function input(): HTMLInputElement {
        return fixture.debugElement.query(By.css('input[type="radio"]')).nativeElement;
    }

    it('renders a native radio, unchecked when the selected value differs from its value', () => {
        expect(input()).not.toBeNull();
        expect(input().type).toBe('radio');
        expect(input().checked).toBe(false);
    });

    it('emits selected with the radio value on every click', () => {
        const events: TumAetUiRadioButtonSelectEvent[] = [];
        component.selected.subscribe((event) => events.push(event));

        input().click();
        input().click();
        fixture.detectChanges();

        expect(events).toHaveLength(2);
        expect(events[0].value).toBe('a');
        expect(events[0].originalEvent).toBeInstanceOf(MouseEvent);
    });

    it('forwards inputId, name and aria-label onto the native input', () => {
        fixture.componentRef.setInput('inputId', 'opt-a');
        fixture.componentRef.setInput('name', 'group');
        fixture.componentRef.setInput('ariaLabel', 'Option A');
        fixture.detectChanges();
        expect(input().id).toBe('opt-a');
        expect(input().getAttribute('name')).toBe('group');
        expect(input().getAttribute('aria-label')).toBe('Option A');
    });

    it('uses the parent’s checked state when options change in quick succession', () => {
        fixture.componentRef.setInput('checked', true);
        fixture.detectChanges();
        expect(input().checked).toBe(true);
        expect(input().hasAttribute('id')).toBe(false);

        component.writeValue('a');
        fixture.componentRef.setInput('checked', false);
        fixture.detectChanges();
        expect(input().checked).toBe(false);
    });

    it('does not emit selected when disabled', () => {
        const onClickSpy = vi.fn();
        component.selected.subscribe(onClickSpy);
        fixture.componentRef.setInput('disabled', true);
        fixture.detectChanges();

        expect(input().disabled).toBe(true);
        input().click();
        expect(onClickSpy).not.toHaveBeenCalled();
    });
});

@Component({
    template: `
        @for (option of options; track option) {
            <tumaet-ui-radio-button
                [value]="option"
                name="group"
                [ngModel]="selected() === option ? option : undefined"
                [ngModelOptions]="{ standalone: true }"
                (selected)="select(option)"
            />
        }
    `,
    imports: [TumAetUiRadioButtonComponent, FormsModule],
})
class OneWayGroupHostComponent {
    readonly options = ['a', 'b', 'c'];
    readonly selected = signal<string | undefined>(undefined);
    select(option: string): void {
        this.selected.set(option);
    }
}

describe('TumAetUiRadioButtonComponent controlled group', () => {
    it('checks exactly the radio whose value matches the selection and updates on click', async () => {
        await TestBed.configureTestingModule({
            imports: [OneWayGroupHostComponent],
        }).compileComponents();
        const fixture = TestBed.createComponent(OneWayGroupHostComponent);
        const host = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const inputs = fixture.debugElement.queryAll(By.css('input[type="radio"]')).map((d) => d.nativeElement as HTMLInputElement);
        expect(inputs.map((i) => i.checked)).toEqual([false, false, false]);

        inputs[1].click();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(host.selected()).toBe('b');
        expect(inputs.map((i) => i.checked)).toEqual([false, true, false]);
    });
});

@Component({
    template: `
        <tumaet-ui-radio-button [value]="false" name="exec" [(ngModel)]="executeNow" />
        <tumaet-ui-radio-button [value]="true" name="exec" [(ngModel)]="executeNow" />
    `,
    imports: [TumAetUiRadioButtonComponent, FormsModule],
})
class TwoWayGroupHostComponent {
    executeNow = false;
}

describe('TumAetUiRadioButtonComponent (two-way [(ngModel)] group via CVA)', () => {
    it('reflects the initial model and writes the picked value back', async () => {
        await TestBed.configureTestingModule({
            imports: [TwoWayGroupHostComponent],
        }).compileComponents();
        const fixture = TestBed.createComponent(TwoWayGroupHostComponent);
        const host = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const inputs = fixture.debugElement.queryAll(By.css('input[type="radio"]')).map((d) => d.nativeElement as HTMLInputElement);
        expect(inputs[0].checked).toBe(true);
        expect(inputs[1].checked).toBe(false);

        inputs[1].click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(host.executeNow).toBe(true);
        expect(inputs[0].checked).toBe(false);
        expect(inputs[1].checked).toBe(true);
    });
});

@Component({
    template: `<tumaet-ui-radio-button [value]="'x'" [formControl]="control" />`,
    imports: [TumAetUiRadioButtonComponent, ReactiveFormsModule],
})
class ReactiveHostComponent {
    readonly control = new FormControl<string | undefined>(undefined);
}

describe('TumAetUiRadioButtonComponent (reactive formControl via CVA)', () => {
    it('honors a disabled control', async () => {
        await TestBed.configureTestingModule({
            imports: [ReactiveHostComponent],
        }).compileComponents();
        const fixture = TestBed.createComponent(ReactiveHostComponent);
        const host = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const input = fixture.debugElement.query(By.css('input[type="radio"]')).nativeElement as HTMLInputElement;
        expect(input.checked).toBe(false);

        input.click();
        fixture.detectChanges();
        expect(host.control.value).toBe('x');

        host.control.disable();
        fixture.detectChanges();
        expect(input.disabled).toBe(true);
    });
});

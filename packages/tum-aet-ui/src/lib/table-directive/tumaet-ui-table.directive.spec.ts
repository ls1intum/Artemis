import { WritableSignal, inputBinding, outputBinding, signal } from '@angular/core';
import { DirectiveFixture, TestBed } from '@angular/core/testing';
import { TumAetUiTableDirective, TumAetUiTableSortEvent } from './tumaet-ui-table.directive';

describe('TumAetUiTableDirective', () => {
    let fixture: DirectiveFixture<TumAetUiTableDirective>;
    let sortField: WritableSignal<string | undefined>;
    let sortOrder: WritableSignal<number>;
    let events: TumAetUiTableSortEvent[];

    beforeEach(() => {
        sortField = signal<string | undefined>(undefined);
        sortOrder = signal(1);
        events = [];
        // The selector is table[tumAetUiTable], so TestBed creates the host as a <table> without being told.
        fixture = TestBed.createDirective(TumAetUiTableDirective, {
            bindings: [
                inputBinding('sortField', sortField),
                inputBinding('sortOrder', sortOrder),
                outputBinding<TumAetUiTableSortEvent>('sortChange', (event) => events.push(event)),
            ],
        });
        fixture.detectChanges();
    });

    it('toggles the order when re-sorting the active field', () => {
        sortField.set('name');
        sortOrder.set(1);
        fixture.detectChanges();

        fixture.directiveInstance.requestSort('name');
        expect(events.at(-1)).toEqual({ field: 'name', order: -1 });

        sortOrder.set(-1);
        fixture.detectChanges();
        fixture.directiveInstance.requestSort('name');
        expect(events.at(-1)).toEqual({ field: 'name', order: 1 });
    });

    it('sorts a newly selected field ascending (defaultSortOrder)', () => {
        sortField.set('name');
        sortOrder.set(-1);
        fixture.detectChanges();

        fixture.directiveInstance.requestSort('email');
        expect(events.at(-1)).toEqual({ field: 'email', order: 1 });
    });

    it('adds separators between body rows and above the footer without duplicating the final body edge', () => {
        const classes = fixture.nativeElement.classList;

        for (const cell of ['td', 'th']) {
            expect(classes).toContain(`tumaet:[&_tbody>tr:not(:last-child)>${cell}]:border-b`);
            expect(classes).toContain(`tumaet:[&_tbody>tr:not(:last-child)>${cell}]:border-border`);
            expect(classes).toContain(`tumaet:[&_tbody:not(:last-of-type)>tr:last-child>${cell}]:border-b`);
            expect(classes).toContain(`tumaet:[&_tbody:not(:last-of-type)>tr:last-child>${cell}]:border-border`);
        }
        for (const cell of ['td', 'th']) {
            expect(classes).toContain(`tumaet:[&_tfoot_${cell}]:border-t-2`);
            expect(classes).toContain(`tumaet:[&_tfoot_${cell}]:border-border`);
        }
        expect(classes).not.toContain('tumaet:[&_tbody_td]:border-b');
        expect(classes).not.toContain('tumaet:[&_tbody_th]:border-b');
    });
});

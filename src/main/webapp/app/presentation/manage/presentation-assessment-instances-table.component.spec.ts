import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { User } from 'app/account/user/user.model';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { PresentationAssessmentInstancesTableComponent } from 'app/presentation/manage/presentation-assessment-instances-table.component';
import { PresentationStudentTableRow } from 'app/presentation/manage/presentation-assessment-management.helper';
import { PresentationAssessment, PresentationAssessmentMode, PresentationGradingMethod } from 'app/presentation/shared/entities/presentation-assessment.model';
import { provideArtemisTumAetUiTranslator } from 'app/shared-ui/tum-aet-ui-integration/artemis-tumaet-ui-translator';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('PresentationAssessmentInstancesTableComponent', () => {
    let fixture: ComponentFixture<PresentationAssessmentInstancesTableComponent>;
    let component: PresentationAssessmentInstancesTableComponent;

    const presentationAssessment: PresentationAssessment = { id: 1, title: 'Final', maxPoints: 20 };

    function createRow(overrides: Partial<PresentationStudentTableRow> = {}): PresentationStudentTableRow {
        return {
            studentLogin: 'student1',
            student: hydrate(new User(), { login: 'student1', name: 'Student One', email: 'student1@example.org' }),
            presentationAssessment,
            instance: { id: 10, resultPoints: 12, mode: PresentationAssessmentMode.IN_PERSON, location: 'Room 1' },
            rowKey: '10:student1',
            displayName: 'Student One',
            assessed: true,
            editable: true,
            ...overrides,
        };
    }

    const element = () => fixture.nativeElement as HTMLElement;
    const query = (selector: string) => element().querySelector<HTMLElement>(selector);

    function render(rows: PresentationStudentTableRow[], canDelete = false) {
        fixture.componentRef.setInput('rows', rows);
        fixture.componentRef.setInput('presentationAssessment', presentationAssessment);
        fixture.componentRef.setInput('canDelete', canDelete);
        fixture.componentRef.setInput('sortField', 'studentLogin');
        fixture.componentRef.setInput('sortOrder', 1);
        fixture.detectChanges();
    }

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [PresentationAssessmentInstancesTableComponent],
            providers: [provideArtemisTumAetUiTranslator(), { provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(PresentationAssessmentInstancesTableComponent);
        component = fixture.componentInstance;
    });

    it('should render one row per student and no rows when there are none', () => {
        render([createRow(), createRow({ studentLogin: 'student2', rowKey: '11:student2', displayName: 'Student Two' })]);
        expect(element().querySelectorAll('tbody tr')).toHaveLength(2);

        render([]);
        expect(element().querySelectorAll('tbody tr')).toHaveLength(0);
    });

    it('should show the assessor name and login and a dash without one', () => {
        render([
            createRow({ instance: { id: 10, resultPoints: 12, assessor: { login: 'tutor1', name: 'Tutor One' } } }),
            createRow({ studentLogin: 'student2', rowKey: '11:student2', instance: { id: 11 } }),
        ]);

        const [assessed, unassessed] = Array.from(element().querySelectorAll<HTMLElement>('[data-testid="instance-assessor"]'));
        expect(assessed.querySelector('span')?.textContent?.trim()).toBe('Tutor One');
        expect(assessed.querySelector('small')?.textContent?.trim()).toBe('tutor1');
        expect(unassessed.textContent?.trim()).toBe('-');
    });

    it('should show the result points against the maximum only for assessed rows', () => {
        render([createRow()]);
        expect(query('[data-testid="instance-result"]')?.textContent).toContain('12 / 20');

        render([createRow({ assessed: false, instance: { id: 10 } })]);
        expect(query('[data-testid="instance-result"]')).toBeNull();
    });

    it.each([
        { gradingMethod: PresentationGradingMethod.PASS_FAIL, instance: { id: 10, passed: false }, expected: 'artemisApp.presentationAssessment.result.failed' },
        { gradingMethod: PresentationGradingMethod.RUBRIC, instance: { id: 10, rubricScore: 72.5 }, expected: '72.5 %' },
    ])('should show the result as the grading method $gradingMethod expresses it', ({ gradingMethod, instance, expected }) => {
        render([createRow({ instance })]);
        fixture.componentRef.setInput('presentationAssessment', { ...presentationAssessment, gradingMethod, maxPoints: undefined });
        fixture.detectChanges();

        expect(query('[data-testid="instance-result"]')?.textContent).toContain(expected);
    });

    it('should offer the delete button only when deleting is allowed', () => {
        render([createRow()]);
        expect(query('[data-testid="delete-instance-button"]')).toBeNull();

        render([createRow()], true);
        expect(query('[data-testid="delete-instance-button"]')).not.toBeNull();
    });

    it('should hide the delete button of rows that may not be edited', () => {
        render([createRow({ editable: false })], true);

        expect(query('[data-testid="delete-instance-button"]')).toBeNull();
    });

    it('should hide the edit button of rows that may not be edited', () => {
        render([createRow({ editable: false })]);

        expect(query('[data-testid="edit-instance-button"]')).toBeNull();
    });

    it('should emit the instance when edit is clicked', () => {
        const row = createRow();
        const editSpy = vi.fn();
        component.editInstance.subscribe(editSpy);
        render([row]);

        query('[data-testid="edit-instance-button"] button')!.click();

        expect(editSpy).toHaveBeenCalledWith(row);
    });

    it('should show and hide the details of a row when the student is clicked', () => {
        render([createRow()]);
        const toggle = query('[data-testid="toggle-row-details"]')!;
        expect(query('.presentation-detail-row')).toBeNull();

        toggle.click();
        fixture.detectChanges();
        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        expect(query('#presentation-detail-10\\:student1')?.textContent).toContain('Room 1');

        toggle.click();
        fixture.detectChanges();
        expect(toggle.getAttribute('aria-expanded')).toBe('false');
        expect(query('.presentation-detail-row')).toBeNull();
    });

    it('should keep rows expanded while the rows reload and collapse them for another presentation', () => {
        render([createRow()]);
        query('[data-testid="toggle-row-details"]')!.click();
        fixture.detectChanges();

        render([createRow()]);
        expect(query('.presentation-detail-row')).not.toBeNull();

        fixture.componentRef.setInput('presentationAssessment', { id: 2, title: 'Midterm', maxPoints: 20 });
        fixture.detectChanges();
        expect(query('.presentation-detail-row')).toBeNull();
    });

    describe('sorting', () => {
        it('should emit the sort event of a server sortable header and keep the order of the rows', () => {
            const sortSpy = vi.fn();
            component.sortChange.subscribe(sortSpy);
            const rows = [createRow({ studentLogin: 'b', rowKey: '1:b', displayName: 'bob' }), createRow({ studentLogin: 'a', rowKey: '2:a', displayName: 'Alice' })];
            render(rows);

            const header = query('th[tumAetUiSortableColumn="presentationDate"]')!;
            ((header.querySelector('button') ?? header) as HTMLElement).click();

            expect(sortSpy).toHaveBeenCalledWith(expect.objectContaining({ field: 'presentationDate' }));
            const names = Array.from(element().querySelectorAll<HTMLElement>('[data-testid="toggle-row-details"]')).map((el) => el.textContent!.trim());
            expect(names[0]).toContain('bob');
        });

        it('should not offer sorting by the status or the assessment because the server cannot sort by them', () => {
            render([createRow()]);
            expect(query('th[tumAetUiSortableColumn="assessed"]')).toBeNull();
            expect(query('th[tumAetUiSortableColumn="resultPoints"]')).toBeNull();
            expect(element().querySelectorAll('th[tumAetUiSortableColumn]')).toHaveLength(2);
        });
    });
});

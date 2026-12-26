import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { MockComponent } from 'ng-mocks';
import { ImportAllCompetenciesComponent } from 'app/atlas/manage/competency-management/import-all-competencies.component';
import { Course } from 'app/course/shared/entities/course.model';

import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { Subject } from 'rxjs';

describe('ImportAllCompetenciesComponent', () => {
    let fixture: ComponentFixture<ImportAllCompetenciesComponent>;
    let component: ImportAllCompetenciesComponent;
    let dialogRef: TumAetUiDialogRef;
    let dialogConfig: { data: Record<string, unknown> };

    beforeEach(async () => {
        dialogRef = {
            close: vi.fn(),
            onClose: new Subject<any>(),
        } as unknown as TumAetUiDialogRef;
        dialogConfig = { data: {} };

        await TestBed.configureTestingModule({
            imports: [ImportAllCompetenciesComponent, FontAwesomeTestingModule, MockComponent(ButtonComponent)],
            declarations: [],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: TumAetUiDialogRef, useValue: dialogRef },
                { provide: TumAetUiDialogConfig, useValue: dialogConfig },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ImportAllCompetenciesComponent);
        component = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(component).toBeDefined();
    });

    it('keeps disabledIds provided via dialog data (base effect must not clobber it)', () => {
        // Regression guard: when opened via the dialog service, disabledIds arrives through the dialog config data and
        // is applied in ngOnInit. The base ImportComponent effect must NOT reset it to the input default [] —
        // otherwise the same-course import-exclusion guard silently breaks.
        dialogConfig.data = { disabledIds: [42] };
        fixture.detectChanges();
        expect(component.disabledIds).toContain(42);
    });

    it('asks the server to rank the courses related to the course the competencies are imported into first', () => {
        dialogConfig.data = { disabledIds: [42], courseId: 42 };
        fixture.detectChanges();

        expect(component['createOptions']()).toEqual({ courseId: 42 });
    });

    it('sends no search options when the course is not known', () => {
        dialogConfig.data = { disabledIds: [42] };
        fixture.detectChanges();

        expect(component['createOptions']()).toBeUndefined();
    });

    it('closes the dialog with the selected course and the relation import choice', () => {
        fixture.detectChanges();
        const course = { id: 5, title: 'Selected' };
        component['importRelations'] = false;

        component.selectImport(course as any);

        expect(dialogRef.close).toHaveBeenCalledWith({ courseForImportDTO: course, importRelations: false });
    });

    it('should extract competency properties', () => {
        const course: Course = {
            title: 'Course Title',
            shortName: 'CT',
            semester: 'WS24',
        };

        expect(component.columns).toBeDefined();
        expect(component.columns).toHaveLength(3);

        const titleProperty = component.columns[0];
        expect(titleProperty.getProperty(course)).toBe(course.title);

        const shortNameProperty = component.columns[1];
        expect(shortNameProperty.getProperty(course)).toBe(course.shortName);

        const semesterProperty = component.columns[2];
        expect(semesterProperty.getProperty(course)).toBe(course.semester);
    });
});

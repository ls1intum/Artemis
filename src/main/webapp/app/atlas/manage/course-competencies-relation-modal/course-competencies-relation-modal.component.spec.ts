import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseCompetenciesRelationModalComponent } from 'app/atlas/manage/course-competencies-relation-modal/course-competencies-relation-modal.component';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';
import { CompetencyRelation } from 'app/openapi/model/competency-relation';
import { AlertService } from 'app/foundation/service/alert.service';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { CourseCompetency, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { Subject, of, throwError } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { CourseCompetenciesRelationGraphComponent } from 'app/atlas/manage/course-competencies-relation-graph/course-competencies-relation-graph.component';
import { MockComponent } from 'ng-mocks';

describe('CourseCompetenciesRelationModalComponent', () => {
    let component: CourseCompetenciesRelationModalComponent;
    let fixture: ComponentFixture<CourseCompetenciesRelationModalComponent>;
    let courseCompetencyApi: CourseCompetencyApi;
    let alertService: AlertService;
    let dialogRef: TumAetUiDialogRef;

    const courseId = 1;
    const courseCompetencies: CourseCompetency[] = [
        { id: 1, type: CourseCompetencyType.COMPETENCY },
        { id: 2, type: CourseCompetencyType.PREREQUISITE },
    ];
    const relations: CompetencyRelation[] = [
        {
            id: 1,
            relationType: 'EXTENDS',
            tailCompetencyId: 1,
            headCompetencyId: 2,
        },
    ];

    beforeEach(async () => {
        dialogRef = {
            close: vi.fn(),
            onClose: new Subject<unknown>(),
        } as unknown as TumAetUiDialogRef;

        await TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TumAetUiDialogRef,
                    useValue: dialogRef,
                },
                {
                    provide: TumAetUiDialogConfig,
                    useValue: new TumAetUiDialogConfig({ data: { courseId, courseCompetencies } }),
                },
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                {
                    provide: AlertService,
                    useClass: MockAlertService,
                },
            ],
        })
            .overrideComponent(CourseCompetenciesRelationModalComponent, {
                remove: { imports: [CourseCompetenciesRelationGraphComponent] },
                add: { imports: [MockComponent(CourseCompetenciesRelationGraphComponent)] },
            })
            .compileComponents();

        courseCompetencyApi = TestBed.inject(CourseCompetencyApi);
        alertService = TestBed.inject(AlertService);
        dialogRef = TestBed.inject(TumAetUiDialogRef);

        fixture = TestBed.createComponent(CourseCompetenciesRelationModalComponent);
        component = fixture.componentInstance;

        vi.spyOn(courseCompetencyApi, 'getCompetencyRelations').mockReturnValue(of(relations));
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        expect(component).toBeTruthy();
    });

    it('should load relations', async () => {
        vi.mocked(courseCompetencyApi.getCompetencyRelations).mockRestore();
        fixture.detectChanges();
        TestBed.inject(HttpTestingController).expectOne({ method: 'GET', url: '/api/atlas/courses/1/course-competencies/relations' }).flush(relations);
        await fixture.whenStable();

        expect(component.relations()).toEqual(relations);
    });

    it('should show alert on error', async () => {
        const errorSpy = vi.spyOn(alertService, 'addAlert');
        vi.spyOn(courseCompetencyApi, 'getCompetencyRelations').mockReturnValue(throwError(() => new Error('Error')));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(errorSpy).toHaveBeenCalledOnce();
    });

    it('should set isLoading correctly', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should closeModal', () => {
        const closeSpy = vi.spyOn(dialogRef, 'close');

        component['closeModal']();

        expect(closeSpy).toHaveBeenCalledOnce();
    });

    it('should call selectCourseCompetency on courseCompetencyRelationFormComponent with valid courseCompetencyId', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        fixture.detectChanges(); // required as the viewChild is only available after effect() has run (-> second update)
        const courseCompetencyId = 1;
        const selectSpy = vi.spyOn(component['courseCompetencyRelationFormComponent'](), 'selectCourseCompetency');

        component['selectCourseCompetency'](courseCompetencyId);

        expect(selectSpy).toHaveBeenCalledExactlyOnceWith(courseCompetencyId);
    });
});

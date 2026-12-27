import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Course } from 'app/course/shared/entities/course.model';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ApollonDiagramService } from 'app/quiz/manage/apollon-diagrams/services/apollon-diagram.service';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { Subject, of } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { SortService } from 'app/foundation/service/sort.service';
import { ApollonDiagramListComponent } from 'app/quiz/manage/apollon-diagrams/list/apollon-diagram-list.component';
import { ApollonDiagramCreateFormComponent } from 'app/quiz/manage/apollon-diagrams/create-form/apollon-diagram-create-form.component';
import { ApollonDiagram } from 'app/modeling/shared/entities/apollon-diagram.model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { isEqual } from 'lodash-es';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { ApollonDiagramApi } from 'app/openapi/api/apollon-diagram-api';

describe('ApollonDiagramList Component', () => {
    let apollonDiagramService: ApollonDiagramService;
    let apollonDiagramApi: ApollonDiagramApi;
    let courseService: CourseManagementService;
    let dialogService: TumAetUiDialogService;
    let fixture: ComponentFixture<ApollonDiagramListComponent>;

    const course: Course = { id: 123 } as Course;

    beforeEach(() => {
        const route = { params: of({ courseId: 123 }), snapshot: { paramMap: convertToParamMap({ courseId: course.id }) } } as any as ActivatedRoute;

        TestBed.configureTestingModule({
            imports: [ApollonDiagramListComponent],
            declarations: [],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                AlertService,
                ApollonDiagramService,
                MockProvider(SortService),
                MockProvider(TumAetUiDialogService),
                { provide: ActivatedRoute, useValue: route },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                MockProvider(CourseManagementService),
                { provide: AccountService, useClass: MockAccountService },
            ],
        })
            .overrideTemplate(ApollonDiagramListComponent, '')
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(ApollonDiagramListComponent);
                apollonDiagramService = fixture.debugElement.injector.get(ApollonDiagramService);
                apollonDiagramApi = fixture.debugElement.injector.get(ApollonDiagramApi);
                courseService = fixture.debugElement.injector.get(CourseManagementService);
                dialogService = fixture.debugElement.injector.get(TumAetUiDialogService);
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should load diagrams and course', () => {
        const apollonDiagrams: ApollonDiagram[] = [new ApollonDiagram(UMLDiagramType.ClassDiagram, course.id!), new ApollonDiagram(UMLDiagramType.ActivityDiagram, course.id!)];
        const courseResponse: HttpResponse<Course> = new HttpResponse({ body: course });

        vi.spyOn(apollonDiagramService, 'getDiagramsByCourse').mockReturnValue(of(apollonDiagrams));
        vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(courseResponse));

        fixture.detectChanges();
        expect(isEqual(fixture.componentInstance.apollonDiagrams(), apollonDiagrams)).toBeTruthy();
    });

    it('delete', () => {
        // setup
        const deleteSpy = vi.spyOn(apollonDiagramApi, 'deleteApollonDiagram').mockReturnValue(of(undefined));

        const apollonDiagrams = [];
        for (let i = 0; i < 3; i++) {
            const apollonDiagram = new ApollonDiagram(UMLDiagramType.ClassDiagram, course.id!);
            apollonDiagram.id = i;
            apollonDiagrams.push(apollonDiagram);
        }

        const diagramToDelete = apollonDiagrams[0];
        fixture.componentInstance.apollonDiagrams.set(apollonDiagrams);
        fixture.componentInstance.delete(diagramToDelete);
        expect(deleteSpy).toHaveBeenCalledWith(diagramToDelete.id, course.id);
        expect(fixture.componentInstance.apollonDiagrams().find((diagram) => diagram.id === diagramToDelete.id)).toBeFalsy();
    });

    it('openCreateDiagramDialog', () => {
        const onClose = new Subject<ApollonDiagram | undefined>();
        const openDialogSpy = vi.spyOn(dialogService, 'open').mockReturnValue({ onClose } as unknown as TumAetUiDialogRef);
        const handleOpenSpy = vi.spyOn(fixture.componentInstance, 'handleOpenDialogClick');

        fixture.componentInstance.openCreateDiagramDialog(course.id!);

        expect(openDialogSpy).toHaveBeenCalledOnce();
        // The kit dialog caps its width at the viewport, so the dialog stays within it on narrow screens.
        expect(openDialogSpy).toHaveBeenCalledWith(
            ApollonDiagramCreateFormComponent,
            expect.objectContaining({ size: 'medium', contentPadding: 'none', showHeader: false, autoFocus: 'first-tabbable' }),
        );

        // dismiss (undefined) must not open a diagram
        onClose.next(undefined);
        expect(handleOpenSpy).not.toHaveBeenCalled();

        // a created diagram opens the diagram view
        const createdDiagram = new ApollonDiagram(UMLDiagramType.ClassDiagram, course.id!);
        createdDiagram.id = 42;
        onClose.next(createdDiagram);
        expect(handleOpenSpy).toHaveBeenCalledWith(42);
    });

    it('getTitleForApollonDiagram', () => {
        const apollonDiagram = new ApollonDiagram(UMLDiagramType.ClassDiagram, course.id!);
        apollonDiagram.title = 'Title ';
        expect(fixture.componentInstance.getTitleForApollonDiagram(apollonDiagram)).toBe('Title');
    });

    it('handleOpenDialogClick', () => {
        const emitOpenDiagramSpy = vi.spyOn(fixture.componentInstance.openDiagram, 'emit');
        fixture.componentInstance.handleOpenDialogClick(1);
        expect(emitOpenDiagramSpy).toHaveBeenCalledWith(1);
    });

    it('should sort the loaded diagrams so the rows match the header sort indicator', () => {
        const sortService = fixture.debugElement.injector.get(SortService);
        const sortSpy = vi.spyOn(sortService, 'sortByProperty');
        const apollonDiagrams: ApollonDiagram[] = [new ApollonDiagram(UMLDiagramType.ClassDiagram, course.id!)];
        vi.spyOn(apollonDiagramService, 'getDiagramsByCourse').mockReturnValue(of(apollonDiagrams));
        vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));

        fixture.detectChanges();

        expect(sortSpy).toHaveBeenCalledWith(expect.any(Array), 'id', true);
        expect(fixture.componentInstance.apollonDiagrams()).not.toBe(apollonDiagrams);
    });

    it('sortRows should adopt the requested field and direction', () => {
        const sortService = fixture.debugElement.injector.get(SortService);
        const sortSpy = vi.spyOn(sortService, 'sortByProperty');
        const diagrams = [new ApollonDiagram(UMLDiagramType.ClassDiagram, course.id!)];
        fixture.componentInstance.apollonDiagrams.set(diagrams);

        fixture.componentInstance.sortRows({ field: 'title', order: -1 });

        expect(fixture.componentInstance.predicate()).toBe('title');
        expect(fixture.componentInstance.ascending()).toBe(false);
        expect(sortSpy).toHaveBeenCalledWith(expect.any(Array), 'title', false);

        fixture.componentInstance.sortRows({ field: 'title', order: 1 });

        expect(fixture.componentInstance.ascending()).toBe(true);
        expect(sortSpy).toHaveBeenLastCalledWith(expect.any(Array), 'title', true);
    });

    it('sortRows should replace the array reference so the signal notifies', () => {
        const diagrams = [new ApollonDiagram(UMLDiagramType.ClassDiagram, course.id!)];
        fixture.componentInstance.apollonDiagrams.set(diagrams);

        fixture.componentInstance.sortRows({ field: 'id', order: 1 });

        expect(fixture.componentInstance.apollonDiagrams()).not.toBe(diagrams);
    });

    it('handleCloseDiagramClick', () => {
        const emitCloseDialog = vi.spyOn(fixture.componentInstance.closeDialog, 'emit');
        fixture.componentInstance.handleCloseDiagramClick();
        expect(emitCloseDialog).toHaveBeenCalledOnce();
    });
});

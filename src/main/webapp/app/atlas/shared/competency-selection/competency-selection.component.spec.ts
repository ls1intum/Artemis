import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { Competency, CompetencyLearningObjectLink, CompetencyTaxonomy, CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { Subject, of, throwError } from 'rxjs';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MockProvider } from 'ng-mocks';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MODULE_FEATURE_ATLAS } from 'app/app.constants';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';

describe('CompetencySelection', () => {
    let fixture: ComponentFixture<CompetencySelectionComponent>;
    let component: CompetencySelectionComponent;
    let courseStorageService: CourseStorageService;
    let courseCompetencyService: CourseCompetencyService;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [CompetencySelectionComponent],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: {
                        snapshot: {
                            paramMap: convertToParamMap({ courseId: 1 }),
                        },
                    } as any as ActivatedRoute,
                },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                MockProvider(CourseStorageService, {
                    getCourse: () => ({ id: 1, competencies: [] }),
                }),
                MockProvider(CourseCompetencyService, {
                    getAllForCourse: () => of(new HttpResponse({ body: [] })),
                }),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });

        fixture = TestBed.createComponent(CompetencySelectionComponent);
        component = fixture.componentInstance;
        courseStorageService = TestBed.inject(CourseStorageService);
        courseCompetencyService = TestBed.inject(CourseCompetencyService);
        const profileService = TestBed.inject(ProfileService);

        const profileInfo = { activeModuleFeatures: [MODULE_FEATURE_ATLAS] } as ProfileInfo;
        const getProfileInfoMock = vi.spyOn(profileService, 'getProfileInfo');
        getProfileInfoMock.mockReturnValue(profileInfo);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should get competencies from cache', async () => {
        const nonOptional = { id: 1, optional: false } as Competency;
        const optional = { id: 2, optional: true } as Competency;
        const getCourseSpy = vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [nonOptional, optional] });
        const getAllForCourseSpy = vi.spyOn(courseCompetencyService, 'getAllForCourse');

        fixture.detectChanges();
        await fixture.whenStable();

        const selector = fixture.debugElement.nativeElement.querySelector('#competency-selector');
        expect(component.selectedCompetencyLinks()).toBeUndefined();
        expect(getCourseSpy).toHaveBeenCalledOnce();
        expect(getAllForCourseSpy).not.toHaveBeenCalled();
        expect(component.competencyLinks()).toHaveLength(2);
        expect(selector).not.toBeNull();
    });

    it('shows the guidance for the activity beside the competency choices', async () => {
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [{ id: 1, title: 'Programming Basics' }] });
        const guidance = 'Link the competencies this exercise assesses.';
        fixture.componentRef.setInput('description', guidance);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(fixture.nativeElement.querySelector('fieldset p').textContent).toContain(guidance);
    });

    describe('browsing competencies', () => {
        const competencies = Array.from({ length: 21 }, (_, index) => ({
            id: index + 1,
            title: 'Competency ' + (index + 1),
            description: index % 2 ? 'Compare algorithms' : 'Read diagrams',
            taxonomy: index % 2 ? CompetencyTaxonomy.ANALYZE : CompetencyTaxonomy.UNDERSTAND,
        }));

        const renderedIds = () =>
            Array.from((fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('#competency-selector tbody tr[data-testid]'), (row) => row.dataset.testid);
        const paginator = () => fixture.debugElement.query(By.directive(TumAetUiPaginatorComponent))?.componentInstance as TumAetUiPaginatorComponent | undefined;
        function search(value: string) {
            const input: HTMLInputElement = fixture.nativeElement.querySelector('[data-testid=competency-search]');
            input.value = value;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        }

        it.each([10, 11])('adds browsing controls only above ten available competencies (%i)', async (count) => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: competencies.slice(0, count) });
            fixture.detectChanges();
            await fixture.whenStable();
            expect(renderedIds()).toHaveLength(10);
            expect(!!fixture.nativeElement.querySelector('[data-testid=competency-search]')).toBe(count > 10);
            expect(!!paginator()).toBe(count > 10);
        });

        it('keeps the total number linked independent of the current matches and updates it when a filtered link changes', async () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies });
            vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key, params) =>
                key === 'artemisApp.competency.link.linkedTotal' ? String(params?.['count']) : String(key),
            );
            fixture.detectChanges();
            await fixture.whenStable();
            component.writeValue(competencies.slice(0, 6).map((competency) => new CompetencyLearningObjectLink(competency, 1)));
            fixture.detectChanges();
            const total = fixture.nativeElement.querySelector('[data-testid=competency-linked-total]');
            expect(total.textContent.trim()).toBe('6');
            fixture.debugElement.query(By.css('[data-testid=competency-linked-only]')).triggerEventHandler('ngModelChange', true);
            search('algorithms');
            expect(paginator()!.totalRecords()).toBe(3);
            expect(total.textContent.trim()).toBe('6');
            fixture.nativeElement.querySelector('[data-testid=competency-relevance-notLinked] input').click();
            fixture.detectChanges();
            expect(paginator()!.totalRecords()).toBe(2);
            expect(total.textContent.trim()).toBe('5');
        });

        it('changes the page size around the current first row and keeps the size control available', async () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies });
            fixture.detectChanges();
            await fixture.whenStable();
            paginator()!.pageChange.emit(2);
            fixture.detectChanges();
            paginator()!.pageSizeChange.emit(20);
            fixture.detectChanges();
            expect(paginator()!.page()).toBe(1);
            expect(renderedIds()).toEqual(['competency-21']);
            paginator()!.pageSizeChange.emit(50);
            fixture.detectChanges();
            expect(paginator()!.page()).toBe(0);
            expect(renderedIds()).toHaveLength(21);
        });

        it('combines full-list search, learning level and linked status without modifying the form', async () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies });
            const change = vi.fn();
            component.registerOnChange(change);
            fixture.detectChanges();
            await fixture.whenStable();
            component.writeValue([new CompetencyLearningObjectLink(competencies[19], 1)]);
            fixture.detectChanges();
            paginator()!.pageChange.emit(2);
            fixture.detectChanges();
            expect(renderedIds()).toEqual(['competency-21']);
            search('  AlGoRiThMs  ');
            expect(renderedIds()).toContain('competency-20');
            expect(renderedIds()).toHaveLength(10);
            const filter = fixture.debugElement.query(By.css('[data-testid=competency-level-filter]'));
            filter.triggerEventHandler('ngModelChange', CompetencyTaxonomy.UNDERSTAND);
            fixture.detectChanges();
            expect(renderedIds()).toEqual([]);
            expect(fixture.nativeElement.querySelector('[data-testid=competency-no-results]')).not.toBeNull();
            (fixture.nativeElement.querySelector('[data-testid=competency-clear-filters]') as HTMLButtonElement).click();
            fixture.detectChanges();
            expect(paginator()!.page()).toBe(0);
            fixture.debugElement.query(By.css('[data-testid=competency-linked-only]')).triggerEventHandler('ngModelChange', true);
            fixture.detectChanges();
            expect(renderedIds()).toEqual(['competency-20']);
            search('COMPETENCY 20');
            expect(renderedIds()).toEqual(['competency-20']);
            expect(component.selectedCompetencyLinks()?.[0].weight).toBe(1);
            expect(change).not.toHaveBeenCalled();
        });

        it('keeps off-page selections and falls back a page when its last linked item is removed', async () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies });
            fixture.detectChanges();
            await fixture.whenStable();
            component.writeValue(competencies.slice(0, 11).map((competency) => new CompetencyLearningObjectLink(competency, 1)));
            fixture.detectChanges();
            fixture.debugElement.query(By.css('[data-testid=competency-linked-only]')).triggerEventHandler('ngModelChange', true);
            fixture.detectChanges();
            paginator()!.pageChange.emit(1);
            fixture.detectChanges();
            expect(renderedIds()).toEqual(['competency-11']);
            (fixture.nativeElement.querySelector('[data-testid=competency-11] [data-testid=competency-relevance-notLinked] input') as HTMLInputElement).click();
            fixture.detectChanges();
            expect(renderedIds()).toHaveLength(10);
            expect(document.activeElement).toBe(fixture.nativeElement.querySelector('[data-testid=competency-search]'));
            expect(component.selectedCompetencyLinks()).toHaveLength(10);
            expect(component.selectedCompetencyLinks()?.every((link) => link.weight === 1)).toBe(true);
        });

        it('rechecks a partial cache before accepting or removing saved links', () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [competencies[0]] });
            const loaded = new Subject<HttpResponse<CourseCompetency[]>>();
            const request = vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(loaded);
            const saved = new CompetencyLearningObjectLink(competencies[20], 1);
            const foreign = new CompetencyLearningObjectLink({ id: 99 }, 0.25);
            component.writeValue([saved, foreign]);
            fixture.detectChanges();
            expect(request).toHaveBeenCalledExactlyOnceWith(1);
            loaded.next(new HttpResponse({ body: competencies }));
            fixture.detectChanges();
            component.setRelevance(component.competencyLinks()![0], 1);
            expect(component.selectedCompetencyLinks()?.map((link) => link.competency?.id)).toEqual([21, 1]);
            expect(component.selectedCompetencyLinks()?.[0].weight).toBe(1);
        });

        it('retains the saved weight when the form supplies links before cached competencies load', () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies });
            component.writeValue([new CompetencyLearningObjectLink(competencies[20], 1)]);
            fixture.detectChanges();
            const link = component.competencyLinks()!.find((item) => item.competency?.id === 21)!;
            expect(link.weight).toBe(1);
            component.setRelevance(link, 0.25);
            expect(component.selectedCompetencyLinks()?.[0].weight).toBe(0.25);
        });
    });

    it('should get competencies from service', () => {
        const nonOptional = { id: 1, optional: false } as Competency;
        const optional = { id: 2, optional: true } as Competency;
        const getCourseSpy = vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: undefined });
        const getAllForCourseSpy = vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [nonOptional, optional] })));

        fixture.detectChanges();

        expect(getCourseSpy).toHaveBeenCalledOnce();
        expect(getAllForCourseSpy).toHaveBeenCalledOnce();
        expect(component.competencyLinks()).toHaveLength(2);
        expect(component.competencyLinks()?.first()?.competency?.course).toBeUndefined();
        expect(component.competencyLinks()?.first()?.competency?.userProgress).toBeUndefined();
    });

    it('should set disabled when error during loading', () => {
        const getCourseSpy = vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: undefined });
        const getAllForCourseSpy = vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(throwError(() => ({ status: 404 })));
        const counts: number[] = [];
        component.availableCount.subscribe((count) => counts.push(count));

        fixture.detectChanges();

        expect(getCourseSpy).toHaveBeenCalledOnce();
        expect(getAllForCourseSpy).toHaveBeenCalledOnce();
        expect(component.disabled()).toBeTruthy();
        expect(counts).toEqual([0]);
    });

    it('omits the picker and its deferred controls when the course has no competencies', async () => {
        const getCourseSpy = vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [] });
        const getAllForCourseSpy = vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [] })));

        fixture.detectChanges();

        expect(getCourseSpy).toHaveBeenCalledOnce();
        expect(getAllForCourseSpy).toHaveBeenCalledOnce();
        expect(component.competencyLinks()).toHaveLength(0);
        expect(await fixture.getDeferBlocks()).toHaveLength(0);
        expect(fixture.nativeElement.querySelector('fieldset')).toBeNull();
    });

    it('should select competencies when value is written', () => {
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [{ id: 1, title: 'test' } as Competency] });

        fixture.detectChanges();

        component.writeValue([new CompetencyLearningObjectLink({ id: 1, title: 'other' } as Competency, 1)]);
        expect(component.selectedCompetencyLinks()).toHaveLength(1);
        expect(component.selectedCompetencyLinks()?.first()?.competency?.title).toBe('test');
    });

    it('should update link weight when value is written', () => {
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({
            competencies: [{ id: 1, title: 'test' } as Competency, { id: 2, title: 'testAgain' } as Prerequisite, { id: 3, title: 'testMore' } as Competency],
        });

        fixture.detectChanges();

        component.writeValue([
            new CompetencyLearningObjectLink({ id: 1, title: 'other' } as Competency, 0.5),
            new CompetencyLearningObjectLink({ id: 3, title: 'otherMore' } as Competency, 1),
        ]);
        expect(component.selectedCompetencyLinks()).toHaveLength(2);
        expect(component.selectedCompetencyLinks()?.first()?.weight).toBe(0.5);
        expect(component.selectedCompetencyLinks()?.last()?.weight).toBe(1);
    });

    it('should trigger change detection after loading competencies', () => {
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: undefined });

        fixture.detectChanges();
    });

    it('should select / unselect competencies', () => {
        const competency1 = { id: 1, optional: false } as Competency;
        const competency2 = { id: 2, optional: true } as Competency;
        const competency3 = { id: 3, optional: false } as Competency;
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [competency1, competency2, competency3] });

        fixture.detectChanges();
        expect(component.selectedCompetencyLinks()).toBeUndefined();

        component.setRelevance(new CompetencyLearningObjectLink(competency1, 1), 1);
        component.setRelevance(new CompetencyLearningObjectLink(competency2, 1), 1);
        component.setRelevance(new CompetencyLearningObjectLink(competency3, 1), 1);

        expect(component.selectedCompetencyLinks()).toHaveLength(3);
        expect(component.selectedCompetencyLinks()).toContainEqual(new CompetencyLearningObjectLink(competency3, 1));

        component.setRelevance(new CompetencyLearningObjectLink(competency2, 1), 'notLinked');

        expect(component.selectedCompetencyLinks()).toHaveLength(2);
        expect(component.selectedCompetencyLinks()).not.toContainEqual(new CompetencyLearningObjectLink(competency2, 1));

        component.setRelevance(new CompetencyLearningObjectLink(competency1, 1), 'notLinked');
        component.setRelevance(new CompetencyLearningObjectLink(competency3, 1), 'notLinked');

        expect(component.selectedCompetencyLinks()).toBeUndefined();
    });

    it('should register onchange', () => {
        const registerSpy = vi.fn();
        component.registerOnChange(registerSpy);
        component.setRelevance(new CompetencyLearningObjectLink({ id: 1 }, 1), 1);
        expect(registerSpy).toHaveBeenCalled();
    });

    it('should set disabled state', () => {
        component.disabled.set(true);
        component.setDisabledState?.(false);
        expect(component.disabled()).toBeFalsy();
    });

    it('should report the number of available competencies to consuming forms', () => {
        const counts: number[] = [];
        component.availableCount.subscribe((count) => counts.push(count));
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [{ id: 1 }, { id: 2 }] });
        fixture.detectChanges();
        expect(counts).toEqual([2]);
    });

    it('should keep selection, disabled controls and touched state connected to the form', async () => {
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [{ id: 1, title: 'Test' }] });
        const onTouched = vi.fn();
        const onChange = vi.fn();
        component.registerOnTouched(onTouched);
        component.registerOnChange(onChange);
        fixture.detectChanges();
        component.writeValue([new CompetencyLearningObjectLink({ id: 1 }, 0.5)]);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const radio = (key: string) => fixture.nativeElement.querySelector(`[data-testid=competency-relevance-${key}] input`) as HTMLInputElement;
        expect(radio('medium').checked).toBe(true);
        radio('high').click();
        fixture.detectChanges();
        expect(onChange).toHaveBeenCalledExactlyOnceWith([expect.objectContaining({ weight: 1 })]);
        radio('notLinked').click();
        fixture.detectChanges();
        expect(onChange).toHaveBeenLastCalledWith(undefined);
        expect(onTouched).toHaveBeenCalledTimes(2);

        component.setDisabledState?.(true);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
        expect(radio('notLinked').disabled).toBe(true);
        expect(radio('low').disabled).toBe(true);
    });

    describe('refreshWithLinks', () => {
        const competency1 = { id: 1, title: 'first' } as Competency;
        const competency2 = { id: 2, title: 'second' } as Competency;

        it('should reveal a consuming form section when a refresh adds the first available competency', () => {
            const counts: number[] = [];
            component.availableCount.subscribe((count) => counts.push(count));
            fixture.detectChanges();

            component.refreshWithLinks([new CompetencyLearningObjectLink(competency1, 0.5)]);
            component.refreshWithLinks([new CompetencyLearningObjectLink(competency1, 1)]);

            expect(counts).toEqual([0, 1]);
            expect(component.competencyLinks()).toHaveLength(1);
        });

        it('should not emit valueChange (regression: infinite valueChange loop with a parent that refreshes on valueChange)', () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [competency1, competency2] });
            fixture.detectChanges();
            const emitSpy = vi.spyOn(component.valueChange, 'emit');

            component.refreshWithLinks([new CompetencyLearningObjectLink(competency1, 0.5)]);

            expect(emitSpy).not.toHaveBeenCalled();
        });

        it('should merge new competencies and update selection, checkbox states and the form control', () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [competency1, competency2] });
            fixture.detectChanges();
            const onChangeSpy = vi.fn();
            component.registerOnChange(onChangeSpy);
            const createdCompetency = { id: 3, title: 'created by the checklist' } as Competency;

            component.refreshWithLinks([new CompetencyLearningObjectLink(competency1, 0.5), new CompetencyLearningObjectLink(createdCompetency, 1)]);

            expect(component.competencyLinks()).toHaveLength(3);
            expect(component.selectedCompetencyLinks()).toHaveLength(2);
            expect(component.selectedCompetencyLinks()?.first()?.weight).toBe(0.5);

            expect(onChangeSpy).toHaveBeenCalledWith(component.selectedCompetencyLinks());
        });

        it('should keep the AI provenance of refreshed links when the selection is edited afterwards', () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [competency1, competency2] });
            fixture.detectChanges();
            const emitSpy = vi.spyOn(component.valueChange, 'emit');

            component.refreshWithLinks([new CompetencyLearningObjectLink(competency1, 0.5, true)]);
            const competency2Link = component.competencyLinks()!.find((link) => link.competency?.id === competency2.id)!;
            component.setRelevance(competency2Link, 1);

            const emittedLinks = emitSpy.mock.lastCall![0]!;
            expect(emittedLinks.find((link) => link.competency?.id === competency1.id)?.generatedByAi).toBe(true);
            expect(emittedLinks.find((link) => link.competency?.id === competency2.id)?.generatedByAi).toBe(false);
        });

        it('should mark a link as manual when an AI-selected competency is ticked again by hand', () => {
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [competency1, competency2] });
            fixture.detectChanges();

            component.refreshWithLinks([new CompetencyLearningObjectLink(competency1, 0.5, true)]);
            const competency1Link = component.competencyLinks()!.find((link) => link.competency?.id === competency1.id)!;
            component.setRelevance(competency1Link, 'notLinked');
            component.setRelevance(competency1Link, 0.5);

            expect(component.selectedCompetencyLinks()?.first()?.generatedByAi).toBe(false);
        });

        it('should apply links that arrived while loading without emitting valueChange (regression: infinite valueChange loop)', () => {
            const competenciesLoaded = new Subject<HttpResponse<CourseCompetency[]>>();
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: undefined });
            vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(competenciesLoaded.asObservable());
            fixture.detectChanges();
            const emitSpy = vi.spyOn(component.valueChange, 'emit');

            component.refreshWithLinks([new CompetencyLearningObjectLink(competency1, 0.5)]);
            competenciesLoaded.next(new HttpResponse({ body: [competency1, competency2] }));

            expect(component.selectedCompetencyLinks()).toHaveLength(1);

            expect(emitSpy).not.toHaveBeenCalled();
        });
    });

    // Additional test suite for exercise creation integration
    describe('Exercise Creation Integration', () => {
        it('should emit value changes when competency is toggled', () => {
            const competency = { id: 1, title: 'Test Competency', optional: false } as Competency;
            vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({ competencies: [competency] });

            const emitSpy = vi.spyOn(component.valueChange, 'emit');

            fixture.detectChanges();

            component.setRelevance(new CompetencyLearningObjectLink(competency, 1), 1);

            expect(emitSpy).toHaveBeenCalled();
        });
    });
});

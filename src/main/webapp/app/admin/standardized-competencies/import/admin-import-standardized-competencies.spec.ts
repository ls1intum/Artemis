/**
 * Vitest tests for AdminImportStandardizedCompetenciesComponent.
 * Tests the import functionality for standardized competencies from JSON files.
 */
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective, MockModule, MockProvider } from 'ng-mocks';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';

import { AdminImportStandardizedCompetenciesComponent } from 'app/admin/standardized-competencies/import/admin-import-standardized-competencies.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { AlertService } from 'app/foundation/service/alert.service';
import { MAX_FILE_SIZE } from 'app/foundation/constants/input.constants';
import { KnowledgeAreaValidators } from 'app/atlas/shared/entities/standardized-competency.model';
import { StandardizedCompetencyCatalog } from 'app/openapi/model/standardized-competency-catalog';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { StandardizedCompetencyDetailComponent } from 'app/atlas/shared/standardized-competencies/standardized-competency-detail.component';
import { KnowledgeAreaTreeComponent } from 'app/atlas/shared/standardized-competencies/knowledge-area-tree.component';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

describe('AdminImportStandardizedCompetenciesComponent', () => {
    let componentFixture: ComponentFixture<AdminImportStandardizedCompetenciesComponent>;
    let component: AdminImportStandardizedCompetenciesComponent;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [AdminImportStandardizedCompetenciesComponent],
            providers: [
                MockProvider(AlertService),
                { provide: Router, useClass: MockRouter },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).overrideComponent(AdminImportStandardizedCompetenciesComponent, {
            set: {
                imports: [
                    ArtemisTranslatePipe,
                    MockModule(FontAwesomeModule),
                    MockComponent(StandardizedCompetencyDetailComponent),
                    MockComponent(KnowledgeAreaTreeComponent),
                    MockComponent(ButtonComponent),
                    MockComponent(TumAetUiButtonComponent),
                    MockComponent(TumAetUiMessageComponent),
                    MockDirective(TumAetUiTooltipDirective),
                    MockDirective(MarkdownDirective),
                ],
            },
        });
        await TestBed.compileComponents();
        componentFixture = TestBed.createComponent(AdminImportStandardizedCompetenciesComponent);
        component = componentFixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it.each([[[new File([''], 'f.txt')]], [[new File([''], 'f1.json'), new File([''], 'f2.json')]], [[{ name: 'f.json', size: MAX_FILE_SIZE + 1 } as File]]])(
        'should show error for invalid files',
        (files) => {
            const mockAlertService = TestBed.inject(AlertService);
            const errorSpy = vi.spyOn(mockAlertService, 'error');

            // Explicitly use any to avoid problems with event type
            const event: any = {
                target: {
                    files: files,
                },
            };

            component.onFileChange(event);
            expect(errorSpy).toHaveBeenCalledOnce();
        },
    );

    it('should not show error for valid file', () => {
        const mockAlertService = TestBed.inject(AlertService);
        const errorSpy = vi.spyOn(mockAlertService, 'error');

        // Explicitly use any to avoid problems with event type
        const event: any = {
            target: {
                files: [new File([''], 'f1.json')],
            },
        };

        component.onFileChange(event);
        expect(errorSpy).not.toHaveBeenCalled();
    });

    it.each([['invalid json syntax'], ['{"invalid": "because no knowledgeAreas"}'], ['{"knowledgeAreas": "invalid because this is not an array"}']])(
        'should not set import data for invalid json',
        (result) => {
            const mockAlertService = TestBed.inject(AlertService);
            const errorSpy = vi.spyOn(mockAlertService, 'error');
            component['fileReader'] = {
                result: result,
            } as FileReader;

            component['setImportDataAndCount']();

            expect(errorSpy).toHaveBeenCalled();
            expect(component['importData']()).toBeUndefined();
        },
    );

    it('should set import data', () => {
        const result: StandardizedCompetencyCatalog = {
            knowledgeAreas: [
                {
                    title: 'ka1',
                    shortTitle: 'ka1',
                    children: [
                        {
                            title: 'ka2',
                            shortTitle: 'ka2',
                            children: [{ title: 'ka3', shortTitle: 'ka3' }],
                            competencies: [{ title: 'c4' }, { title: 'c5' }],
                        },
                    ],
                    competencies: [{ title: 'c1' }, { title: 'c2' }, { title: 'c3' }],
                },
                {
                    title: 'ka4',
                    shortTitle: 'ka4',
                    children: [],
                    competencies: [],
                },
            ],
            sources: [
                {
                    id: 1,
                    title: 'any source',
                    author: 'any author',
                },
            ],
        };
        component['fileReader'] = {
            result: JSON.stringify(result),
        } as FileReader;
        const expectedCount = { knowledgeAreas: 4, competencies: 5 };

        component['setImportDataAndCount']();

        expect(component['importCount']()).toEqual(expectedCount);
    });

    it('should give the entries of the preview their own ids and leave the import data unchanged', () => {
        const result: StandardizedCompetencyCatalog = {
            knowledgeAreas: [
                { title: 'ka1', shortTitle: 'ka1', children: [{ title: 'ka2', shortTitle: 'ka2' }], competencies: [{ title: 'c1' }] },
                { title: 'ka3', shortTitle: 'ka3' },
            ],
            sources: [],
        };
        component['fileReader'] = { result: JSON.stringify(result) } as FileReader;

        component['setImportDataAndCount']();

        const [first, second] = component['dataSource']().data;
        const ids = [first.id, first.competencies![0].id, first.children![0].id, second.id];
        expect(new Set(ids).size).toBe(4);
        expect(ids).not.toContain(undefined);
        expect(component['importData']()).toEqual(result);
    });

    it('should send the catalog of the file unchanged and navigate on successful competency import', () => {
        const mockRouter = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(mockRouter, 'navigate');
        const catalog: StandardizedCompetencyCatalog = {
            knowledgeAreas: [
                {
                    title: 'ka1',
                    shortTitle: 'ka1',
                    children: [{ title: 'ka2', shortTitle: 'ka2' }],
                    competencies: [{ title: 'c1', description: 'd', taxonomy: 'APPLY', version: '1.0.0', sourceId: 4 }],
                },
            ],
            sources: [{ id: 4, title: 'book', author: 'author', uri: 'http://localhost' }],
        };
        component['fileReader'] = { result: JSON.stringify(catalog) } as FileReader;
        component['setImportDataAndCount']();

        component.importCompetencies();
        const request = TestBed.inject(HttpTestingController).expectOne({ method: 'PUT', url: '/api/atlas/admin/standardized-competencies/import' });
        expect(request.request.body).toEqual(catalog);
        expect(navigateSpy).not.toHaveBeenCalled();
        request.flush(null);

        expect(navigateSpy).toHaveBeenCalledOnce();
    });

    it('should cancel', () => {
        const mockRouter = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(mockRouter, 'navigate');

        component.cancel();

        expect(navigateSpy).toHaveBeenCalledOnce();
    });

    it('should toggle collapse', () => {
        component['isCollapsed'].set(false);

        component.toggleCollapse();

        expect(component['isCollapsed']()).toBe(true);
    });

    describe('validateImportData', () => {
        it('should not set import data for knowledge area missing title', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [{ shortTitle: 'KA' }],
                    sources: [],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()).toBeUndefined();
            expect(component['validationErrors']()).toHaveLength(1);
        });

        it('should not set import data for knowledge area with shortTitle too long', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [{ title: 'KA', shortTitle: 'A'.repeat(KnowledgeAreaValidators.SHORT_TITLE_MAX + 1) }],
                    sources: [],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()).toBeUndefined();
            expect(component['validationErrors']()).toSatisfy((errors: string[]) => errors.some((e) => e.includes('shortTitleTooLong')));
        });

        it('should not set import data for competency missing title', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [{ title: 'KA', shortTitle: 'KA', competencies: [{ description: 'no title' }] }],
                    sources: [],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()).toBeUndefined();
            expect(component['validationErrors']()).toSatisfy((errors: string[]) => errors.some((e) => e.includes('titleRequired')));
        });

        it('should not set import data for invalid taxonomy', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [{ title: 'KA', shortTitle: 'KA', competencies: [{ title: 'C', taxonomy: 'INVALID' }] }],
                    sources: [],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()).toBeUndefined();
            expect(component['validationErrors']()).toSatisfy((errors: string[]) => errors.some((e) => e.includes('taxonomyInvalid')));
        });

        it('should not set import data when sourceId does not match any source', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [{ title: 'KA', shortTitle: 'KA', competencies: [{ title: 'C', sourceId: 999 }] }],
                    sources: [{ id: 1, title: 'Source', author: 'Author' }],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()).toBeUndefined();
            expect(component['validationErrors']()).toSatisfy((errors: string[]) => errors.some((e) => e.includes('sourceIdInvalid')));
        });

        it('should set import data for valid data with no validation errors', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [
                        {
                            title: 'KA',
                            shortTitle: 'KA',
                            competencies: [{ title: 'C', taxonomy: 'REMEMBER', sourceId: 1 }],
                        },
                    ],
                    sources: [{ id: 1, title: 'Source', author: 'Author' }],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()?.knowledgeAreas).toHaveLength(1);
            expect(component['validationErrors']()).toHaveLength(0);
        });

        it('should not set import data when source is missing title', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [{ title: 'KA', shortTitle: 'KA' }],
                    sources: [{ id: 1, author: 'Author' }],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()).toBeUndefined();
            expect(component['validationErrors']()).toSatisfy((errors: string[]) => errors.some((e) => e.includes('sourceTitleRequired')));
        });

        it('should not set import data when source is missing author', () => {
            component['fileReader'] = {
                result: JSON.stringify({
                    knowledgeAreas: [{ title: 'KA', shortTitle: 'KA' }],
                    sources: [{ id: 1, title: 'Source' }],
                }),
            } as FileReader;

            component['setImportDataAndCount']();

            expect(component['importData']()).toBeUndefined();
            expect(component['validationErrors']()).toSatisfy((errors: string[]) => errors.some((e) => e.includes('sourceAuthorRequired')));
        });
    });

    it('should open details', () => {
        component['importData'].set({ knowledgeAreas: [], sources: [{ id: 1, title: 'any source' }] });
        const competencyToOpen = { id: 2, isVisible: true, sourceId: 1 };
        const knowledgeAreaTitle = 'knowledgeArea';

        component['openCompetencyDetails'](competencyToOpen, knowledgeAreaTitle);

        expect(component['selectedCompetency']()).toEqual(competencyToOpen);
        expect(component['knowledgeAreaTitle']()).toEqual(knowledgeAreaTitle);
        expect(component['sourceString']()).toBeTruthy();
    });

    it('should close details', () => {
        component['selectedCompetency'].set({ id: 2, isVisible: true });

        component['closeCompetencyDetails']();

        expect(component['selectedCompetency']()).toBeUndefined();
        expect(component['knowledgeAreaTitle']()).toBe('');
    });
});

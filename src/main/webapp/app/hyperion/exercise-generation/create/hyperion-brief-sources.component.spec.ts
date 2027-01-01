import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { HyperionBriefSourcesComponent } from './hyperion-brief-sources.component';

const COMPETENCIES = '/api/atlas/courses/7/competencies';
const SOURCE = 'artemisApp.hyperion.generation.briefSources.';
const FIRST = { id: 5, title: 'Conditions', taxonomy: 'APPLY', description: 'Handle inclusive ranges.', progress: { confidence: 99 } };
const SECOND = { id: 9, title: 'Design' };

describe('HyperionBriefSourcesComponent', () => {
    let fixture: ComponentFixture<HyperionBriefSourcesComponent>;
    let component: HyperionBriefSourcesComponent;
    let http: HttpTestingController;

    function setup(atlas = true) {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => atlas } },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(HyperionBriefSourcesComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', 7);
        fixture.componentRef.setInput('brief', '');
        fixture.componentRef.setInput('maximumLength', 8000);
        fixture.detectChanges();
    }

    function goals() {
        component.source.set('goals');
        fixture.detectChanges();
        return http.expectOne(COMPETENCIES);
    }

    afterEach(() => http.verify());

    it.each(['template', 'postage', 'account', 'stations', 'stack', 'booking', 'routes'] as const)('inserts the localized %s only on request', (example) => {
        setup();
        const translate = TestBed.inject(TranslateService);
        const insert = vi.fn();
        component.brief.subscribe(insert);
        component.source.set(example);
        fixture.detectChanges();
        expect(insert).not.toHaveBeenCalled();
        component.insert();
        expect(insert).toHaveBeenCalledExactlyOnceWith(translate.instant(SOURCE + example + '.text'));
        expect(component.source()).toBeUndefined();
        component.insert();
        expect(insert).toHaveBeenCalledTimes(1);
    });

    it('keeps the existing text and refuses to truncate an addition', () => {
        setup(false);
        const previous = 'Keep this example.';
        component.brief.set(previous);
        component.source.set('stations');
        fixture.componentRef.setInput('maximumLength', previous.length);
        fixture.detectChanges();
        component.insert();
        expect(component.brief()).toBe(previous);
        expect(fixture.nativeElement.textContent).toContain(SOURCE + 'tooLong');
        fixture.componentRef.setInput('maximumLength', 8000);
        fixture.detectChanges();
        component.insert();
        expect(component.brief()).toBe(previous + '\n\n' + TestBed.inject(TranslateService).instant(SOURCE + 'stations.text'));
    });

    it('never requests competencies without Atlas', () => {
        setup(false);
        component.source.set('goals');
        fixture.detectChanges();
        http.expectNone(COMPETENCIES);
        component.insert();
        expect(component.brief()).toBe('');
    });

    it('fetches on demand and only includes the selected learning content', async () => {
        setup();
        http.expectNone(COMPETENCIES);
        goals().flush([FIRST, SECOND, { id: 11, title: 'Excluded' }, { id: 12, title: ' ' }]);
        await fixture.whenStable();
        component.selected.set([5, 9, 12]);
        component.insert();
        const translate = TestBed.inject(TranslateService);
        expect(component.brief()).toBe(
            translate.instant(SOURCE + 'objectives') +
                '\n- Conditions (' +
                translate.instant('artemisApp.courseCompetency.taxonomies.APPLY') +
                ') — Handle inclusive ranges.\n- Design',
        );
    });

    it('keeps each competency on one line when appending multiline Markdown to an instructor brief', async () => {
        setup();
        const brief = 'Create a parcel calculator.\n\n  Leave the method body empty.';
        component.brief.set(brief);
        const competency = { type: 'competency', masteryThreshold: 80, optional: false, generatedByAi: false };
        goals().flush([
            { ...competency, id: 5, title: 'Conditions', taxonomy: 'APPLY', description: 'Check **boundaries**.\r\n\r\n- Include the upper limit.\n- Reject negative weights.' },
            { ...competency, id: 9, title: 'Testing', taxonomy: 'CREATE', description: '  Test valid inputs.\n\tTest *invalid* inputs.  ' },
        ]);
        await fixture.whenStable();
        component.selected.set([5, 9]);
        component.insert();
        const translate = TestBed.inject(TranslateService);
        expect(component.brief()).toBe(
            [
                brief,
                '',
                translate.instant(SOURCE + 'objectives'),
                '- Conditions (' +
                    translate.instant('artemisApp.courseCompetency.taxonomies.APPLY') +
                    ') — Check **boundaries**. - Include the upper limit. - Reject negative weights.',
                '- Testing (' + translate.instant('artemisApp.courseCompetency.taxonomies.CREATE') + ') — Test valid inputs. Test *invalid* inputs.',
            ].join('\n'),
        );
    });

    it('drops previous choices and cancels outstanding requests on a course change', () => {
        setup();
        const previous = goals();
        component.selected.set([5]);
        fixture.componentRef.setInput('courseId', 8);
        fixture.detectChanges();
        expect(previous.cancelled).toBe(true);
        expect(component.source()).toBeUndefined();
        expect(component.selected()).toEqual([]);
        component.source.set('goals');
        fixture.detectChanges();
        http.expectOne('/api/atlas/courses/8/competencies').flush([SECOND]);
    });

    it.each(['empty', 'failed'])('leaves examples usable if the list is %s', async (state) => {
        setup();
        const request = goals();
        if (state === 'empty') {
            request.flush([]);
        } else {
            request.flush(null, { status: 503, statusText: 'Unavailable' });
        }
        await fixture.whenStable();
        fixture.detectChanges();
        expect(fixture.nativeElement.textContent).toContain(SOURCE + state);
        component.source.set('postage');
        component.insert();
        expect(component.brief()).toContain('postage.text');
    });
});

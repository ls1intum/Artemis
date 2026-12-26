import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LlmSelectionInfoComponent } from './llm-selection-info.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { MockDirective } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import english from '../../i18n/en/llmSelectionInfo.json';
import german from '../../i18n/de/llmSelectionInfo.json';

describe('LlmSelectionInfoComponent', () => {
    let component: LlmSelectionInfoComponent;
    let fixture: ComponentFixture<LlmSelectionInfoComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LlmSelectionInfoComponent, MockDirective(TranslateDirective)],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(LlmSelectionInfoComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should render one titled section per topic in order', () => {
        const sections = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('section'));

        expect(sections.map((section) => section.getAttribute('aria-labelledby'))).toEqual(['ai-info-cloud', 'ai-info-local', 'ai-info-none', 'ai-info-change', 'ai-info-storage']);
        sections.forEach((section) => {
            const heading = section.querySelector('h2')!;
            expect(heading.id).toBe(section.getAttribute('aria-labelledby'));
        });
    });

    it('should list the points of each option with an icon', () => {
        const itemCount = (id: string) => fixture.nativeElement.querySelectorAll(`section[aria-labelledby="ai-info-${id}"] li`).length;

        // cloud: 3 + 3 + 4 + 4, local: 4 + 3, no AI: 6 + 3 + 4, storage: 3
        expect(itemCount('cloud')).toBe(14);
        expect(itemCount('local')).toBe(7);
        expect(itemCount('none')).toBe(13);
        expect(itemCount('change')).toBe(0);
        expect(itemCount('storage')).toBe(3);
        const items = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('li'));
        expect(items.every((item) => item.querySelector('svg[aria-hidden="true"]') !== null)).toBe(true);
    });

    it('should mark benefits, limits and missing features with different icons', () => {
        const iconClass = (id: string, index: number) =>
            fixture.nativeElement.querySelectorAll(`section[aria-labelledby="ai-info-${id}"] li`)[index].querySelector('svg').getAttribute('class');

        expect(iconClass('local', 0)).toContain('text-state-success');
        expect(iconClass('local', 4)).toContain('text-state-info');
        expect(iconClass('none', 6)).toContain('text-state-danger');
        expect(iconClass('storage', 0)).toContain('text-muted-color');
    });

    it('should only use translation keys that exist in English and German', () => {
        type Section = {
            headingKey: string;
            paragraphs: { headingKey?: string; textKey: string }[];
            lists: { headingKey?: string; items: { titleKey?: string; textKey: string }[] }[];
        };
        const sections = (component as unknown as { sections: Section[] }).sections;
        const keys = sections.flatMap((section) => [
            section.headingKey,
            ...section.paragraphs.flatMap((paragraph) => [paragraph.headingKey, paragraph.textKey]),
            ...section.lists.flatMap((list) => [list.headingKey, ...list.items.flatMap((item) => [item.titleKey, item.textKey])]),
        ]);
        const usedKeys = keys.filter((usedKey): usedKey is string => usedKey !== undefined);

        // 5 section headings, 6 paragraph headings, 8 paragraph texts, 9 list headings, 37 item texts and 21 lead-ins
        expect(usedKeys).toHaveLength(86);
        for (const usedKey of usedKeys) {
            const name = usedKey.replace('artemisApp.aiExperienceInfo.', '');
            expect(typeof (english.artemisApp.aiExperienceInfo as Record<string, string>)[name], usedKey).toBe('string');
            expect(typeof (german.artemisApp.aiExperienceInfo as Record<string, string>)[name], usedKey).toBe('string');
        }
    });

    it('should have the correct selector', () => {
        // Angular's Ivy compiler no longer populates the legacy `__annotations__` reflection metadata;
        // the component's selector is exposed via the compiled `ɵcmp` definition instead.
        const componentDef = (component.constructor as any)['ɵcmp'];
        expect(componentDef?.selectors?.[0]?.[0]).toBe('jhi-llm-selection-info');
    });
});

import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CompetencySearchComponent } from 'app/atlas/manage/import/competency-search.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';

describe('CompetencySearchComponent', () => {
    let componentFixture: ComponentFixture<CompetencySearchComponent>;
    let component: CompetencySearchComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [CompetencySearchComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, provideHttpClient(), provideHttpClientTesting()],
        })
            .compileComponents()
            .then(() => {
                componentFixture = TestBed.createComponent(CompetencySearchComponent);
                component = componentFixture.componentInstance;
                component.search.set({
                    title: '',
                    semester: '',
                    courseTitle: '',
                    description: '',
                });
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        componentFixture.detectChanges();
        expect(component).toBeDefined();
    });

    it('should update the filter while the user types', () => {
        componentFixture.detectChanges();
        const input: HTMLInputElement = componentFixture.nativeElement.querySelector('[data-testid="competency-search-title"] input');
        input.value = 'classes';
        input.dispatchEvent(new Event('input'));
        expect(component.search()).toEqual({ title: 'classes', description: '', courseTitle: '', semester: '' });
    });

    it('should show the other fields on demand and clear them when they are hidden', () => {
        componentFixture.detectChanges();
        const filterButton: HTMLButtonElement = componentFixture.nativeElement.querySelector('[data-testid="competency-search-filter"] button');
        expect(componentFixture.nativeElement.querySelector('#course-title-input')).toBeNull();

        filterButton.click();
        componentFixture.detectChanges();
        expect(componentFixture.nativeElement.querySelector('#course-title-input')).not.toBeNull();
        component.search.set({ title: 'title', description: 'description', courseTitle: 'course', semester: 'WS26/27' });

        filterButton.click();
        componentFixture.detectChanges();
        expect(componentFixture.nativeElement.querySelector('#course-title-input')).toBeNull();
        expect(component.search()).toEqual({ title: 'title', description: '', courseTitle: '', semester: '' });
    });
});

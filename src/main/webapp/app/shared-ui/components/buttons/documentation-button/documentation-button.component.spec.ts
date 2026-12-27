import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { MockPipe, MockProvider } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { By } from '@angular/platform-browser';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBookOpen } from '@fortawesome/free-solid-svg-icons/faBookOpen';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';

describe('DocumentationButtonComponent', () => {
    let fixture: ComponentFixture<DocumentationButtonComponent>;
    let comp: DocumentationButtonComponent;
    let translateService: TranslateService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [FaIconComponent, DocumentationButtonComponent, MockPipe(ArtemisTranslatePipe)],
            providers: [MockProvider(TranslateService)],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(DocumentationButtonComponent);
                translateService = TestBed.inject(TranslateService);
                comp = fixture.componentInstance;
                fixture.componentRef.setInput('type', 'Course');
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
    });

    it('should show a book, not the sign of an information', () => {
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.directive(FaIconComponent)).componentInstance.icon()).toBe(faBookOpen);
    });

    it('should return the correct translation string', () => {
        fixture.detectChanges();

        const translateServiceSpy = vi.spyOn(translateService, 'instant');

        comp.getTooltipForType();

        expect(translateServiceSpy).toHaveBeenCalledTimes(2);
        expect(translateServiceSpy).toHaveBeenCalledWith('artemisApp.documentationLinks.prefix');
        expect(translateServiceSpy).toHaveBeenCalledWith('artemisApp.documentationLinks.course');
    });

    it('should render the correct documentation link for generate competencies', () => {
        fixture.componentRef.setInput('type', 'GenerateCompetencies');
        fixture.detectChanges();

        const anchor: HTMLAnchorElement | null = fixture.nativeElement.querySelector('a');

        expect(anchor).not.toBeNull();
        expect(anchor?.getAttribute('href')).toBe('https://docs.artemis.tum.de/instructor/analytics/adaptive-learning#generate-competencies');
    });
});

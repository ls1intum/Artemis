import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ImportCompetenciesComponent } from 'app/atlas/manage/import/import-competencies.component';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { of } from 'rxjs';
import { CompetencyWithTailRelationDTO } from 'app/atlas/shared/entities/competency.model';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';

describe('ImportCompetenciesComponent', () => {
    let componentFixture: ComponentFixture<ImportCompetenciesComponent>;
    let component: ImportCompetenciesComponent;
    let competencyService: CompetencyService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ImportCompetenciesComponent],
            declarations: [],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: {
                        snapshot: { paramMap: convertToParamMap({ courseId: 1 }) },
                    } as ActivatedRoute,
                },
                { provide: Router, useClass: MockRouter },
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        componentFixture = TestBed.createComponent(ImportCompetenciesComponent);
        component = componentFixture.componentInstance;
        competencyService = TestBed.inject(CompetencyService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        componentFixture.detectChanges();
        expect(component).toBeDefined();
    });

    it('should import competencies on submit', () => {
        const competencyDTOs = [new CompetencyWithTailRelationDTO(), new CompetencyWithTailRelationDTO()];
        const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');
        const importBulkSpy = vi.spyOn(competencyService, 'importBulk').mockReturnValue(of(competencyDTOs));
        const router: Router = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(router, 'navigate');

        component.onSubmit();

        expect(importBulkSpy).toHaveBeenCalled();
        expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.competency.import.success', { numCompetencies: 2 });
        expect(navigateSpy).toHaveBeenCalled();
    });
});

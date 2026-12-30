import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import {
    KnowledgeAreaDTO,
    KnowledgeAreaForTree,
    KnowledgeAreaValidators,
    SourceValidators,
    StandardizedCompetencyForTree,
    StandardizedCompetencyValidators,
    convertToKnowledgeAreaForTree,
    sourceToString,
} from 'app/atlas/shared/entities/standardized-competency.model';
import { MAX_FILE_SIZE } from 'app/foundation/constants/input.constants';
import { AlertService } from 'app/foundation/service/alert.service';
import { knowledgeAreaForView } from 'app/atlas/shared/standardized-competencies/standardized-competency-api.mapper';
import { AdminStandardizedCompetencyApi } from 'app/openapi/api/admin-standardized-competency-api';
import { KnowledgeAreaForCatalog } from 'app/openapi/model/knowledge-area-for-catalog';
import { Source } from 'app/openapi/model/source';
import { StandardizedCompetencyCatalog } from 'app/openapi/model/standardized-competency-catalog';
import { StandardizedCompetencyForCatalog } from 'app/openapi/model/standardized-competency-for-catalog';
import { HttpErrorResponse } from '@angular/common/http';
import { onError } from 'app/foundation/util/global.utils';
import { ActivatedRoute, Router } from '@angular/router';
import { CompetencyTaxonomy, getIcon } from 'app/atlas/shared/entities/competency.model';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TranslateService } from '@ngx-translate/core';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { StandardizedCompetencyDetailComponent } from 'app/atlas/shared/standardized-competencies/standardized-competency-detail.component';
import { KnowledgeAreaTreeComponent, KnowledgeAreaTreeDataSource } from 'app/atlas/shared/standardized-competencies/knowledge-area-tree.component';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { parseJson } from 'app/foundation/util/json.util';

interface ImportCount {
    knowledgeAreas: number;
    competencies: number;
}

/**
 * Component for importing standardized competencies from a JSON file.
 * Allows previewing and validating the import data before submission.
 */
@Component({
    selector: 'jhi-admin-import-standardized-competencies',
    templateUrl: './admin-import-standardized-competencies.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        FontAwesomeModule,
        TumAetUiTooltipDirective,
        ArtemisTranslatePipe,
        TranslateDirective,
        MarkdownDirective,
        StandardizedCompetencyDetailComponent,
        KnowledgeAreaTreeComponent,
        AdminTitleBarTitleDirective,
        TumAetUiMessageComponent,
        TumAetUiButtonComponent,
    ],
})
export class AdminImportStandardizedCompetenciesComponent {
    private alertService = inject(AlertService);
    private adminStandardizedCompetencyApi = inject(AdminStandardizedCompetencyApi);
    private activatedRoute = inject(ActivatedRoute);
    private router = inject(Router);
    private translateService = inject(TranslateService);

    /** Whether import is loading */
    protected readonly isLoading = signal(false);
    /** Whether the help section is collapsed */
    protected readonly isCollapsed = signal(false);
    /** Selected competency for details view */
    protected readonly selectedCompetency = signal<StandardizedCompetencyForTree | undefined>(undefined);
    /** Title of the knowledge area belonging to the selected competency */
    protected readonly knowledgeAreaTitle = signal('');
    /** Source string for the selected competency */
    protected readonly sourceString = signal('');
    /** Import data from JSON file */
    protected readonly importData = signal<StandardizedCompetencyCatalog | undefined>(undefined);
    /** Count of knowledge areas and competencies to import */
    protected readonly importCount = signal<ImportCount | undefined>(undefined);
    /** Validation errors found in the parsed import data */
    protected readonly validationErrors = signal<string[]>([]);
    protected readonly dataSource = signal<KnowledgeAreaTreeDataSource>({ data: [] });
    private fileReader: FileReader = new FileReader();
    private readonly validationTranslationBase = 'artemisApp.standardizedCompetency.manage.import.error.validation';
    private readonly labelsBase = `${this.validationTranslationBase}.labels`;

    //Icons
    protected readonly faFileImport = faFileImport;
    protected readonly faBan = faBan;
    protected readonly faQuestionCircle = faQuestionCircle;
    protected readonly faChevronRight = faChevronRight;
    //Other constants
    protected readonly getIcon = getIcon;
    protected readonly importExample = `\`\`\`json
{
    "knowledgeAreas": [{
        "title": "Artificial Intelligence",
        "shortTitle": "AI",
        "description": "AI is a field in computer science...",
        "competencies": [{
            "title": "Machine Learning",
            "description": "1. Explain examples of machine learning tasks \\n2. ....",
            "taxonomy": "UNDERSTAND",
            "sourceId": 1
        }],
        "children": []
    }],
    "sources": [{
        "id": 1,
        "title": "Book about machine learning",
        "author": "Doe, Mustermann, et al.",
        "uri": "http://localhost"
    }]
}
\`\`\``;

    /**
     * Verifies the file (only .json, smaller than 20 MB) and then tries to read the importData from it
     *
     * @param event the event triggered by changing the file
     */
    onFileChange(event: Event) {
        this.dataSource.set({ data: [] });
        const input = event.target as HTMLInputElement;
        if (input.files?.length) {
            const fileList: FileList = input.files;
            if (fileList.length != 1) {
                this.alertService.error('artemisApp.standardizedCompetency.manage.import.error.fileCount');
                return;
            }
            const file = fileList[0];
            if (!file.name.toLowerCase().endsWith('.json')) {
                this.alertService.error('artemisApp.standardizedCompetency.manage.import.error.fileExtension');
                return;
            } else if (file.size > MAX_FILE_SIZE) {
                this.alertService.error('artemisApp.standardizedCompetency.manage.import.error.fileTooBig');
                return;
            } else {
                this.fileReader.readAsText(file);
                this.fileReader.onload = () => this.setImportDataAndCount();
            }
        }
    }

    protected openCompetencyDetails(competency: StandardizedCompetencyForTree, knowledgeAreaTitle: string) {
        const data = this.importData();
        const source = data?.sources?.find((source) => source.id === competency.sourceId);
        this.sourceString.set(source ? sourceToString(source) : '');
        this.knowledgeAreaTitle.set(knowledgeAreaTitle);
        this.selectedCompetency.set(competency);
    }

    protected closeCompetencyDetails() {
        this.sourceString.set('');
        this.knowledgeAreaTitle.set('');
        this.selectedCompetency.set(undefined);
    }

    importCompetencies(): void {
        const catalog = this.importData();
        if (!catalog) {
            return;
        }
        this.isLoading.set(true);
        this.adminStandardizedCompetencyApi.importStandardizedCompetencyCatalog(catalog).subscribe({
            next: () => {
                this.isLoading.set(false);
                this.alertService.success('artemisApp.standardizedCompetency.manage.import.success');
                void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
            },
            error: (error: HttpErrorResponse) => {
                onError(this.alertService, error);
                this.isLoading.set(false);
            },
        });
    }

    toggleCollapse() {
        this.isCollapsed.update((collapsed) => !collapsed);
    }

    cancel() {
        void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
    }

    /**
     * Sets the importData and counts the knowledgeAreas and standardizedCompetencies contained.
     */
    private setImportDataAndCount(): void {
        this.importData.set(undefined);
        this.importCount.set({ knowledgeAreas: 0, competencies: 0 });
        this.validationErrors.set([]);

        let parsedData: StandardizedCompetencyCatalog | undefined;
        try {
            parsedData = parseJson<StandardizedCompetencyCatalog>(this.fileReader.result as string);
            this.importData.set(parsedData);
        } catch (e) {
            this.alertService.error('artemisApp.standardizedCompetency.manage.import.error.fileSyntax');
        }
        try {
            if (parsedData) {
                if (!parsedData.knowledgeAreas) {
                    throw new Error('The import file has no knowledge areas');
                }
                const knowledgeAreas = parsedData.knowledgeAreas.map(knowledgeAreaForView);
                const count = this.countKnowledgeAreasAndCompetencies({ children: knowledgeAreas });
                count.knowledgeAreas -= 1;
                this.importCount.set(count);
                const treeData = knowledgeAreas.map((knowledgeArea) => convertToKnowledgeAreaForTree(knowledgeArea));
                this.assignTreeIds(treeData);
                this.dataSource.set({ data: treeData });
            }
        } catch (e) {
            parsedData = undefined;
            this.importData.set(undefined);
            this.alertService.error('artemisApp.standardizedCompetency.manage.import.error.fileStructure');
        }
        if (parsedData) {
            const errors = this.validateImportData(parsedData);
            if (errors.length > 0) {
                this.validationErrors.set(errors);
                this.importData.set(undefined);
                this.importCount.set(undefined);
                this.dataSource.set({ data: [] });
            } else {
                this.validationErrors.set([]);
            }
        }
    }

    /**
     * The tree tells its entries apart by their id, and the entries of a file have none before the import.
     * The ids are set on the copies for the tree only, so they are not part of the import.
     */
    private assignTreeIds(knowledgeAreas: KnowledgeAreaForTree[], nextId = 1): number {
        for (const knowledgeArea of knowledgeAreas) {
            knowledgeArea.id = nextId++;
            for (const competency of knowledgeArea.competencies ?? []) {
                competency.id = nextId++;
            }
            nextId = this.assignTreeIds(knowledgeArea.children ?? [], nextId);
        }
        return nextId;
    }

    /**
     * Validates the parsed import data against server-side constraints.
     * Returns an array of i18n-translated error strings; empty array means valid.
     */
    private validateImportData(data: StandardizedCompetencyCatalog): string[] {
        const errors: string[] = [];
        const sources = data.sources ?? [];
        const knowledgeAreas = data.knowledgeAreas ?? [];
        if (!Array.isArray(sources) || !Array.isArray(knowledgeAreas)) {
            return [this.translateService.instant('artemisApp.standardizedCompetency.manage.import.error.fileStructure')];
        }
        const sourceIds = new Set(sources.map((s) => s.id));
        sources.forEach((source, index) => this.validateSource(source, index + 1, errors));
        for (const ka of knowledgeAreas) {
            this.validateKnowledgeArea(ka, errors, sourceIds);
        }
        return errors;
    }

    private validateSource(source: Source, index: number, errors: string[]): void {
        const title = source.title;
        const label = title || `#${index}`;
        if (!title) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.sourceTitleRequired`, { index }));
        } else if (title.length > SourceValidators.FIELD_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.sourceTitleTooLong`, { title, max: SourceValidators.FIELD_MAX }));
        }
        if (!source.author) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.sourceAuthorRequired`, { title: label }));
        } else if (source.author.length > SourceValidators.FIELD_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.sourceAuthorTooLong`, { title: label, max: SourceValidators.FIELD_MAX }));
        }
        if (source.uri && source.uri.length > SourceValidators.FIELD_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.sourceUriTooLong`, { title: label, max: SourceValidators.FIELD_MAX }));
        }
    }

    private validateKnowledgeArea(ka: KnowledgeAreaForCatalog, errors: string[], sourceIds: Set<number>, path?: string): void {
        const label = ka.title
            ? this.translateService.instant(`${this.labelsBase}.knowledgeAreaNamed`, { title: ka.title })
            : (path ?? this.translateService.instant(`${this.labelsBase}.knowledgeAreaUnnamed`));
        if (!ka.title) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.titleRequired`, { label }));
        } else if (ka.title.length > KnowledgeAreaValidators.TITLE_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.titleTooLong`, { label, max: KnowledgeAreaValidators.TITLE_MAX }));
        }
        if (!ka.shortTitle) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.shortTitleRequired`, { label }));
        } else if (ka.shortTitle.length > KnowledgeAreaValidators.SHORT_TITLE_MAX) {
            errors.push(
                this.translateService.instant(`${this.validationTranslationBase}.shortTitleTooLong`, { label, value: ka.shortTitle, max: KnowledgeAreaValidators.SHORT_TITLE_MAX }),
            );
        }
        if (ka.description && ka.description.length > KnowledgeAreaValidators.DESCRIPTION_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.descriptionTooLong`, { label, max: KnowledgeAreaValidators.DESCRIPTION_MAX }));
        }
        for (const child of ka.children ?? []) {
            this.validateKnowledgeArea(child, errors, sourceIds, this.translateService.instant(`${this.labelsBase}.childOf`, { label }));
        }
        for (const competency of ka.competencies ?? []) {
            this.validateCompetency(competency, errors, sourceIds, label);
        }
    }

    private validateCompetency(competency: StandardizedCompetencyForCatalog, errors: string[], sourceIds: Set<number>, parentLabel: string): void {
        const label = competency.title
            ? this.translateService.instant(`${this.labelsBase}.competencyNamed`, { title: competency.title, parent: parentLabel })
            : this.translateService.instant(`${this.labelsBase}.competencyUnnamed`, { parent: parentLabel });
        if (!competency.title) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.titleRequired`, { label }));
        } else if (competency.title.length > StandardizedCompetencyValidators.TITLE_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.titleTooLong`, { label, max: StandardizedCompetencyValidators.TITLE_MAX }));
        }
        if (competency.description && competency.description.length > StandardizedCompetencyValidators.DESCRIPTION_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.descriptionTooLong`, { label, max: StandardizedCompetencyValidators.DESCRIPTION_MAX }));
        }
        if (competency.taxonomy && !Object.values<string>(CompetencyTaxonomy).includes(competency.taxonomy)) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.taxonomyInvalid`, { label, value: competency.taxonomy }));
        }
        if (competency.version && competency.version.length > StandardizedCompetencyValidators.VERSION_MAX) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.versionTooLong`, { label, max: StandardizedCompetencyValidators.VERSION_MAX }));
        }
        if (competency.sourceId !== undefined && competency.sourceId !== null && !sourceIds.has(competency.sourceId)) {
            errors.push(this.translateService.instant(`${this.validationTranslationBase}.sourceIdInvalid`, { label, value: competency.sourceId }));
        }
    }

    /**
     * Returns the count of knowledgeAreas and competencies (respectively) contained in this knowledgeArea and its descendants
     *
     * @param knowledgeArea the knowledge area
     * @private
     */
    private countKnowledgeAreasAndCompetencies(knowledgeArea: KnowledgeAreaDTO): ImportCount {
        const competencies = knowledgeArea.competencies?.length ?? 0;
        const descendantCounts = knowledgeArea.children?.map((child) => this.countKnowledgeAreasAndCompetencies(child)) ?? [];
        const descendantSum = descendantCounts.reduce(
            (previous, current) => {
                return {
                    knowledgeAreas: previous.knowledgeAreas + current.knowledgeAreas,
                    competencies: previous.competencies + current.competencies,
                };
            },
            { knowledgeAreas: 0, competencies: 0 },
        );

        return {
            knowledgeAreas: descendantSum.knowledgeAreas + 1,
            competencies: descendantSum.competencies + competencies,
        };
    }
}

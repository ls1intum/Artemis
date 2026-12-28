import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { CreateFaqDTO, Faq, UpdateFaqDTO } from 'app/communication/shared/entities/faq.model';
import { FaqCategory } from 'app/communication/shared/entities/faq-category.model';
import { parseJson } from 'app/foundation/util/json.util';
import { FaqApi } from 'app/openapi/api/faq-api';
import { CreateFaq } from 'app/openapi/model/create-faq';
import { Faq as FaqResponse } from 'app/openapi/model/faq';
import { FaqState } from 'app/openapi/model/faq-state';
import { UpdateFaq } from 'app/openapi/model/update-faq';

/**
 * Reads and writes the FAQs of a course through the generated client. The server sends and receives each category as a JSON string, which this service converts from and to
 * {@link FaqCategory} objects.
 */
@Service()
export class FaqService {
    private readonly faqApi = inject(FaqApi);

    create(courseId: number, createFaqDTO: CreateFaqDTO): Observable<Faq> {
        return this.faqApi.createFaq(courseId, FaqService.convertCreateFaqFromClient(createFaqDTO, courseId)).pipe(map((faq) => FaqService.convertFaqFromServer(faq)));
    }

    update(courseId: number, updateFaqDTO: UpdateFaqDTO): Observable<Faq> {
        return this.faqApi.updateFaq(courseId, updateFaqDTO.id, FaqService.convertUpdateFaqFromClient(updateFaqDTO)).pipe(map((faq) => FaqService.convertFaqFromServer(faq)));
    }

    findForManagement(courseId: number, faqId: number): Observable<Faq> {
        return this.faqApi.getFaqForManagement(courseId, faqId).pipe(map((faq) => FaqService.convertFaqFromServer(faq)));
    }

    findAllForManagement(courseId: number, faqState?: FaqState): Observable<Faq[]> {
        return this.faqApi.getFaqsForManagement(courseId, faqState).pipe(map((faqs) => faqs.map((faq) => FaqService.convertFaqFromServer(faq))));
    }

    findAllByCourseId(courseId: number): Observable<Faq[]> {
        return this.faqApi.getFaqsForCourse(courseId).pipe(map((faqs) => faqs.map((faq) => FaqService.convertFaqFromServer(faq))));
    }

    findAllByCourseIdAndState(courseId: number, faqState: FaqState): Observable<Faq[]> {
        return this.faqApi.getAllFaqsForCourseByStatus(courseId, faqState).pipe(map((faqs) => faqs.map((faq) => FaqService.convertFaqFromServer(faq))));
    }

    /**
     * Converts the categories of a FAQ into JSON strings (to send them to the server). Returns undefined if no categories exist.
     * @param faq the faq
     */
    static stringifyFaqCategories(faq: CreateFaqDTO | UpdateFaqDTO): string[] | undefined {
        // Skip already-serialized entries so a second call does not double-encode them.
        return faq.categories?.map((category) => (typeof category === 'string' ? category : JSON.stringify(category)));
    }

    /**
     * Creates the request of the generated client without changing the given FAQ.
     * @param createFaq the FAQ to create
     * @param courseId the course in the path, which the server compares with the course of the FAQ
     */
    static convertCreateFaqFromClient(createFaq: CreateFaqDTO, courseId: number): CreateFaq {
        return {
            courseId: createFaq.courseId ?? courseId,
            questionTitle: createFaq.questionTitle,
            questionAnswer: createFaq.questionAnswer!, // the form requires an answer
            categories: FaqService.stringifyFaqCategories(createFaq),
            faqState: createFaq.faqState,
        };
    }

    /**
     * Creates the request of the generated client without changing the given FAQ.
     * @param updateFaq the new content of the FAQ
     */
    static convertUpdateFaqFromClient(updateFaq: UpdateFaqDTO): UpdateFaq {
        return {
            id: updateFaq.id,
            questionTitle: updateFaq.questionTitle,
            // The server leaves out an empty answer, so accepting or rejecting such a FAQ sends none, which the server refuses.
            questionAnswer: updateFaq.questionAnswer!,
            categories: FaqService.stringifyFaqCategories(updateFaq),
            faqState: updateFaq.faqState,
        };
    }

    /**
     * Creates a client FAQ from a FAQ sent by the server, decoding its categories.
     * @param response the FAQ sent by the server
     */
    private static convertFaqFromServer(response: FaqResponse): Faq {
        const faq = new Faq();
        faq.id = response.id;
        faq.questionTitle = response.questionTitle;
        faq.questionAnswer = response.questionAnswer;
        faq.faqState = response.faqState;
        faq.categories = response.categories?.map((category) => FaqService.parseFaqCategory(category));
        return faq;
    }

    /**
     * Parses a category sent by the server as JSON string into a {@link FaqCategory}.
     * @param category the JSON string of the category
     */
    private static parseFaqCategory(category: string): FaqCategory {
        const categoryObj = parseJson<FaqCategory>(category);
        return new FaqCategory(categoryObj.category, categoryObj.color);
    }

    toggleFilter(category: string, activeFilters: Set<string>) {
        if (activeFilters.has(category)) {
            activeFilters.delete(category);
        } else {
            activeFilters.add(category);
        }
        return activeFilters;
    }

    applyFilters(activeFilters: Set<string>, faqs: Faq[]): Faq[] {
        if (activeFilters.size === 0) {
            // If no filters selected, show all faqs
            return faqs;
        } else {
            return faqs.filter((faq) => this.hasFilteredCategory(faq, activeFilters));
        }
    }

    hasFilteredCategory(faq: Faq, filteredCategory: Set<string>) {
        const categories = faq.categories?.map((category) => category.category);
        if (categories) {
            return categories.some((category) => filteredCategory.has(category!));
        }
        return false;
    }

    hasSearchTokens(faq: Faq, searchTerm: string): boolean {
        if (searchTerm === '') {
            return true;
        }
        const tokens = searchTerm.toLowerCase().split(' ');
        const faqText = `${faq.questionTitle ?? ''} ${faq.questionAnswer ?? ''}`.toLowerCase();
        return tokens.every((token) => faqText.includes(token));
    }
}

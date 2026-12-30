import { HttpErrorResponse } from '@angular/common/http';
import { FaqCategory } from 'app/communication/shared/entities/faq-category.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { parseJson } from 'app/foundation/util/json.util';
import { FaqApi } from 'app/openapi/api/faq-api';
import { FaqState } from 'app/openapi/model/faq-state';
import { Observable, catchError, map, of } from 'rxjs';

export function loadCourseFaqCategories(
    courseId: number | undefined,
    alertService: AlertService,
    faqApi: FaqApi,
    faqState?: FaqState,
    audience: 'student' | 'management' = 'student',
): Observable<FaqCategory[]> {
    if (courseId === undefined) {
        return of([]);
    }
    const request =
        audience === 'management'
            ? faqApi.getFaqCategoriesForManagement(courseId, faqState)
            : faqState
              ? faqApi.getFaqCategoriesForCourseByState(courseId, faqState)
              : faqApi.getFaqCategoriesForCourse(courseId);
    return request.pipe(
        map((categories) => categories.map((category) => parseJson<FaqCategory>(category))),
        catchError((error: HttpErrorResponse) => {
            onError(alertService, error);
            return of([]);
        }),
    );
}

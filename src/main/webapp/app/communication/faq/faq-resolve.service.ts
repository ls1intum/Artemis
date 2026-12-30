import { Service, inject } from '@angular/core';
import { ActivatedRouteSnapshot, Resolve } from '@angular/router';
import { Observable, of } from 'rxjs';
import { FaqService } from 'app/communication/faq/faq.service';
import { Faq } from 'app/communication/shared/entities/faq.model';

@Service()
export class FaqResolve implements Resolve<Faq> {
    private faqService = inject(FaqService);

    resolve(route: ActivatedRouteSnapshot): Observable<Faq> {
        const faqId = route.params['faqId'];
        const courseId = route.params['courseId'];
        if (faqId) {
            return this.faqService.findForManagement(courseId, faqId);
        }
        return of(new Faq());
    }
}

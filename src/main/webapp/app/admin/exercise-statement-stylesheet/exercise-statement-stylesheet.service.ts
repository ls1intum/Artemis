import { HttpClient, HttpContext } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';

export interface ExerciseStatementStylesheet {
    css: string;
    revision: string;
    writable: boolean;
}

@Service()
export class ExerciseStatementStylesheetService {
    private readonly http = inject(HttpClient);
    private readonly url = 'api/admin/exercise-statement-stylesheet';
    // The editor explains request failures inline, next to the retained draft.
    private readonly options = { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) };

    get() {
        return this.http.get<ExerciseStatementStylesheet>(this.url, this.options);
    }

    update(css: string, revision: string) {
        return this.http.put<ExerciseStatementStylesheet>(this.url, { css, revision }, this.options);
    }
}

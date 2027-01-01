import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { shareReplay } from 'rxjs/operators';
import { Link } from 'app/communication/link-preview/services/linkify.service';
import { LinkPreviewApi } from 'app/openapi/api/link-preview-api';
import { LinkPreview as LinkPreviewResponse } from 'app/openapi/model/link-preview';

export interface LinkPreview extends LinkPreviewResponse {
    shouldPreviewBeShown?: boolean;
}

@Service()
export class LinkPreviewService {
    private readonly linkPreviewApi = inject(LinkPreviewApi);

    // object used to store the link preview data as observables, with the URL of the link as the key
    private cache: { [url: string]: Observable<LinkPreview> } = {};

    links: Link[] = [];

    fetchLink(url: string): Observable<LinkPreview> {
        if (this.cache[url]) {
            return this.cache[url];
        }

        // The generated client encodes the parameter once. The server decodes it twice, so encode it here as well.
        const preview$ = this.linkPreviewApi.getLinkPreview(encodeURIComponent(url)).pipe(shareReplay(1));

        this.cache[url] = preview$;
        return preview$;
    }
}

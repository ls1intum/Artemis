package de.tum.cit.aet.artemis.exam.service.summary;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;

/**
 * Sends a render request to the exam PDF renderer service ({@code services/exam-pdf}) and returns the PDF.
 * <p>
 * The service is a closed box: it answers a request that it understands with a PDF, and everything else with a status. This class turns the status
 * into the exception that the caller handles, and never puts the body of an answer into a message, because the renderer echoes nothing of the request
 * but a message must not carry student data in any case.
 */
@Conditional(ExamPdfEnabled.class)
@Lazy
@Service
public class ExamSummaryPdfRendererService {

    private static final Logger log = LoggerFactory.getLogger(ExamSummaryPdfRendererService.class);

    /** The header with which the renderer reports how many characters of the document no bundled font can display. */
    static final String REPLACED_GLYPHS_HEADER = "X-Replaced-Glyphs";

    private static final int STATUS_UNPROCESSABLE = 422;

    private static final int STATUS_BUSY = 503;

    private static final int STATUS_TIMEOUT = 504;

    private final RestClient restClient;

    private final String url;

    /**
     * A rendered document.
     *
     * @param content        the bytes of the PDF
     * @param replacedGlyphs the number of characters that the fonts of the renderer cannot display and that the document shows as a replacement character
     */
    public record RenderedPdf(byte[] content, int replacedGlyphs) {

        @Override
        public boolean equals(Object other) {
            return other instanceof RenderedPdf that && replacedGlyphs == that.replacedGlyphs && Arrays.equals(content, that.content);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(content) + replacedGlyphs;
        }

        @Override
        public String toString() {
            return "RenderedPdf[content=" + content.length + " bytes, replacedGlyphs=" + replacedGlyphs + "]";
        }
    }

    public ExamSummaryPdfRendererService(@Qualifier("examPdfRestClient") RestClient restClient, @Value("${artemis.exam-pdf.url}") String url) {
        this.restClient = restClient;
        this.url = url;
    }

    /**
     * Renders a document.
     *
     * @param requestJson the JSON of an {@link de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryRenderRequestDTO}, see {@link ExamSummaryRenderRequestService#toJson}
     * @return the PDF
     * @throws ServiceUnavailableException  if the renderer cannot be reached, is busy or ran out of time, so that the caller can ask the user to try again
     * @throws InternalServerErrorException if the renderer rejects the request, which is a mistake of this server and not of the user, or answers with something that is not a PDF
     */
    public RenderedPdf render(byte[] requestJson) {
        try {
            var response = restClient.post().uri(url + "/render").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_PDF).body(requestJson).retrieve()
                    .toEntity(byte[].class);
            byte[] pdf = response.getBody();
            if (!MediaType.APPLICATION_PDF.includes(response.getHeaders().getContentType()) || pdf == null || !isValidPdf(pdf)) {
                throw new InternalServerErrorException("The exam PDF renderer returned an invalid document");
            }
            int omitted = count(response.getHeaders().getFirst("X-Omitted-Formulas"));
            if (omitted > 0) {
                log.warn("The PDF renderer omitted {} formula images", omitted);
            }
            return new RenderedPdf(pdf, count(response.getHeaders().getFirst(REPLACED_GLYPHS_HEADER)));
        }
        catch (RestClientResponseException error) {
            throw translate(error.getStatusCode(), error);
        }
        catch (ResourceAccessException error) {
            log.warn("The exam PDF renderer cannot be reached: {}", error.getMessage());
            throw new ServiceUnavailableException("The exam PDF renderer is not available", ExamSummaryPdfService.RETRY_AFTER_SECONDS);
        }
    }

    // A successful HTTP status is not enough for a download or a permanent archive entry. Disable PDFBox's repair of truncated documents.
    private static boolean isValidPdf(byte[] pdf) {
        if (pdf.length < 5 || !new String(pdf, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            return false;
        }
        try (var source = new RandomAccessReadBuffer(pdf); var document = new PDFParser(source).parse(false)) {
            return document.getNumberOfPages() > 0;
        }
        catch (IOException | RuntimeException error) {
            // Parser diagnostics may contain part of the exam.
            return false;
        }
    }

    private static RuntimeException translate(HttpStatusCode status, RestClientResponseException error) {
        if (status.value() == STATUS_BUSY || status.value() == STATUS_TIMEOUT) {
            log.warn("The exam PDF renderer is busy or timed out: {}", status.value());
            return new ServiceUnavailableException("The exam PDF renderer is busy, try again in a moment", ExamSummaryPdfService.RETRY_AFTER_SECONDS);
        }
        // 4xx means that this server and the renderer disagree on the render request. Neither is a mistake of the user, and the body is not logged.
        log.error("The exam PDF renderer rejected a render request with status {}{}", status.value(), status.value() == STATUS_UNPROCESSABLE ? " (the template failed)" : "");
        return new InternalServerErrorException("The exam PDF renderer could not render the document", error);
    }

    private static int count(String header) {
        try {
            return header == null ? 0 : Math.max(0, Integer.parseInt(header.trim()));
        }
        catch (NumberFormatException error) {
            return 0;
        }
    }
}

package de.tum.cit.aet.artemis.hyperion.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.Part;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscriptionSegment;

/**
 * Attaches the transcript of a lecture video to the slide pages it explains, for the quiz question pool.
 * <p>
 * The speech is cut into windows of about {@link #WINDOW_SECONDS} seconds, and every window goes to the page whose text it is most similar to:
 * the cosine of the TF-IDF vectors of their content words, words of at least three letters that are no stop words. A window that is similar to
 * no page, below {@link #MIN_SIMILARITY}, stays with the page of the window before it, the first window with the first page. A window becomes a
 * line after the lines of its page, with an ID such as {@code p7.t1} for the first line of speech attached to page 7. The transcript's own slide
 * numbers are not used, since they often do not match the pages of the PDF.
 */
final class HyperionQuizQuestionPoolTranscript {

    /** The least time, in seconds, a window of speech spans: consecutive segments are joined until they span this long. */
    static final double WINDOW_SECONDS = 60;

    /** The least similarity to its most similar page with which a window goes to that page rather than to the page of the window before it. */
    static final double MIN_SIMILARITY = 0.08;

    /** The ID of a line of speech, such as {@code p7.t1}. */
    private static final Pattern SPOKEN_LINE_ID = Pattern.compile("p\\d{1,6}\\.t\\d{1,6}");

    /** A word: a run of at least three letters or underscores, such as {@code stub} or {@code is_valid}. */
    private static final Pattern WORD = Pattern.compile("[\\p{L}_]{3,}");

    /** Words too common in English and German lectures, slides and speech alike, to tell pages apart. */
    private static final Set<String> STOP_WORDS = Set.of(
            // English
            "the", "and", "this", "that", "for", "with", "are", "you", "can", "then", "there", "here", "what", "which", "from", "not", "have", "has", "does", "also", "just",
            "like", "will", "would", "one", "two", "get", "let", "now", "our", "your", "they", "them", "these", "those", "okay", "right", "yeah", "very",
            // German
            "der", "die", "das", "und", "oder", "ein", "eine", "einen", "einem", "einer", "eines", "ist", "sind", "wir", "ihr", "sie", "ich", "mit", "von", "auf", "für", "nicht",
            "auch", "als", "wie", "was", "wenn", "dann", "hier", "noch", "nur", "aber", "den", "dem", "des", "sich", "man", "kann", "jetzt", "mal", "schon", "dass", "genau", "gut",
            "halt", "eben", "zum", "zur", "bei", "aus", "nach", "wird", "werden", "haben", "hat");

    private HyperionQuizQuestionPoolTranscript() {
    }

    /**
     * One window of speech.
     *
     * @param startSeconds when its first segment starts, in seconds from the start of the video
     * @param text         the text of its segments, joined by spaces
     */
    record Window(double startSeconds, String text) {
    }

    /**
     * Returns whether a line ID names a line of speech, such as {@code p7.t1}.
     *
     * @param lineId the ID of a line
     * @return whether it is the ID of a line of speech
     */
    static boolean isSpokenLine(String lineId) {
        return SPOKEN_LINE_ID.matcher(lineId).matches();
    }

    /**
     * Adds the speech of a transcript to the slides: every window of {@link #windows} as a line after the lines of the page
     * {@link #pagesFor} attaches it to, with the minute of the video it starts in, such as {@code (spoken, minute 12) So a stub …}. Lines of
     * speech belong to the slides and to the page they are attached to, so they are cut, rendered and shown with their page, after the
     * description of the page's figure (see {@link HyperionQuizQuestionPoolMaterial#withFigures}). Only pages with a line that
     * {@code notAssessable} does not name receive speech, the description of a figure included, and only those lines are compared with it.
     *
     * @param slides        the numbered slides, see {@link HyperionQuizQuestionPoolMaterial#numberSlides}
     * @param notAssessable why lines hold nothing to test, by line ID, see {@link HyperionQuizQuestionPoolMaterial#screenedOut}
     * @param segments      the segments of the transcript, in the order they were spoken
     * @return the slides with the lines of speech after the lines of their pages; the slides as they are when no page holds a line to test or
     *         the transcript holds no text
     */
    static List<MaterialLine> attach(List<MaterialLine> slides, Map<String, String> notAssessable, List<LectureTranscriptionSegment> segments) {
        Map<Integer, StringBuilder> pageTexts = new TreeMap<>();
        for (MaterialLine line : slides) {
            if (line.part() == Part.SLIDES && !notAssessable.containsKey(line.id())) {
                pageTexts.computeIfAbsent(line.page(), page -> new StringBuilder()).append(line.text()).append('\n');
            }
        }
        List<Window> windows = windows(segments);
        if (pageTexts.isEmpty() || windows.isEmpty()) {
            return slides;
        }
        Map<Integer, String> pages = new LinkedHashMap<>();
        pageTexts.forEach((page, text) -> pages.put(page, text.toString()));
        List<Integer> attachedPages = pagesFor(windows.stream().map(Window::text).toList(), pages);
        Map<Integer, List<String>> speechByPage = new HashMap<>();
        for (int index = 0; index < windows.size(); index++) {
            Window window = windows.get(index);
            speechByPage.computeIfAbsent(attachedPages.get(index), page -> new ArrayList<>())
                    .add("(spoken, minute " + Math.round(window.startSeconds() / 60) + ") " + window.text());
        }
        List<MaterialLine> lines = new ArrayList<>();
        for (int index = 0; index < slides.size(); index++) {
            MaterialLine line = slides.get(index);
            lines.add(line);
            boolean lastOfPage = index + 1 == slides.size() || slides.get(index + 1).page() != line.page() || slides.get(index + 1).part() != line.part();
            if (lastOfPage && line.part() == Part.SLIDES) {
                List<String> speech = speechByPage.getOrDefault(line.page(), List.of());
                for (int spoken = 0; spoken < speech.size(); spoken++) {
                    lines.add(new MaterialLine("p" + line.page() + ".t" + (spoken + 1), Part.SLIDES, line.page(), speech.get(spoken)));
                }
            }
        }
        return lines;
    }

    /**
     * Cuts a transcript into windows of speech: consecutive segments are joined until the end of the last one lies at least
     * {@link #WINDOW_SECONDS} after the start of the first; the remaining segments form a last, shorter window. Blank segments count for the
     * time but add no text, and a window without text is left out.
     *
     * @param segments the segments, in the order they were spoken
     * @return the windows in order
     */
    static List<Window> windows(List<LectureTranscriptionSegment> segments) {
        List<Window> windows = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        Double start = null;
        for (LectureTranscriptionSegment segment : segments) {
            if (start == null) {
                start = segment.startTime();
            }
            if (segment.text() != null && !segment.text().isBlank()) {
                texts.add(segment.text().strip());
            }
            if (start != null && segment.endTime() != null && segment.endTime() - start >= WINDOW_SECONDS) {
                addWindow(windows, start, texts);
                texts = new ArrayList<>();
                start = null;
            }
        }
        addWindow(windows, start, texts);
        return windows;
    }

    private static void addWindow(List<Window> windows, @Nullable Double start, List<String> texts) {
        if (!texts.isEmpty()) {
            windows.add(new Window(start == null ? 0 : start, String.join(" ", texts)));
        }
    }

    /**
     * Finds the page each window of speech is attached to: the page whose text is most similar to the window's, by the cosine of their TF-IDF
     * vectors over the pages and windows together, the first such page on a tie. A window whose most similar page reaches less than
     * {@link #MIN_SIMILARITY} goes to the page of the window before it, the first window to the first page.
     *
     * @param windows the texts of the windows, in the order they were spoken
     * @param pages   the text of every page that can receive speech, by page, in page order; not empty
     * @return the page of every window, in the order of the windows
     */
    static List<Integer> pagesFor(List<String> windows, Map<Integer, String> pages) {
        List<Integer> pageNumbers = new ArrayList<>(pages.keySet());
        List<List<String>> documents = new ArrayList<>();
        pages.values().forEach(text -> documents.add(words(text)));
        windows.forEach(text -> documents.add(words(text)));
        List<Map<String, Double>> vectors = tfIdf(documents);
        List<Integer> attached = new ArrayList<>();
        int previous = pageNumbers.getFirst();
        for (int window = 0; window < windows.size(); window++) {
            Map<String, Double> vector = vectors.get(pageNumbers.size() + window);
            int best = 0;
            double bestSimilarity = -1;
            for (int page = 0; page < pageNumbers.size(); page++) {
                double similarity = cosine(vector, vectors.get(page));
                if (similarity > bestSimilarity) {
                    best = page;
                    bestSimilarity = similarity;
                }
            }
            int pageNumber = bestSimilarity >= MIN_SIMILARITY ? pageNumbers.get(best) : previous;
            attached.add(pageNumber);
            previous = pageNumber;
        }
        return attached;
    }

    /** The content words of a text: its lower-cased words of at least three letters or underscores that are no stop words, in order. */
    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        Matcher matcher = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            if (!STOP_WORDS.contains(matcher.group())) {
                words.add(matcher.group());
            }
        }
        return words;
    }

    /**
     * The TF-IDF vectors of documents, each of unit length: a word occurring {@code k} times in a document and in {@code df} of the {@code n}
     * documents weighs {@code (1 + ln k) * ln((n + 1) / (df + 0.5))}.
     */
    private static List<Map<String, Double>> tfIdf(List<List<String>> documents) {
        Map<String, Integer> documentFrequency = new HashMap<>();
        for (List<String> document : documents) {
            new HashSet<>(document).forEach(word -> documentFrequency.merge(word, 1, Integer::sum));
        }
        int count = documents.size();
        List<Map<String, Double>> vectors = new ArrayList<>();
        for (List<String> document : documents) {
            Map<String, Integer> termFrequency = new HashMap<>();
            document.forEach(word -> termFrequency.merge(word, 1, Integer::sum));
            Map<String, Double> vector = new HashMap<>();
            termFrequency.forEach((word, frequency) -> vector.put(word, (1 + Math.log(frequency)) * Math.log((count + 1) / (documentFrequency.get(word) + 0.5))));
            double norm = Math.sqrt(vector.values().stream().mapToDouble(weight -> weight * weight).sum());
            double divisor = norm == 0 ? 1 : norm;
            vector.replaceAll((word, weight) -> weight / divisor);
            vectors.add(vector);
        }
        return vectors;
    }

    private static double cosine(Map<String, Double> first, Map<String, Double> second) {
        return first.entrySet().stream().mapToDouble(entry -> entry.getValue() * second.getOrDefault(entry.getKey(), 0.0)).sum();
    }
}

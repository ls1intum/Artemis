package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.Part;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolTranscript.Window;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscriptionSegment;

class HyperionQuizQuestionPoolTranscriptTest {

    @Test
    void windows_joinSegmentsUntilTheySpanAMinuteAndKeepTheRestAsALastWindow() {
        List<LectureTranscriptionSegment> segments = List.of(segment(0, 20, "Today we look at stubs."), segment(20, 45, " A stub returns canned answers. "),
                segment(45, 61, "It never fails a test."), segment(61, 90, "Mocks are different."), segment(90, 100, "  "), segment(100, 121, "They verify calls."),
                segment(121, 130, "Questions?"));

        assertThat(HyperionQuizQuestionPoolTranscript.windows(segments)).containsExactly(
                new Window(0, "Today we look at stubs. A stub returns canned answers. It never fails a test."), new Window(61, "Mocks are different. They verify calls."),
                new Window(121, "Questions?"));
    }

    @Test
    void windows_leaveOutWindowsWithoutTextAndStartAtZeroWithoutTimes() {
        assertThat(HyperionQuizQuestionPoolTranscript.windows(List.of(segment(0, 70, " "), segment(70, 80, null)))).isEmpty();
        assertThat(HyperionQuizQuestionPoolTranscript.windows(List.of(new LectureTranscriptionSegment(null, null, "Welcome back.", 1), segment(5, 6, "Stubs."))))
                .containsExactly(new Window(5, "Welcome back. Stubs."));
        assertThat(HyperionQuizQuestionPoolTranscript.windows(List.of(new LectureTranscriptionSegment(null, null, "Welcome back.", 1))))
                .containsExactly(new Window(0, "Welcome back."));
        assertThat(HyperionQuizQuestionPoolTranscript.windows(List.of())).isEmpty();
    }

    @Test
    void words_areTheLowerCasedContentWordsOfAtLeastThreeLetters() {
        assertThat(HyperionQuizQuestionPoolTranscript.words("The Überladung of a method, and das Interface: x2 is_valid")).containsExactly("überladung", "method", "interface",
                "is_valid");
    }

    @Test
    void pagesFor_attachesEveryWindowToTheMostSimilarPageOrToThePageOfTheWindowBefore() {
        Map<Integer, String> pages = new LinkedHashMap<>();
        pages.put(2, "Stubs\nA stub returns canned answers");
        pages.put(3, "Mocks\nA mock verifies interactions and expectations");
        pages.put(5, "Spies\nA spy records calls on a real object");

        List<Integer> attached = HyperionQuizQuestionPoolTranscript
                .pagesFor(List.of("Good morning, let us wait until everybody is seated.", "So a mock verifies the interactions, and every expectation must hold.",
                        "Let us take a short break.", "A spy wraps the real object and records calls.", "Finally, a stub just returns canned answers."), pages);

        // the greeting is similar to no page and goes to the first page, the break stays with the mocks before it
        assertThat(attached).containsExactly(2, 3, 3, 5, 2);
    }

    @Test
    void attach_addsTheSpeechAfterTheLinesOfItsPageWithIdsCountedPerPage() {
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(
                List.of("Stubs\nA stub returns canned answers", "Learning goals\nYou can tell a stub from a mock", "Mocks\nA mock verifies interactions and expectations"));
        Map<String, String> notAssessable = Map.of("p2.1", "learning goals", "p2.2", "learning goals");
        List<LectureTranscriptionSegment> segments = List.of(segment(0, 65, "Today you learn to tell a stub from a mock."), segment(65, 130, "A stub returns canned answers."),
                segment(130, 200, "A mock verifies interactions."), segment(200, 230, "And a mock fails on unexpected interactions."));

        List<MaterialLine> lines = HyperionQuizQuestionPoolTranscript.attach(slides, notAssessable, segments);

        // the learning goals receive no speech: the opening window, which only they resemble, is similar to no page left and goes to the first
        assertThat(lines).extracting(MaterialLine::id, MaterialLine::part, MaterialLine::page, MaterialLine::text).containsExactly(tuple("p1.1", Part.SLIDES, 1, "Stubs"),
                tuple("p1.2", Part.SLIDES, 1, "A stub returns canned answers"), tuple("p1.t1", Part.SLIDES, 1, "(spoken, minute 0) Today you learn to tell a stub from a mock."),
                tuple("p1.t2", Part.SLIDES, 1, "(spoken, minute 1) A stub returns canned answers."), tuple("p2.1", Part.SLIDES, 2, "Learning goals"),
                tuple("p2.2", Part.SLIDES, 2, "You can tell a stub from a mock"), tuple("p3.1", Part.SLIDES, 3, "Mocks"),
                tuple("p3.2", Part.SLIDES, 3, "A mock verifies interactions and expectations"), tuple("p3.t1", Part.SLIDES, 3, "(spoken, minute 2) A mock verifies interactions."),
                tuple("p3.t2", Part.SLIDES, 3, "(spoken, minute 3) And a mock fails on unexpected interactions."));
    }

    @Test
    void attach_leavesTheSlidesAsTheyAreWithoutPagesToTestOrSpeech() {
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Stubs\nA stub returns canned answers"));

        assertThat(HyperionQuizQuestionPoolTranscript.attach(slides, Map.of("p1.1", "title", "p1.2", "outline"), List.of(segment(0, 60, "Stubs.")))).isSameAs(slides);
        assertThat(HyperionQuizQuestionPoolTranscript.attach(slides, Map.of(), List.of(segment(0, 60, " ")))).isSameAs(slides);
    }

    @Test
    void isSpokenLine_tellsLinesOfSpeechFromSlideAndTextLines() {
        assertThat(HyperionQuizQuestionPoolTranscript.isSpokenLine("p7.t1")).isTrue();
        assertThat(HyperionQuizQuestionPoolTranscript.isSpokenLine("p12.t10")).isTrue();
        assertThat(HyperionQuizQuestionPoolTranscript.isSpokenLine("p7.1")).isFalse();
        assertThat(HyperionQuizQuestionPoolTranscript.isSpokenLine("l7")).isFalse();
        assertThat(HyperionQuizQuestionPoolTranscript.isSpokenLine("[p7.t1]")).isFalse();
    }

    private static LectureTranscriptionSegment segment(double start, double end, String text) {
        return new LectureTranscriptionSegment(start, end, text, 1);
    }
}

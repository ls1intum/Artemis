package de.tum.cit.aet.artemis.plagiarism.service;

import java.util.Locale;
import java.util.regex.Pattern;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;

public class ContinuousPlagiarismControlPostContentProvider {

    private static final String POST_CONTENT_EN = "Dear %s,<br><br>After an automatic review of your most recent submission for the exercise \"%s\" in the course \"%s\", we have detected a significant similarity of your submission to the submission of at least one other student. This may be a violation of the <a href=\"%s\">Student Code of Conduct</a> of the School of Computation, Information and Technology that you have agreed upon.<br><br>You can fix this warning by submitting a new version of your solution before the exercise due date.";

    private static final String POST_CONTENT_DE = "Sehr geehrter %s,<br><br>nach einer automatisierten Auswertung Ihrer letzten Einsendung für die Übung \"%s\" in der Lehrveranstaltung \"%s\" haben wir eine signifikante Übereinstimmung Ihrer Einsendung mit der Einsendung von mindestens einem anderen Studenten festgestellt. Dies ist möglicherweise ein Verstoß gegen die <a href=\"%s\">Student Code of Conduct</a> der School of Computation, Information and Technology, der Sie zugestimmt haben. Sie können diese Warnmeldung beheben, indem Sie eine neue Version Ihrer Lösung vor dem Abgabetermin der Übung einreichen";

    private static final String COC_LINK = "/public/documents/student-code-of-conduct.pdf";

    private static final Pattern TRAILING_SLASHES = Pattern.compile("/+$");

    private ContinuousPlagiarismControlPostContentProvider() {
    }

    /**
     * Builds the post that tells the student about a plagiarism case of the continuous plagiarism control, in German for students
     * who chose German and in English otherwise, also for students without a language.
     * <p>
     * The link to the code of conduct is absolute, because the e-mail with the post only keeps absolute links.
     *
     * @param plagiarismCase the plagiarism case, with its student and exercise
     * @param serverUrl      the url of this Artemis server
     * @return the content of the post
     */
    static String getPostContent(PlagiarismCase plagiarismCase, String serverUrl) {
        var langKey = plagiarismCase.getStudent().getLangKey();
        var isGerman = langKey != null && Locale.forLanguageTag(langKey).getLanguage().equals(Locale.GERMAN.getLanguage());
        var localizedTemplate = isGerman ? POST_CONTENT_DE : POST_CONTENT_EN;
        var codeOfConductLink = TRAILING_SLASHES.matcher(serverUrl).replaceAll("") + COC_LINK;

        return localizedTemplate.formatted(plagiarismCase.getStudent().getName(), plagiarismCase.getExercise().getTitle(),
                plagiarismCase.getExercise().getCourseViaExerciseGroupOrCourseMember().getTitle(), codeOfConductLink);
    }
}

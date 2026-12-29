package de.tum.cit.aet.artemis.plagiarism.api;

import java.util.Map;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismAnswerPostService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismPostService;

@Conditional(PlagiarismEnabled.class)
@Controller
@Lazy
public class PlagiarismPostApi extends AbstractPlagiarismApi {

    private final PlagiarismPostService plagiarismPostService;

    private final PlagiarismAnswerPostService plagiarismAnswerPostService;

    public PlagiarismPostApi(PlagiarismPostService plagiarismPostService, PlagiarismAnswerPostService plagiarismAnswerPostService) {
        this.plagiarismPostService = plagiarismPostService;
        this.plagiarismAnswerPostService = plagiarismAnswerPostService;
    }

    public AnswerPost findAnswerPostOrAnswerMessageById(Long messageId) {
        return plagiarismAnswerPostService.findAnswerPostOrAnswerMessageById(messageId);
    }

    public Post findPostOrMessagePostById(Long postOrMessageId) {
        return plagiarismPostService.findPostOrMessagePostById(postOrMessageId);
    }

    public void preparePostAndBroadcast(AnswerPost updatedAnswerPost, long courseId, long userId) {
        plagiarismAnswerPostService.preparePostAndBroadcast(updatedAnswerPost, courseId, userId, Map.of());
    }

    public void broadcastPostUpdate(Post post, long courseId, long userId) {
        plagiarismPostService.broadcastPostUpdate(post, courseId, userId);
    }

    public void preCheckUserAndCourseForCommunicationOrMessaging(User user, Course course) {
        plagiarismPostService.preCheckUserAndCourseForCommunicationOrMessaging(user, course);
    }

    public void checkUserMayInteractWithPostElseThrow(User user, Post post, Course course) {
        plagiarismPostService.checkUserMayInteractWithPostElseThrow(user, post, course);
    }
}

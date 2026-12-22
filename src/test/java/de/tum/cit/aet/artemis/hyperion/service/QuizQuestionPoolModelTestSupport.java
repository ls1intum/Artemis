package de.tum.cit.aet.artemis.hyperion.service;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;

/**
 * Lets tests outside this package route the calls of a mocked {@link HyperionQuizQuestionPoolModelService} through a real one, whose
 * {@code ask} and {@code askAboutImage} take types of this package.
 */
public final class QuizQuestionPoolModelTestSupport {

    private QuizQuestionPoolModelTestSupport() {
    }

    /**
     * Makes the mocked model service answer {@code ask} and {@code askAboutImage} as a real one over the given client service, with the presets {@code generator} and
     * {@code judge}.
     *
     * @param mockedModels     the mocked model service, for example a {@code @MockitoBean}
     * @param llmClientService the client service whose presets {@code generator} and {@code judge} reach the test's chat model
     */
    public static void routeCallsTo(HyperionQuizQuestionPoolModelService mockedModels, LlmClientService llmClientService) {
        var models = new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "generator", "judge");
        doAnswer(delegatesTo(models)).when(mockedModels).ask(any(), any(), any(), any(), any(), any());
        doAnswer(delegatesTo(models)).when(mockedModels).askAboutImage(any(), any(), any(), any(), any(), any(), any());
    }
}

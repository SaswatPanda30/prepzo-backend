package com.prepzo.backend.service;

import com.google.genai.Client;
import com.google.genai.types.GenerateContentResponse;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class GeminiInterviewService {

    private final Client geminiClient;

    private static final String MODEL = "gemini-3.5-flash-lite";

    public GeminiInterviewService(Client geminiClient) {
        this.geminiClient = geminiClient;
    }

    // Generate personalized opening question
    public String generateOpeningQuestion(
            String resumeText,
            String jobRole,
            String interviewType,
            String difficulty) {

        if (resumeText == null || resumeText.isBlank()) {
            throw new IllegalArgumentException("Resume text cannot be empty.");
        }

        if (jobRole == null || jobRole.isBlank()) {
            throw new IllegalArgumentException("Job role cannot be empty.");
        }

        String resumeContext = resumeText.length() > 12000
                ? resumeText.substring(0, 12000)
                : resumeText;

        String prompt = """
                You are a professional human-like technical interviewer.

                CANDIDATE RESUME:
                %s

                INTERVIEW CONFIGURATION:
                Target Role: %s
                Interview Type: %s
                Difficulty: %s

                YOUR TASK:
                Generate exactly ONE opening interview question.

                Guidelines:
                1. Personalize using the candidate's resume.
                2. Make it relevant to the target job role.
                3. Respect the interview type and difficulty.
                4. Start naturally.
                5. Keep the question conversational.
                6. Do not provide the answer.
                7. Return only the interview question.
                """.formatted(
                resumeContext,
                jobRole,
                interviewType,
                difficulty
        );

        GenerateContentResponse response = geminiClient.models.generateContent(
                MODEL,
                prompt,
                null
        );

        String question = response.text();

        if (question == null || question.isBlank()) {
            throw new IllegalStateException(
                    "Gemini did not generate an interview question."
            );
        }

        return question.trim();
    }

    // Evaluate candidate answer. Every score is on a 0-10 scale.
    public String evaluateAnswer(
            String question,
            String candidateAnswer,
            String jobRole,
            String difficulty) {

        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("Question cannot be empty.");
        }

        if (candidateAnswer == null || candidateAnswer.isBlank()) {
            throw new IllegalArgumentException("Candidate answer cannot be empty.");
        }

        String prompt = """
                You are an experienced technical interviewer evaluating
                a candidate during a realistic job interview.

                JOB ROLE: %s
                DIFFICULTY: %s

                INTERVIEW QUESTION:
                %s

                CANDIDATE ANSWER:
                %s

                Evaluate the answer fairly.

                SCORING RULES — VERY IMPORTANT:
                1. Technical accuracy: score from 0 to 10.
                2. Relevance to the question: score from 0 to 10.
                3. Clarity and communication: score from 0 to 10.
                4. Calculate overallScore as the arithmetic average of those
                   three scores, rounded to ONE decimal place.
                5. Every score must be a number between 0 and 10.
                6. NEVER return scores out of 100. For example, return 9.5,
                   not 95, when the score is 9.5 out of 10.

                Also identify:
                - What the candidate did well.
                - What needs improvement.
                - A personalized follow-up question.

                IMPORTANT:
                - Be fair and constructive.
                - Do not reward irrelevant or incorrect information.
                - Do not penalize concise but correct answers.
                - If the answer is empty or meaningless, assign low scores.
                - Return valid JSON only.
                - Do not use Markdown code fences.
                - All four score fields must be numeric JSON values, not strings.

                Return this exact JSON structure:

                {
                  "technicalAccuracy": 0.0,
                  "relevance": 0.0,
                  "communication": 0.0,
                  "overallScore": 0.0,
                  "strengths": [
                    "Strength 1"
                  ],
                  "improvements": [
                    "Improvement 1"
                  ],
                  "feedback": "Short constructive feedback",
                  "followUpQuestion": "Your follow-up question"
                }
                """.formatted(
                jobRole,
                difficulty,
                question,
                candidateAnswer
        );

        GenerateContentResponse response = geminiClient.models.generateContent(
                MODEL,
                prompt,
                null
        );

        String evaluation = response.text();

        if (evaluation == null || evaluation.isBlank()) {
            throw new IllegalStateException(
                    "Gemini did not generate an answer evaluation."
            );
        }

        return evaluation.trim();
    }

    // Generate a new question when candidate skips
    public String generateNextQuestion(
            String resumeText,
            String jobRole,
            String interviewType,
            String difficulty,
            String currentQuestion,
            List<String> previousQuestions) {

        if (resumeText == null || resumeText.isBlank()) {
            throw new IllegalArgumentException(
                    "Resume text cannot be empty."
            );
        }

        if (jobRole == null || jobRole.isBlank()) {
            throw new IllegalArgumentException(
                    "Job role cannot be empty."
            );
        }

        if (currentQuestion == null || currentQuestion.isBlank()) {
            throw new IllegalArgumentException(
                    "Current question cannot be empty."
            );
        }

        String resumeContext = resumeText.length() > 12000
                ? resumeText.substring(0, 12000)
                : resumeText;

        String questionHistory = previousQuestions == null
                ? ""
                : String.join("\n", previousQuestions);

        String prompt = """
                You are a professional human-like technical interviewer.

                CANDIDATE RESUME:
                %s

                INTERVIEW CONFIGURATION:
                Target Role: %s
                Interview Type: %s
                Difficulty: %s

                CURRENT QUESTION THAT WAS SKIPPED:
                %s

                PREVIOUSLY ASKED QUESTIONS:
                %s

                YOUR TASK:
                Generate exactly ONE completely new interview question.

                Guidelines:
                1. Personalize using the candidate's resume.
                2. Make it relevant to the target job role.
                3. Respect the interview type and difficulty.
                4. Do not repeat the current or previously asked questions.
                5. Explore a different topic or concept.
                6. Do not evaluate or penalize the candidate.
                7. Do not provide the answer.
                8. Return only the new interview question.
                """.formatted(
                resumeContext,
                jobRole,
                interviewType,
                difficulty,
                currentQuestion,
                questionHistory
        );

        GenerateContentResponse response = geminiClient.models.generateContent(
                MODEL,
                prompt,
                null
        );

        String question = response.text();

        if (question == null || question.isBlank()) {
            throw new IllegalStateException(
                    "Gemini did not generate a new interview question."
            );
        }

        return question.trim();
    }
}

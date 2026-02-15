package com.fakedetector.service;

import com.fakedetector.entity.AnalysisResult;
import com.fakedetector.UserVote.UserVote;
import com.fakedetector.repository.AnalysisRepository;
import com.fakedetector.UserVote.UserVoteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@Slf4j
@RequiredArgsConstructor
public class AnalysisService {

    private final AnalysisRepository repository;
    private final UserVoteRepository userVoteRepository;
    private final ExternalApiService externalApiService;

    @Async
    public void analyzePostAsync(Long chatId, Long messageId, String text, Consumer<AnalysisResult> callback) {
        log.info("  Начинаю полный цикл проверки фактов...");

        String searchQuery = externalApiService.generateSearchQuery(text);
        String evidence = externalApiService.searchEvidence(searchQuery);
        String llmResponse = externalApiService.crossCheckFacts(text, evidence);

        AnalysisResult result = parseAndSaveResult(chatId, messageId, text, llmResponse, evidence);

        callback.accept(result);
    }

    public void updateWithComments(Long chatId, Long messageId, String comments) {
        // Заглушка
    }

    // --- НОВЫЙ МЕТОД ГОЛОСОВАНИЯ ---
    public AnalysisResult vote(Long userId, Long analysisId, boolean isLike) {
        AnalysisResult analysis = repository.findById(analysisId)
                .orElseThrow(() -> new RuntimeException("Анализ не найден"));

        Optional<UserVote> existingVote = userVoteRepository.findByUserIdAndAnalysisResultId(userId, analysisId);

        if (existingVote.isPresent()) {
            UserVote vote = existingVote.get();
            if (vote.isLike() == isLike) {
                return analysis; // Уже так голосовал
            }
            // Меняем голос
            if (isLike) {
                analysis.setLikesCount(getSafeCount(analysis.getLikesCount()) + 1);
                analysis.setDislikesCount(getSafeCount(analysis.getDislikesCount()) - 1);
            } else {
                analysis.setLikesCount(getSafeCount(analysis.getLikesCount()) - 1);
                analysis.setDislikesCount(getSafeCount(analysis.getDislikesCount()) + 1);
            }
            vote.setLike(isLike);
            userVoteRepository.save(vote);
        } else {
            // Новый голос
            UserVote newVote = UserVote.builder()
                    .userId(userId)
                    .analysisResult(analysis)
                    .isLike(isLike)
                    .build();
            userVoteRepository.save(newVote);

            if (isLike) {
                analysis.setLikesCount(getSafeCount(analysis.getLikesCount()) + 1);
            } else {
                analysis.setDislikesCount(getSafeCount(analysis.getDislikesCount()) + 1);
            }
        }

        // Защита от минусов
        if (analysis.getLikesCount() < 0) analysis.setLikesCount(0);
        if (analysis.getDislikesCount() < 0) analysis.setDislikesCount(0);

        return repository.save(analysis);
    }

    private int getSafeCount(Integer count) {
        return count == null ? 0 : count;
    }
    // ------------------------------

    private AnalysisResult parseAndSaveResult(Long chatId, Long messageId, String text, String llmResponse, String evidence) {
        int score = extractScore(llmResponse);
        AnalysisResult.Verdict verdict = determineVerdict(score);

        AnalysisResult result = AnalysisResult.builder()
                .channelId(chatId)
                .messageId(messageId)
                .postText(text)
                .credibilityScore(score)
                .finalScore(score)
                .verdict(verdict)
                .analysisDetails(llmResponse + "\n\n=== ИСТОЧНИКИ ===\n" + evidence)
                .likesCount(0)
                .dislikesCount(0)
                .build();

        return repository.save(result);
    }

    public String formatResult(AnalysisResult result) {
        String icon = switch (result.getVerdict()) {
            case REAL -> "REAL";
            case FAKE -> "FAKE";
            case NEEDS_CHECK -> "CHECK";
        };

        return String.format("""
                %s <b>Результат проверки:</b>
                
                 <b>Достоверность:</b> %d%%
                
                    <b>Анализ:</b>
                %s
                """,
                icon,
                result.getCredibilityScore(),
                result.getAnalysisDetails()
        );
    }

    private int extractScore(String text) {
        // Улучшенный поиск числа (понимает "**Score:** 90", "Оценка: 90" и т.д.)
        Pattern pattern = Pattern.compile("(?i)(?:Score|Оценка|Достоверность)[^\\d]*(\\d{1,3})");
        Matcher matcher = pattern.matcher(text);

        if (matcher.find()) {
            try {
                int score = Integer.parseInt(matcher.group(1));
                return Math.min(100, Math.max(0, score));
            } catch (NumberFormatException e) {
                return 50;
            }
        }
        return 50;
    }


    private AnalysisResult.Verdict determineVerdict(int score) {
        if (score >= 70) return AnalysisResult.Verdict.REAL;
        if (score <= 40) return AnalysisResult.Verdict.FAKE;
        return AnalysisResult.Verdict.NEEDS_CHECK;
    }
}

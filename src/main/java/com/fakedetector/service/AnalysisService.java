package com.fakedetector.service;

import com.fakedetector.entity.AnalysisResult;
import com.fakedetector.repository.AnalysisRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.function.Consumer;

@Service
@RequiredArgsConstructor
@Slf4j
public class AnalysisService {
    
    private final OllamaService ollamaService;
    private final AnalysisRepository repository;
    
    @Value("${analysis.fake-threshold}")
    private int fakeThreshold;
    
    @Value("${analysis.warning-threshold}")
    private int warningThreshold;
    
    /**
     * Анализирует пост и сохраняет результат
     */
    public AnalysisResult analyzePost(Long channelId, Long messageId, String postText) {
        log.info("Начинаем анализ поста: channelId={}, messageId={}", channelId, messageId);
        
        // Проверяем, не анализировали ли уже
        Optional<AnalysisResult> existing = repository.findByChannelIdAndMessageId(channelId, messageId);
        if (existing.isPresent()) {
            log.info("Пост уже был проанализирован");
            return existing.get();
        }
        
        // Анализируем текст новости
        OllamaService.AnalysisResponse response = ollamaService.analyzeNews(postText);
        
        // Определяем вердикт
        AnalysisResult.Verdict verdict = determineVerdict(response.score());
        
        // Создаём и сохраняем результат
        AnalysisResult result = AnalysisResult.builder()
                .channelId(channelId)
                .messageId(messageId)
                .postText(truncateText(postText, 500))
                .credibilityScore(response.score())
                .finalScore(response.score())
                .verdict(verdict)
                .analysisDetails(response.reason())
                .build();
        
        result = repository.save(result);
        log.info("Анализ завершён: score={}, verdict={}", response.score(), verdict);
        
        return result;
    }
    
    /**
     * Обновляет анализ с учётом комментариев
     */
    public AnalysisResult updateWithComments(Long channelId, Long messageId, String comments) {
        Optional<AnalysisResult> existing = repository.findByChannelIdAndMessageId(channelId, messageId);
        
        if (existing.isEmpty()) {
            log.warn("Не найден анализ для обновления: channelId={}, messageId={}", channelId, messageId);
            return null;
        }
        
        AnalysisResult result = existing.get();
        
        // Анализируем комментарии
        int commentsScore = ollamaService.analyzeComments(comments);
        
        if (commentsScore >= 0) {
            result.setCommentsScore(commentsScore);
            
            // Пересчитываем финальный скор (70% пост + 30% комментарии)
            int finalScore = (int) (result.getCredibilityScore() * 0.7 + commentsScore * 0.3);
            result.setFinalScore(finalScore);
            result.setVerdict(determineVerdict(finalScore));
            
            result = repository.save(result);
            log.info("Обновлён анализ с комментариями: finalScore={}", finalScore);
        }
        
        return result;
    }
    
    /**
     * Асинхронный анализ с callback
     */
    @Async
    public void analyzePostAsync(Long channelId, Long messageId, String postText, 
                                  Consumer<AnalysisResult> callback) {
        AnalysisResult result = analyzePost(channelId, messageId, postText);
        callback.accept(result);
    }
    
    private AnalysisResult.Verdict determineVerdict(int score) {
        if (score >= warningThreshold) {
            return AnalysisResult.Verdict.REAL;
        } else if (score >= fakeThreshold) {
            return AnalysisResult.Verdict.NEEDS_CHECK;
        } else {
            return AnalysisResult.Verdict.FAKE;
        }
    }
    
    private String truncateText(String text, int maxLength) {
        if (text == null) return "";
        if (text.length() <= maxLength) return text;
        return text.substring(0, maxLength) + "...";
    }
    
    /**
     * Форматирует результат анализа для отправки в Telegram
     */
    public String formatResult(AnalysisResult result) {
        String emoji = switch (result.getVerdict()) {
            case REAL -> "✅";
            case NEEDS_CHECK -> "⚠️";
            case FAKE -> "❌";
        };
        
        String verdictText = switch (result.getVerdict()) {
            case REAL -> "ДОСТОВЕРНО";
            case NEEDS_CHECK -> "ТРЕБУЕТ ПРОВЕРКИ";
            case FAKE -> "ВЕРОЯТНЫЙ ФЕЙК";
        };
        
        StringBuilder sb = new StringBuilder();
        sb.append("🔍 <b>Анализ достоверности</b>\n");
        sb.append("━━━━━━━━━━━━━━━━━━━━\n");
        sb.append(String.format("📰 Новость: <b>%d%%</b> достоверность\n", result.getCredibilityScore()));
        
        if (result.getCommentsScore() != null && result.getCommentsScore() >= 0) {
            sb.append(String.format("💬 Комментарии: <b>%d%%</b>\n", result.getCommentsScore()));
            sb.append(String.format("📊 Итого: <b>%d%%</b>\n", result.getFinalScore()));
        }
        
        sb.append("━━━━━━━━━━━━━━━━━━━━\n");
        sb.append(String.format("%s <b>Вердикт: %s</b>\n", emoji, verdictText));
        
        if (result.getAnalysisDetails() != null && !result.getAnalysisDetails().isBlank()) {
            sb.append("\n💡 ").append(result.getAnalysisDetails());
        }
        
        return sb.toString();
    }
}

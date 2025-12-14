package com.fakedetector.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Service
@Slf4j
public class OllamaService {
    
    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    
    @Value("${ollama.model}")
    private String model;
    
    @Value("${ollama.timeout}")
    private int timeout;
    
    public OllamaService(@Value("${ollama.url}") String ollamaUrl, ObjectMapper objectMapper) {
        this.webClient = WebClient.builder()
                .baseUrl(ollamaUrl)
                .build();
        this.objectMapper = objectMapper;
    }
    
    /**
     * Анализирует текст новости и возвращает оценку достоверности
     */
    public AnalysisResponse analyzeNews(String newsText) {
        String prompt = buildAnalysisPrompt(newsText);
        
        try {
            String response = callOllama(prompt);
            return parseResponse(response);
        } catch (Exception e) {
            log.error("Ошибка при анализе новости: {}", e.getMessage());
            return new AnalysisResponse(50, "Не удалось проанализировать", "Ошибка: " + e.getMessage());
        }
    }
    
    /**
     * Анализирует комментарии к посту
     */
    public int analyzeComments(String comments) {
        if (comments == null || comments.isBlank()) {
            return -1; // Нет комментариев для анализа
        }
        
        String prompt = buildCommentsPrompt(comments);
        
        try {
            String response = callOllama(prompt);
            return parseCommentsScore(response);
        } catch (Exception e) {
            log.error("Ошибка при анализе комментариев: {}", e.getMessage());
            return -1;
        }
    }
    
    private String buildAnalysisPrompt(String newsText) {
        return """
            Ты эксперт по выявлению фейковых новостей. Проанализируй следующую новость и оцени её достоверность.
            
            Критерии анализа:
            1. Наличие конкретных фактов, дат, имён, источников
            2. Эмоциональность и сенсационность заголовка/текста
            3. Логическая связность и непротиворечивость
            4. Признаки манипуляции (кликбейт, преувеличения)
            5. Проверяемость информации
            
            Новость для анализа:
            \"\"\"
            %s
            \"\"\"
            
            Ответь СТРОГО в формате:
            SCORE: [число от 0 до 100, где 100 = полностью достоверно]
            VERDICT: [REAL/NEEDS_CHECK/FAKE]
            REASON: [краткое объяснение на русском языке, 1-2 предложения]
            """.formatted(newsText);
    }
    
    private String buildCommentsPrompt(String comments) {
        return """
            Проанализируй комментарии пользователей к новости. Оцени, насколько комментарии указывают на достоверность или недостоверность новости.
            
            Обрати внимание на:
            1. Пользователи опровергают информацию с фактами?
            2. Пользователи подтверждают информацию?
            3. Комментарии содержат ссылки на источники?
            4. Преобладает скептицизм или доверие?
            
            Комментарии:
            \"\"\"
            %s
            \"\"\"
            
            Ответь СТРОГО в формате:
            COMMENTS_SCORE: [число от 0 до 100, где 100 = комментарии подтверждают достоверность]
            """.formatted(comments);
    }
    
    private String callOllama(String prompt) {
        Map<String, Object> request = new HashMap<>();
        request.put("model", model);
        request.put("prompt", prompt);
        request.put("stream", false);
        
        String responseBody = webClient.post()
                .uri("/api/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(timeout))
                .block();
        
        try {
            JsonNode jsonNode = objectMapper.readTree(responseBody);
            return jsonNode.get("response").asText();
        } catch (Exception e) {
            log.error("Ошибка парсинга ответа Ollama: {}", e.getMessage());
            return responseBody;
        }
    }
    
    private AnalysisResponse parseResponse(String response) {
        int score = 50;
        String verdict = "NEEDS_CHECK";
        String reason = "Не удалось определить";
        
        String[] lines = response.split("\n");
        for (String line : lines) {
            line = line.trim();
            if (line.startsWith("SCORE:")) {
                try {
                    String scoreStr = line.replace("SCORE:", "").trim();
                    scoreStr = scoreStr.replaceAll("[^0-9]", "");
                    score = Integer.parseInt(scoreStr);
                    score = Math.max(0, Math.min(100, score));
                } catch (NumberFormatException e) {
                    log.warn("Не удалось распарсить SCORE: {}", line);
                }
            } else if (line.startsWith("VERDICT:")) {
                verdict = line.replace("VERDICT:", "").trim();
            } else if (line.startsWith("REASON:")) {
                reason = line.replace("REASON:", "").trim();
            }
        }
        
        return new AnalysisResponse(score, verdict, reason);
    }
    
    private int parseCommentsScore(String response) {
        String[] lines = response.split("\n");
        for (String line : lines) {
            line = line.trim();
            if (line.startsWith("COMMENTS_SCORE:")) {
                try {
                    String scoreStr = line.replace("COMMENTS_SCORE:", "").trim();
                    scoreStr = scoreStr.replaceAll("[^0-9]", "");
                    int score = Integer.parseInt(scoreStr);
                    return Math.max(0, Math.min(100, score));
                } catch (NumberFormatException e) {
                    log.warn("Не удалось распарсить COMMENTS_SCORE: {}", line);
                }
            }
        }
        return 50;
    }
    
    public record AnalysisResponse(int score, String verdict, String reason) {}
}

package com.fakedetector.service;

import com.fakedetector.dto.ExternalServiceDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.stream.Collectors;

@Service
@Slf4j
public class ExternalApiService {

    @Value("${ollama.url}")
    private String ollamaUrl;

    @Value("${ollama.model}")
    private String ollamaModel;

    // Хардкодим ключ, чтобы быстрее запустить, или вынеси в application.yml
    private final String TAVILY_API_KEY = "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";
    private final String TAVILY_URL = "https://api.tavily.com/search";

    private final RestTemplate restTemplate = new RestTemplate();

    /**
     * 1. Генерируем поисковый запрос из текста новости с помощью Ollama
     */
    public String generateSearchQuery(String originalText) {
        String prompt = "Проанализируй этот текст и составь ОДИН короткий поисковый запрос (5-7 слов) для Google, " +
                "чтобы проверить факты на достоверность. Верни ТОЛЬКО сам запрос без кавычек и лишних слов.\n\n" +
                "Текст: " + originalText;

        return callOllama(prompt).trim();
    }

    /**
     * 2. Ищем информацию через Tavily
     */
    public String searchEvidence(String query) {
        try {
            log.info("🔍 Ищу в Tavily: {}", query);
            ExternalServiceDto.TavilyRequest request = new ExternalServiceDto.TavilyRequest(
                    TAVILY_API_KEY, query, "basic", false, 3
            );

            ExternalServiceDto.TavilyResponse response = restTemplate.postForObject(
                    TAVILY_URL, request, ExternalServiceDto.TavilyResponse.class
            );

            if (response != null && response.getResults() != null) {
                return response.getResults().stream()
                        .map(r -> "Источник: " + r.getTitle() + " (" + r.getUrl() + ")\nФакты: " + r.getContent())
                        .collect(Collectors.joining("\n---\n"));
            }
        } catch (Exception e) {
            log.error("Ошибка Tavily: {}", e.getMessage());
        }
        return "Не удалось найти информацию в внешних источниках.";
    }

    /**
     * 3. Финальный анализ: Сверка текста и найденных фактов
     */
    public String crossCheckFacts(String claim, String evidence) {
        String prompt = String.format("""
                Ты эксперт по проверке фактов (Fact-Checker).
                
                ИСХОДНЫЙ ТЕКСТ (ЗАЯВЛЕНИЕ):
                %s
                
                НАЙДЕННЫЕ ФАКТЫ ИЗ ИНТЕРНЕТА:
                %s
                
                ЗАДАЧА:
                Сравни исходный текст с найденными фактами.
                1. Оцени достоверность в процентах (0 - ложь, 100 - правда).
                2. Напиши краткий вердикт на русском языке.
                3. Укажи, есть ли противоречия.
                
                ФОРМАТ ОТВЕТА:
                Score: [число]
                Вердикт: [Текст вердикта]
                """, claim, evidence);

        return callOllama(prompt);
    }

    private String callOllama(String prompt) {
        try {
            ExternalServiceDto.OllamaRequest request = new ExternalServiceDto.OllamaRequest(
                    ollamaModel, prompt, false
            );
            String url = ollamaUrl + "/api/generate";
            ExternalServiceDto.OllamaResponse response = restTemplate.postForObject(
                    url, request, ExternalServiceDto.OllamaResponse.class
            );
            return response != null ? response.getResponse() : "Ошибка генерации";
        } catch (Exception e) {
            log.error("Ошибка Ollama: {}", e.getMessage());
            return "Ошибка связи с нейросетью";
        }
    }
}

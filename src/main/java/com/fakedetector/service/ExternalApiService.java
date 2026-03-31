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

    @Value("${tavily.api-key}")
    private String tavilyApiKey;

    private static final String TAVILY_URL = "https://api.tavily.com/search";

    private final RestTemplate restTemplate = new RestTemplate();

    public String generateSearchQuery(String originalText) {
        String prompt = "Проанализируй этот текст и составь ОДИН короткий поисковый запрос (5-7 слов) " +
                "для проверки фактов. Верни ТОЛЬКО сам запрос без кавычек и лишних слов.\n\n" +
                "Текст: " + originalText;

        return callOllama(prompt).trim();
    }

    public String searchEvidence(String query) {
        try {
            log.info("Ищу в Tavily: {}", query);

            ExternalServiceDto.TavilyRequest request = new ExternalServiceDto.TavilyRequest(
                    tavilyApiKey,
                    query,
                    "basic",
                    false,
                    3
            );

            ExternalServiceDto.TavilyResponse response = restTemplate.postForObject(
                    TAVILY_URL,
                    request,
                    ExternalServiceDto.TavilyResponse.class
            );

            if (response != null && response.getResults() != null && !response.getResults().isEmpty()) {
                return response.getResults().stream()
                        .map(r -> "Источник: " + safe(r.getTitle()) +
                                " (" + safe(r.getUrl()) + ")\nФакты: " + safe(r.getContent()))
                        .collect(Collectors.joining("\n---\n"));
            }
        } catch (Exception e) {
            log.error("Ошибка Tavily: {}", e.getMessage(), e);
        }

        return "Не удалось найти информацию во внешних источниках.";
    }

    public String crossCheckFacts(String claim, String evidence, String previousContext) {
        String prompt = String.format("""
                Ты эксперт по проверке фактов.

                ИСХОДНЫЙ ТЕКСТ:
                %s

                НАЙДЕННЫЕ ФАКТЫ ИЗ ИНТЕРНЕТА:
                %s

                ДОПОЛНИТЕЛЬНЫЙ КОНТЕКСТ ИЗ ПРЕДЫДУЩИХ ПРОВЕРОК:
                %s

                ВАЖНО:
                1. Используй предыдущий контекст только как справочную информацию.
                2. Не доверяй прошлым ответам без подтверждения текущими источниками.
                3. Если новые источники сильнее старых, опирайся на новые.

                ЗАДАЧА:
                1. Оцени достоверность в процентах от 0 до 100.
                2. Дай краткий вердикт на русском.
                3. Укажи противоречия.
                4. Кратко объясни, почему сделан такой вывод.

                ФОРМАТ ОТВЕТА:
                Score: [число]
                Вердикт: [текст]
                Уточнения: [краткое объяснение]
                """, claim, evidence, previousContext);

        return callOllama(prompt);
    }

    private String callOllama(String prompt) {
        try {
            ExternalServiceDto.OllamaRequest request = new ExternalServiceDto.OllamaRequest(
                    ollamaModel,
                    prompt,
                    false
            );

            String url = ollamaUrl + "/api/generate";

            ExternalServiceDto.OllamaResponse response = restTemplate.postForObject(
                    url,
                    request,
                    ExternalServiceDto.OllamaResponse.class
            );

            return response != null ? response.getResponse() : "Ошибка генерации";
        } catch (Exception e) {
            log.error("Ошибка Ollama: {}", e.getMessage(), e);
            return "Ошибка связи с нейросетью";
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
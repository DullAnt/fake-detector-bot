package com.fakedetector.dto;

// Модуль Travily для получения данных с сайтов

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.List;

public class ExternalServiceDto {

    @Data
    @AllArgsConstructor
    public static class TavilyRequest {
        private String api_key;
        private String query;
        private String search_depth; // "basic" or "advanced"
        private boolean include_answer;
        private int max_results;
    }

    @Data
    @NoArgsConstructor
    public static class TavilyResponse {
        private List<TavilyResult> results;
    }

    @Data
    @NoArgsConstructor
    public static class TavilyResult {
        private String title;
        private String url;
        private String content;
    }

    // --- Ollama DTOs ---
    @Data
    @AllArgsConstructor
    public static class OllamaRequest {
        private String model;
        private String prompt;
        private boolean stream;
    }

    @Data
    @NoArgsConstructor
    public static class OllamaResponse {
        private String response;
    }
}

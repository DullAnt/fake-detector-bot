package com.fakedetector.bot;

import com.fakedetector.service.AnalysisService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Slf4j
public class TelegramBot extends TelegramLongPollingBot {

    private final AnalysisService analysisService;

    @Value("${telegram.bot.username}")
    private String botUsername;

    @Value("${telegram.bot.token}")
    private String botToken;

    private final Map<String, StringBuilder> commentsCache = new ConcurrentHashMap<>();

    public TelegramBot(AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @PostConstruct
    public void init() {
        try {
            TelegramBotsApi botsApi = new TelegramBotsApi(DefaultBotSession.class);
            botsApi.registerBot(this);
            log.info("Бот успешно запущен: @{}", botUsername);
        } catch (TelegramApiException e) {
            log.error("Ошибка запуска бота: {}", e.getMessage());
        }
    }

    @Override
    public String getBotUsername() {
        return botUsername;
    }

    @Override
    public String getBotToken() {
        return botToken;
    }

    @Override
    public void onUpdateReceived(Update update) {
        try {
            if (update.hasMessage()) {
                handleMessage(update.getMessage());
            } else if (update.hasChannelPost()) {
                handleChannelPost(update.getChannelPost());
            }
        } catch (Exception e) {
            log.error("Ошибка обработки update: {}", e.getMessage(), e);
        }
    }

    private void handleMessage(Message message) {
        // Обработка команд
        if (message.isCommand()) {
            handleCommand(message);
            return;
        }

        // Если это комментарий к посту
        if (message.getReplyToMessage() != null && message.hasText()) {
            handleComment(message);
            return;
        }

        // Получаем текст: обычный или подпись к медиа
        String text = extractText(message);

        // Анализируем любое сообщение
        if (text != null && text.length() >= 30) {
            sendMessage(message.getChatId(), "🔄 Анализирую...");
            analyzeAndReply(message.getChatId(), message.getMessageId(), text);
        } else if (text != null && !text.isEmpty()) {
            sendMessage(message.getChatId(), "⚠️ Текст слишком короткий. Минимум 30 символов.");
        }
    }

    private void handleChannelPost(Message channelPost) {
        log.info("📨 Новый пост в канале: chatId={}, messageId={}",
                channelPost.getChatId(), channelPost.getMessageId());

        String text = extractText(channelPost);

        if (text == null || text.isBlank()) {
            log.info("Пост без текста, пропускаем");
            return;
        }

        if (text.length() < 30) {
            log.info("Слишком короткий текст для анализа");
            return;
        }

        analyzeAndReply(channelPost.getChatId(), channelPost.getMessageId(), text);
    }

    private String extractText(Message message) {
        if (message.hasText()) {
            return message.getText();
        } else if (message.getCaption() != null && !message.getCaption().isBlank()) {
            log.info("📷 Сообщение с медиа, берём подпись");
            return message.getCaption();
        }
        return null;
    }

    private void handleComment(Message comment) {
        Message originalPost = comment.getReplyToMessage();
        String cacheKey = originalPost.getChatId() + "_" + originalPost.getMessageId();

        commentsCache.computeIfAbsent(cacheKey, k -> new StringBuilder())
                .append(comment.getText()).append("\n");

        StringBuilder comments = commentsCache.get(cacheKey);
        if (comments != null && comments.length() > 200) {
            analysisService.updateWithComments(
                    originalPost.getChatId(),
                    (long) originalPost.getMessageId(),
                    comments.toString()
            );
            commentsCache.remove(cacheKey);
        }
    }

    private void handleCommand(Message message) {
        String command = message.getText().split(" ")[0];

        switch (command) {
            case "/start" -> sendWelcome(message.getChatId());
            case "/help" -> sendHelp(message.getChatId());
            default -> sendMessage(message.getChatId(), "Неизвестная команда. Используйте /help");
        }
    }

    private void sendWelcome(Long chatId) {
        String text = """
                <b>Привет! Я бот для проверки новостей</b>
                
                Просто отправь мне текст или пост с картинкой — я проанализирую его на достоверность.
                
                <b>Как использовать:</b>
                • Скопируй и отправь мне любой текст новости
                • Перешли пост из канала
                • Добавь меня админом в канал для автопроверки
                
                /help — подробная справка
                """;
        sendMessage(chatId, text);
    }

    private void sendHelp(Long chatId) {
        String text = """
                <b>Справка по боту</b>
                
                <b>Как проверить новость:</b>
                Просто отправь текст — бот сразу проанализирует!
                
                <b>Что анализируется:</b>
                🔹 Факты, даты, источники
                🔹 Эмоциональность текста
                🔹 Признаки манипуляции
                🔹 Кликбейт и сенсационность
                
                <b>Результат:</b>
                ✅ 70-100% — скорее всего достоверно
                ⚠️ 40-70% — требует проверки
                ❌ 0-40% — вероятный фейк
                
                <b>Автопроверка канала:</b>
                Добавь бота админом — он будет проверять все посты автоматически.
                """;
        sendMessage(chatId, text);
    }

    private void analyzeAndReply(Long chatId, Integer messageId, String text) {
        analysisService.analyzePostAsync(chatId, (long) messageId, text, result -> {
            String response = analysisService.formatResult(result);
            sendReply(chatId, messageId, response);
        });
    }

    private void sendMessage(Long chatId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(text);
        message.setParseMode("HTML");

        try {
            execute(message);
        } catch (TelegramApiException e) {
            log.error("Ошибка отправки сообщения: {}", e.getMessage());
        }
    }

    private void sendReply(Long chatId, Integer replyToMessageId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(text);
        message.setParseMode("HTML");
        message.setReplyToMessageId(replyToMessageId);

        try {
            execute(message);
        } catch (TelegramApiException e) {
            log.error("Ошибка отправки ответа: {}", e.getMessage());
            sendMessage(chatId, text);
        }
    }
}
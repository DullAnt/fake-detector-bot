package com.fakedetector.bot;

import com.fakedetector.entity.AnalysisResult;
import com.fakedetector.service.AnalysisService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

import java.util.ArrayList;
import java.util.List;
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

    // Кэш для комментариев (пока не используется, но оставим для совместимости)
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
            } else if (update.hasCallbackQuery()) {
                // ОБРАБОТКА НАЖАТИЯ КНОПОК
                handleCallback(update.getCallbackQuery());
            }
        } catch (Exception e) {
            log.error("Ошибка обработки update: {}", e.getMessage(), e);
        }
    }

    private void handleMessage(Message message) {
        if (message.isCommand()) {
            handleCommand(message);
            return;
        }

        // Получаем текст
        String text = extractText(message);

        if (text != null && text.length() >= 30) {
            sendMessage(message.getChatId(), "🔄 Анализирую информацию и проверяю источники...");
            // Запускаем анализ
            analyzeAndReply(message.getChatId(), message.getMessageId(), text);
        } else if (text != null && !text.isEmpty()) {
            sendMessage(message.getChatId(), "⚠️ Текст слишком короткий. Минимум 30 символов.");
        }
    }

    private void handleChannelPost(Message channelPost) {
        String text = extractText(channelPost);
        if (text != null && text.length() >= 30) {
            analyzeAndReply(channelPost.getChatId(), channelPost.getMessageId(), text);
        }
    }

    // --- ЛОГИКА ГОЛОСОВАНИЯ ---
    private void handleCallback(CallbackQuery callbackQuery) {
        String data = callbackQuery.getData();
        Long userId = callbackQuery.getFrom().getId();
        Long chatId = callbackQuery.getMessage().getChatId();
        Integer messageId = callbackQuery.getMessage().getMessageId();

        if (data.startsWith("vote_")) {
            boolean isLike = data.contains("_like_");
            // Парсим ID из строки "vote_like_123"
            Long analysisId = Long.parseLong(data.split("_")[2]);

            try {
                // 1. Сохраняем голос в БД
                AnalysisResult updatedAnalysis = analysisService.vote(userId, analysisId, isLike);

                // 2. Обновляем кнопки (цифры)
                updateButtons(chatId, messageId, updatedAnalysis);

                // 3. Убираем "часики" с кнопки (чтобы клиент перестал ждать)
                answerCallback(callbackQuery.getId(), "Голос принят!");

            } catch (Exception e) {
                log.error("Ошибка голосования: {}", e.getMessage());
                answerCallback(callbackQuery.getId(), "Ошибка при голосовании");
            }
        }
    }

    private void answerCallback(String callbackQueryId, String text) {
        // Ответ телеграму, чтобы убрать анимацию загрузки на кнопке
        org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery answer =
                new org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery();
        answer.setCallbackQueryId(callbackQueryId);
        answer.setText(text);
        try {
            execute(answer);
        } catch (TelegramApiException e) {
            // ignore
        }
    }
    // ---------------------------

    private void analyzeAndReply(Long chatId, Integer messageId, String text) {
        analysisService.analyzePostAsync(chatId, (long) messageId, text, result -> {
            String response = analysisService.formatResult(result);

            // ВОТ ЗДЕСЬ МЫ ДОБАВЛЯЕМ КНОПКИ
            sendReplyWithButtons(chatId, messageId, response, result.getId());
        });
    }

    private void sendReplyWithButtons(Long chatId, Integer replyToMessageId, String text, Long analysisId) {
        // --- ФИКС ДЛЯ ДЛИННЫХ СООБЩЕНИЙ ---
        if (text.length() > 4000) {
            // Оставляем только первые 4000 символов, чтобы не словить ошибку
            text = text.substring(0, 4000) + "\n\n✂️ <b>(Отчет сокращен из-за ограничений Telegram)</b>...";
        }
        // ----------------------------------

        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(text);
        message.setParseMode("HTML");
        message.setReplyToMessageId(replyToMessageId);

        InlineKeyboardMarkup markup = createVoteMarkup(analysisId, 0, 0);
        message.setReplyMarkup(markup);

        try {
            execute(message);
        } catch (TelegramApiException e) {
            log.error("Ошибка отправки с кнопками: {}", e.getMessage());

            // Если даже после обрезки упало (например, из-за битого HTML), пробуем отправить без HTML
            try {
                message.setParseMode(null);
                execute(message);
            } catch (TelegramApiException ex) {
                log.error("Не удалось отправить даже без форматирования", ex);
            }
        }
    }


    private void updateButtons(Long chatId, Integer messageId, AnalysisResult analysis) {
        EditMessageReplyMarkup edit = new EditMessageReplyMarkup();
        edit.setChatId(chatId.toString());
        edit.setMessageId(messageId);

        InlineKeyboardMarkup markup = createVoteMarkup(
                analysis.getId(),
                analysis.getLikesCount() == null ? 0 : analysis.getLikesCount(),
                analysis.getDislikesCount() == null ? 0 : analysis.getDislikesCount()
        );
        edit.setReplyMarkup(markup);

        try {
            execute(edit);
        } catch (TelegramApiException e) {
            log.error("Ошибка обновления кнопок: {}", e.getMessage());
        }
    }

    private InlineKeyboardMarkup createVoteMarkup(Long analysisId, int likes, int dislikes) {
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        List<InlineKeyboardButton> row = new ArrayList<>();

        var btnLike = new InlineKeyboardButton();
        btnLike.setText("👍 " + likes);
        btnLike.setCallbackData("vote_like_" + analysisId);

        var btnDislike = new InlineKeyboardButton();
        btnDislike.setText("👎 " + dislikes);
        btnDislike.setCallbackData("vote_dislike_" + analysisId);

        row.add(btnLike);
        row.add(btnDislike);
        rows.add(row);
        markup.setKeyboard(rows);
        return markup;
    }

    // Вспомогательные методы
    private String extractText(Message message) {
        if (message.hasText()) {
            return message.getText();
        } else if (message.getCaption() != null && !message.getCaption().isBlank()) {
            return message.getCaption();
        }
        return null;
    }

    private void handleCommand(Message message) {
        String command = message.getText().split(" ")[0];
        if ("/start".equals(command)) {
            sendMessage(message.getChatId(), "Привет! Пришли мне новость, и я проверю её достоверность с помощью AI и поиска источников.");
        }
    }

    private void sendMessage(Long chatId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(text);
        try {
            execute(message);
        } catch (TelegramApiException e) {
            log.error("Error: {}", e.getMessage());
        }
    }
}

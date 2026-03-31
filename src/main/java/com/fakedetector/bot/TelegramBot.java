package com.fakedetector.bot;

import com.fakedetector.entity.AnalysisComment;
import com.fakedetector.entity.AnalysisResult;
import com.fakedetector.entity.CheckedPost;
import com.fakedetector.entity.UserActionState;
import com.fakedetector.service.AnalysisService;
import com.fakedetector.service.CommentService;
import com.fakedetector.service.UserActionStateService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.api.methods.ActionType;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
@Slf4j
public class TelegramBot extends TelegramLongPollingBot {

    private final AnalysisService analysisService;
    private final CommentService commentService;
    private final UserActionStateService userActionStateService;

    @Value("${telegram.bot.username}")
    private String botUsername;

    @Value("${telegram.bot.token}")
    private String botToken;

    public TelegramBot(
            AnalysisService analysisService,
            CommentService commentService,
            UserActionStateService userActionStateService
    ) {
        this.analysisService = analysisService;
        this.commentService = commentService;
        this.userActionStateService = userActionStateService;
    }

    @PostConstruct
    public void init() {
        try {
            TelegramBotsApi botsApi = new TelegramBotsApi(DefaultBotSession.class);
            botsApi.registerBot(this);
            log.info("Бот успешно запущен: @{}", botUsername);
        } catch (TelegramApiException e) {
            log.error("Ошибка запуска бота: {}", e.getMessage(), e);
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
            } else if (update.hasCallbackQuery()) {
                handleCallback(update.getCallbackQuery());
            } else if (update.hasChannelPost()) {
                handleChannelPost(update.getChannelPost());
            }
        } catch (Exception e) {
            log.error("Ошибка обработки update: {}", e.getMessage(), e);
        }
    }

    private void handleMessage(Message message) {
        String text = extractText(message);
        if (text == null || text.isBlank()) {
            return;
        }

        Long chatId = message.getChatId();
        Long userId = message.getFrom().getId();

        if ("/cancel".equalsIgnoreCase(text.trim()) || "отмена".equalsIgnoreCase(text.trim())) {
            userActionStateService.clearState(userId);
            sendMessage(chatId, "Действие отменено.");
            return;
        }

        Optional<UserActionState> activeState = userActionStateService.getActiveState(userId);
        if (activeState.isPresent()
                && activeState.get().getActionType() == UserActionState.ActionType.WAITING_COMMENT) {
            saveCommentFromMessage(message, text, activeState.get());
            return;
        }

        if ("/start".equalsIgnoreCase(text.trim())) {
            sendMainMenu(chatId,
                    "Привет! Я FakeDetector Bot.\n\n" +
                            "Как пользоваться:\n" +
                            "Просто перешли мне новость или ссылку, и я проверю её достоверность.\n\n" +
                            "Мои функции:\n" +
                            "• Поиск первоисточников\n" +
                            "• Анализ текста нейросетью\n" +
                            "• Народный рейтинг доверия\n" +
                            "• Комментарии пользователей\n" +
                            "• Повторная перепроверка постов");
            return;
        }

        if (text.contains("Помощь")) {
            sendMessage(chatId,
                    "📝 Инструкция:\n" +
                            "1. Перешлите мне новость.\n" +
                            "2. Я либо покажу уже существующий разбор, либо создам новый.\n" +
                            "3. Вы сможете поставить лайк/дизлайк.\n" +
                            "4. Вы сможете посмотреть комментарии или оставить свой.\n" +
                            "5. При необходимости можно нажать «🔄 Перепроверить».\n\n" +
                            "Для отмены ввода комментария: /cancel");
            return;
        }

        if (text.trim().length() >= 30) {
            sendTypingAction(chatId);
            sendMessage(chatId, "Принял! Проверяю, есть ли уже разбор этого поста...");
            sendTypingAction(chatId);
            analyzeAndReply(chatId, userId, message.getMessageId(), text);
        } else {
            sendMessage(chatId, "⚠️ Текст слишком короткий. Минимум 30 символов для анализа.");
        }
    }

    private void saveCommentFromMessage(Message message, String text, UserActionState state) {
        Long chatId = message.getChatId();
        User from = message.getFrom();

        try {
            commentService.addComment(
                    state.getTargetPostId(),
                    from.getId(),
                    from.getUserName(),
                    buildDisplayName(from),
                    text
            );

            userActionStateService.clearState(from.getId());
            sendMessage(chatId, "✅ Комментарий сохранён.");
        } catch (IllegalArgumentException e) {
            sendMessage(chatId, e.getMessage());
        } catch (Exception e) {
            log.error("Ошибка сохранения комментария", e);
            sendMessage(chatId, "❌ Не удалось сохранить комментарий.");
        }
    }

    private void handleChannelPost(Message channelPost) {
        String text = extractText(channelPost);
        if (text != null && text.trim().length() >= 30) {
            analyzeAndReply(
                    channelPost.getChatId(),
                    channelPost.getChatId(),
                    channelPost.getMessageId(),
                    text
            );
        }
    }

    private void analyzeAndReply(Long chatId, Long userId, Integer replyToMessageId, String text) {
        analysisService.analyzePostAsync(chatId, userId, replyToMessageId.longValue(), text, false, result -> {
            String response = analysisService.formatResult(result);
            sendReplyWithButtons(chatId, replyToMessageId, response, result.getPost());
        });
    }

    private void handleCallback(CallbackQuery callbackQuery) {
        String data = callbackQuery.getData();
        Long userId = callbackQuery.getFrom().getId();
        Long chatId = callbackQuery.getMessage().getChatId();
        Integer botMessageId = callbackQuery.getMessage().getMessageId();

        try {
            if (data.startsWith("vote_like_")) {
                Long postId = parseIdFromTail(data);
                CheckedPost updatedPost = analysisService.vote(userId, postId, true);
                updateButtons(chatId, botMessageId, updatedPost);
                answerCallback(callbackQuery.getId(), "👍 Голос учтён");
                return;
            }

            if (data.startsWith("vote_dislike_")) {
                Long postId = parseIdFromTail(data);
                CheckedPost updatedPost = analysisService.vote(userId, postId, false);
                updateButtons(chatId, botMessageId, updatedPost);
                answerCallback(callbackQuery.getId(), "👎 Голос учтён");
                return;
            }

            if (data.startsWith("comment_start_")) {
                Long postId = parseIdFromTail(data);

                userActionStateService.startWaitingComment(userId, chatId, postId);
                answerCallback(callbackQuery.getId(), "Введите комментарий одним сообщением");
                sendMessage(chatId,
                        "✍️ Напишите комментарий к этому разбору одним сообщением.\n" +
                                "Для отмены введите /cancel");
                return;
            }

            if (data.startsWith("comment_list_")) {
                Long postId = parseIdFromTail(data);
                String commentsText = buildCommentsText(postId);

                answerCallback(callbackQuery.getId(), "Показываю комментарии");
                sendMessage(chatId, commentsText);
                return;
            }

            if (data.startsWith("recheck_")) {
                Long postId = parseIdFromTail(data);

                answerCallback(callbackQuery.getId(), "Запускаю перепроверку...");
                sendMessage(chatId, "🔄 Перепроверяю пост с учётом новых источников и комментариев...");

                analysisService.recheckPostAsync(
                        postId,
                        chatId,
                        userId,
                        botMessageId.longValue(),
                        result -> {
                            String response = analysisService.formatResult(result);
                            sendReplyWithButtons(chatId, botMessageId, response, result.getPost());
                        }
                );
                return;
            }

            answerCallback(callbackQuery.getId(), "Неизвестная команда");
        } catch (Exception e) {
            log.error("Ошибка callback", e);
            answerCallback(callbackQuery.getId(), "Произошла ошибка");
        }
    }

    private String buildCommentsText(Long postId) {
        List<AnalysisComment> comments = commentService.getLatestPublishedComments(postId);

        if (comments.isEmpty()) {
            return "💬 Комментариев пока нет.";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("💬 Последние комментарии:\n\n");

        int index = 1;
        for (AnalysisComment comment : comments) {
            String author = resolveCommentAuthor(comment);

            sb.append(index++)
                    .append(". ")
                    .append(author)
                    .append("\n")
                    .append(comment.getCommentText())
                    .append("\n\n");
        }

        return sb.toString().trim();
    }

    private String resolveCommentAuthor(AnalysisComment comment) {
        if (comment.getDisplayName() != null && !comment.getDisplayName().isBlank()) {
            return comment.getDisplayName();
        }
        if (comment.getUsername() != null && !comment.getUsername().isBlank()) {
            return "@" + comment.getUsername();
        }
        return "Пользователь";
    }

    private String buildDisplayName(User user) {
        String firstName = user.getFirstName() != null ? user.getFirstName().trim() : "";
        String lastName = user.getLastName() != null ? user.getLastName().trim() : "";
        String fullName = (firstName + " " + lastName).trim();

        if (!fullName.isBlank()) {
            return fullName;
        }
        if (user.getUserName() != null && !user.getUserName().isBlank()) {
            return "@" + user.getUserName();
        }
        return "Пользователь";
    }

    private String extractText(Message message) {
        if (message.hasText()) {
            return message.getText();
        }
        if (message.getCaption() != null && !message.getCaption().isEmpty()) {
            return message.getCaption();
        }
        return null;
    }

    private Long parseIdFromTail(String data) {
        String[] parts = data.split("_");
        return Long.parseLong(parts[parts.length - 1]);
    }

    private void sendTypingAction(Long chatId) {
        SendChatAction action = new SendChatAction();
        action.setChatId(chatId.toString());
        action.setAction(ActionType.TYPING);

        try {
            execute(action);
        } catch (Exception e) {
            log.error("Typing error", e);
        }
    }

    private void sendMainMenu(Long chatId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(text);
        message.setParseMode("Markdown");

        ReplyKeyboardMarkup keyboardMarkup = new ReplyKeyboardMarkup();
        List<KeyboardRow> keyboard = new ArrayList<>();
        KeyboardRow row = new KeyboardRow();
        row.add("❓ Помощь");

        keyboard.add(row);
        keyboardMarkup.setKeyboard(keyboard);
        keyboardMarkup.setResizeKeyboard(true);

        message.setReplyMarkup(keyboardMarkup);

        try {
            execute(message);
        } catch (Exception e) {
            log.error("Menu error", e);
        }
    }

    private void sendReplyWithButtons(Long chatId, Integer replyToMessageId, String text, CheckedPost post) {
        String safeText = text;
        if (safeText.length() > 4000) {
            safeText = safeText.substring(0, 4000) + "...";
        }

        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(safeText);
        message.setParseMode("HTML");
        message.setReplyToMessageId(replyToMessageId);
        message.setReplyMarkup(createActionMarkup(post));

        try {
            execute(message);
        } catch (Exception e) {
            log.error("Send error", e);
        }
    }

    private void updateButtons(Long chatId, Integer messageId, CheckedPost post) {
        EditMessageReplyMarkup edit = new EditMessageReplyMarkup();
        edit.setChatId(chatId.toString());
        edit.setMessageId(messageId);
        edit.setReplyMarkup(createActionMarkup(post));

        try {
            execute(edit);
        } catch (Exception e) {
            log.error("Update buttons error", e);
        }
    }

    private InlineKeyboardMarkup createActionMarkup(CheckedPost post) {
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        List<InlineKeyboardButton> voteRow = new ArrayList<>();
        InlineKeyboardButton likeButton = new InlineKeyboardButton("👍 " + safeCount(post.getLikesCount()));
        likeButton.setCallbackData("vote_like_" + post.getId());

        InlineKeyboardButton dislikeButton = new InlineKeyboardButton("👎 " + safeCount(post.getDislikesCount()));
        dislikeButton.setCallbackData("vote_dislike_" + post.getId());

        voteRow.add(likeButton);
        voteRow.add(dislikeButton);

        List<InlineKeyboardButton> commentRow = new ArrayList<>();
        InlineKeyboardButton commentsButton = new InlineKeyboardButton("💬 " + safeCount(post.getCommentsCount()));
        commentsButton.setCallbackData("comment_list_" + post.getId());

        InlineKeyboardButton addCommentButton = new InlineKeyboardButton("✍️ Комментировать");
        addCommentButton.setCallbackData("comment_start_" + post.getId());

        commentRow.add(commentsButton);
        commentRow.add(addCommentButton);

        List<InlineKeyboardButton> recheckRow = new ArrayList<>();
        InlineKeyboardButton recheckButton = new InlineKeyboardButton("🔄 Перепроверить");
        recheckButton.setCallbackData("recheck_" + post.getId());
        recheckRow.add(recheckButton);

        rows.add(voteRow);
        rows.add(commentRow);
        rows.add(recheckRow);

        markup.setKeyboard(rows);
        return markup;
    }

    private int safeCount(Integer value) {
        return value == null ? 0 : value;
    }

    private void answerCallback(String callbackId, String text) {
        AnswerCallbackQuery answer = new AnswerCallbackQuery();
        answer.setCallbackQueryId(callbackId);
        answer.setText(text);

        try {
            execute(answer);
        } catch (Exception e) {
            log.error("Answer callback error", e);
        }
    }

    private void sendMessage(Long chatId, String text) {
        SendMessage message = new SendMessage();
        message.setChatId(chatId.toString());
        message.setText(text);

        try {
            execute(message);
        } catch (Exception e) {
            log.error("Send message error", e);
        }
    }
}
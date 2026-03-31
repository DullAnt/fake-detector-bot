package com.fakedetector.service;

import com.fakedetector.UserVote.UserVote;
import com.fakedetector.UserVote.UserVoteRepository;
import com.fakedetector.entity.AnalysisComment;
import com.fakedetector.entity.AnalysisResult;
import com.fakedetector.entity.CheckedPost;
import com.fakedetector.repository.AnalysisRepository;
import com.fakedetector.repository.CheckedPostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class AnalysisService {

    private final AnalysisRepository analysisRepository;
    private final CheckedPostRepository checkedPostRepository;
    private final UserVoteRepository userVoteRepository;
    private final CheckedPostService checkedPostService;
    private final CommentService commentService;
    private final ExternalApiService externalApiService;

    @Value("${analysis.fake-threshold:40}")
    private int fakeThreshold;

    @Value("${analysis.warning-threshold:70}")
    private int warningThreshold;

    @Async
    public void analyzePostAsync(
            Long chatId,
            Long userId,
            Long messageId,
            String text,
            boolean forceRecheck,
            Consumer<AnalysisResult> callback
    ) {
        try {
            CheckedPost post = checkedPostService.getOrCreatePost(text);

            if (!forceRecheck) {
                Optional<AnalysisResult> existingLatest =
                        analysisRepository.findFirstByPost_IdAndLatestTrue(post.getId());

                if (existingLatest.isPresent()) {
                    callback.accept(existingLatest.get());
                    return;
                }
            }

            AnalysisResult result = createNewAnalysis(post, chatId, userId, messageId, forceRecheck);
            callback.accept(result);
        } catch (Exception e) {
            log.error("Ошибка analyzePostAsync", e);
            throw e;
        }
    }

    @Async
    public void recheckPostAsync(
            Long postId,
            Long chatId,
            Long userId,
            Long messageId,
            Consumer<AnalysisResult> callback
    ) {
        try {
            CheckedPost post = checkedPostService.getPostOrThrow(postId);
            AnalysisResult result = createNewAnalysis(post, chatId, userId, messageId, true);
            callback.accept(result);
        } catch (Exception e) {
            log.error("Ошибка recheckPostAsync", e);
            throw e;
        }
    }

    @Transactional
    public AnalysisResult createNewAnalysis(
            CheckedPost post,
            Long chatId,
            Long userId,
            Long messageId,
            boolean usePreviousContext
    ) {
        String searchQuery = externalApiService.generateSearchQuery(post.getOriginalText());
        String evidence = externalApiService.searchEvidence(searchQuery);
        String previousContext = buildPreviousContext(post.getId());

        String analysisText = externalApiService.crossCheckFacts(
                post.getOriginalText(),
                evidence,
                previousContext
        );

        int score = extractScore(analysisText);
        AnalysisResult.Verdict verdict = determineVerdict(score);
        int nextVersion = (post.getLastAnalysisVersion() == null ? 0 : post.getLastAnalysisVersion()) + 1;

        List<AnalysisResult> oldLatestList = analysisRepository.findByPost_IdAndLatestTrue(post.getId());
        for (AnalysisResult old : oldLatestList) {
            old.setLatest(false);
        }
        if (!oldLatestList.isEmpty()) {
            analysisRepository.saveAll(oldLatestList);
        }

        AnalysisResult result = AnalysisResult.builder()
                .post(post)
                .channelId(chatId)
                .userId(userId)
                .messageId(messageId)
                .analysisVersion(nextVersion)
                .latest(true)
                .credibilityScore(score)
                .finalScore(calculateFinalScore(
                        score,
                        safeCount(post.getLikesCount()),
                        safeCount(post.getDislikesCount())
                ))
                .verdict(verdict)
                .analysisDetails(analysisText + "\n\n=== ИСТОЧНИКИ ===\n" + evidence)
                .usedPreviousContext(usePreviousContext)
                .build();

        AnalysisResult saved = analysisRepository.save(result);

        post.setLastAnalysisVersion(nextVersion);
        checkedPostRepository.save(post);

        return saved;
    }

    @Transactional(readOnly = true)
    public AnalysisResult getLatestAnalysisOrThrow(Long postId) {
        return analysisRepository.findFirstByPost_IdAndLatestTrue(postId)
                .orElseThrow(() -> new RuntimeException("Последний анализ не найден"));
    }

    @Transactional
    public CheckedPost vote(Long userId, Long postId, boolean isLike) {
        CheckedPost post = checkedPostRepository.findById(postId)
                .orElseThrow(() -> new RuntimeException("Пост не найден"));

        Optional<UserVote> existingVote = userVoteRepository.findByUserIdAndPost_Id(userId, postId);

        if (existingVote.isPresent()) {
            UserVote vote = existingVote.get();

            if (vote.isLike() == isLike) {
                return post;
            }

            if (vote.isLike()) {
                post.setLikesCount(Math.max(0, safeCount(post.getLikesCount()) - 1));
                post.setDislikesCount(safeCount(post.getDislikesCount()) + 1);
            } else {
                post.setDislikesCount(Math.max(0, safeCount(post.getDislikesCount()) - 1));
                post.setLikesCount(safeCount(post.getLikesCount()) + 1);
            }

            vote.setLike(isLike);
            userVoteRepository.save(vote);
        } else {
            UserVote vote = UserVote.builder()
                    .userId(userId)
                    .post(post)
                    .isLike(isLike)
                    .build();

            userVoteRepository.save(vote);

            if (isLike) {
                post.setLikesCount(safeCount(post.getLikesCount()) + 1);
            } else {
                post.setDislikesCount(safeCount(post.getDislikesCount()) + 1);
            }
        }

        CheckedPost savedPost = checkedPostRepository.save(post);

        analysisRepository.findFirstByPost_IdAndLatestTrue(postId).ifPresent(latestAnalysis -> {
            latestAnalysis.setFinalScore(calculateFinalScore(
                    latestAnalysis.getCredibilityScore(),
                    safeCount(savedPost.getLikesCount()),
                    safeCount(savedPost.getDislikesCount())
            ));
            analysisRepository.save(latestAnalysis);
        });

        return savedPost;
    }

    private String buildPreviousContext(Long postId) {
        List<AnalysisResult> previousAnalyses = analysisRepository.findTop5ByPost_IdOrderByCreatedAtDesc(postId);
        List<AnalysisComment> comments = commentService.getLatestPublishedComments(postId);

        String analysesBlock = previousAnalyses.stream()
                .map(a -> String.format(
                        "Версия #%d | Score=%d | Verdict=%s | Summary=%s",
                        a.getAnalysisVersion(),
                        a.getCredibilityScore(),
                        a.getVerdict(),
                        shorten(a.getAnalysisDetails(), 300)
                ))
                .collect(Collectors.joining("\n"));

        String commentsBlock = comments.stream()
                .map(c -> String.format(
                        "%s: %s",
                        c.getDisplayName() != null ? c.getDisplayName() : "Пользователь",
                        shorten(c.getCommentText(), 200)
                ))
                .collect(Collectors.joining("\n"));

        return """
                ПРЕДЫДУЩИЕ АНАЛИЗЫ И КОММЕНТАРИИ:
                Используй это только как дополнительный контекст.
                Не считай это доказательством без подтверждения источниками.

                Анализы:
                %s

                Комментарии пользователей:
                %s
                """.formatted(
                analysesBlock.isBlank() ? "Нет предыдущих анализов" : analysesBlock,
                commentsBlock.isBlank() ? "Нет комментариев" : commentsBlock
        );
    }

    private int calculateFinalScore(int aiScore, int likes, int dislikes) {
        int delta = likes - dislikes;
        int finalScore = aiScore + delta * 2;
        return Math.max(0, Math.min(100, finalScore));
    }

    public AnalysisResult.Verdict determineVerdict(int score) {
        if (score <= fakeThreshold) {
            return AnalysisResult.Verdict.FAKE;
        }
        if (score <= warningThreshold) {
            return AnalysisResult.Verdict.NEEDS_CHECK;
        }
        return AnalysisResult.Verdict.REAL;
    }

    private int extractScore(String analysisText) {
        try {
            for (String line : analysisText.split("\n")) {
                String trimmed = line.trim().toLowerCase();
                if (trimmed.startsWith("score:")) {
                    String digits = trimmed.replaceAll("[^0-9]", "");
                    if (!digits.isEmpty()) {
                        int value = Integer.parseInt(digits);
                        return Math.max(0, Math.min(100, value));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Не удалось распарсить score: {}", e.getMessage());
        }
        return 50;
    }

    public String formatResult(AnalysisResult result) {
        CheckedPost post = result.getPost();

        String icon = switch (result.getVerdict()) {
            case REAL -> "✅ REAL";
            case FAKE -> "❌ FAKE";
            case NEEDS_CHECK -> "⚠️ NEEDS CHECK";
        };

        String cleanDetails = escapeHtml(result.getAnalysisDetails());

        return """
                %s <b>Результат проверки:</b>

                <b>Достоверность:</b> %d%%
                <b>Версия анализа:</b> #%d
                <b>Лайки:</b> %d | <b>Дизлайки:</b> %d | <b>Комментарии:</b> %d

                <b>Анализ:</b>
                %s
                """.formatted(
                icon,
                result.getFinalScore(),
                result.getAnalysisVersion(),
                safeCount(post.getLikesCount()),
                safeCount(post.getDislikesCount()),
                safeCount(post.getCommentsCount()),
                cleanDetails
        );
    }

    private String shorten(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() <= maxLength
                ? normalized
                : normalized.substring(0, maxLength) + "...";
    }

    private String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private int safeCount(Integer value) {
        return value == null ? 0 : value;
    }
}
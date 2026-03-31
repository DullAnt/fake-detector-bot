package com.fakedetector.service;

import com.fakedetector.entity.AnalysisComment;
import com.fakedetector.entity.CheckedPost;
import com.fakedetector.repository.AnalysisCommentRepository;
import com.fakedetector.repository.CheckedPostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CommentService {

    private static final int MIN_COMMENT_LENGTH = 3;
    private static final int MAX_COMMENT_LENGTH = 1000;

    private final AnalysisCommentRepository commentRepository;
    private final CheckedPostRepository checkedPostRepository;

    @Transactional
    public AnalysisComment addComment(
            Long postId,
            Long userId,
            String username,
            String displayName,
            String text
    ) {
        validateComment(text);

        CheckedPost post = checkedPostRepository.findById(postId)
                .orElseThrow(() -> new RuntimeException("Пост не найден"));

        AnalysisComment comment = AnalysisComment.builder()
                .post(post)
                .userId(userId)
                .username(username)
                .displayName(displayName)
                .commentText(text.trim())
                .commentType(AnalysisComment.CommentType.NOTE)
                .status(AnalysisComment.CommentStatus.PUBLISHED)
                .build();

        AnalysisComment saved = commentRepository.save(comment);

        post.setCommentsCount((post.getCommentsCount() == null ? 0 : post.getCommentsCount()) + 1);
        checkedPostRepository.save(post);

        return saved;
    }

    @Transactional(readOnly = true)
    public List<AnalysisComment> getLatestPublishedComments(Long postId) {
        List<AnalysisComment> comments = commentRepository.findPublishedCommentsByPostId(
                postId,
                AnalysisComment.CommentStatus.PUBLISHED
        );

        return comments.size() > 5 ? comments.subList(0, 5) : comments;
    }

    @Transactional(readOnly = true)
    public long countPublishedComments(Long postId) {
        return commentRepository.countPublishedCommentsByPostId(
                postId,
                AnalysisComment.CommentStatus.PUBLISHED
        );
    }

    private void validateComment(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Комментарий не может быть пустым.");
        }

        String trimmed = text.trim();

        if (trimmed.length() < MIN_COMMENT_LENGTH) {
            throw new IllegalArgumentException("Комментарий слишком короткий. Минимум 3 символа.");
        }

        if (trimmed.length() > MAX_COMMENT_LENGTH) {
            throw new IllegalArgumentException("Комментарий слишком длинный. Максимум 1000 символов.");
        }
    }
}
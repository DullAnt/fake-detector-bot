package com.fakedetector.service;

import com.fakedetector.entity.CheckedPost;
import com.fakedetector.repository.CheckedPostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class CheckedPostService {

    private final CheckedPostRepository checkedPostRepository;

    @Transactional
    public CheckedPost getOrCreatePost(String originalText) {
        String normalized = normalizeText(originalText);
        String postKey = sha256(normalized);

        return checkedPostRepository.findByPostKey(postKey)
                .orElseGet(() -> checkedPostRepository.save(
                        CheckedPost.builder()
                                .postKey(postKey)
                                .originalText(originalText)
                                .normalizedText(normalized)
                                .likesCount(0)
                                .dislikesCount(0)
                                .commentsCount(0)
                                .lastAnalysisVersion(0)
                                .build()
                ));
    }

    @Transactional(readOnly = true)
    public CheckedPost getPostOrThrow(Long postId) {
        return checkedPostRepository.findById(postId)
                .orElseThrow(() -> new RuntimeException("Пост не найден"));
    }

    public String normalizeText(String text) {
        if (text == null) {
            return "";
        }

        return text
                .replaceAll("https?://\\S+", " ")
                .replaceAll("@\\w+", " ")
                .replaceAll("#\\w+", " ")
                .replaceAll("[\\r\\n\\t]+", " ")
                .replaceAll("\\s{2,}", " ")
                .trim()
                .toLowerCase();
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("Не удалось вычислить hash", e);
        }
    }
}
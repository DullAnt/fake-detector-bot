package com.fakedetector.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "checked_posts",
        uniqueConstraints = {
                @UniqueConstraint(columnNames = {"post_key"})
        }
)
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CheckedPost {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "post_key", nullable = false, unique = true, length = 128)
    private String postKey;

    @Column(name = "original_text", columnDefinition = "TEXT", nullable = false)
    private String originalText;

    @Column(name = "normalized_text", columnDefinition = "TEXT", nullable = false)
    private String normalizedText;

    @Column(name = "likes_count", nullable = false)
    private Integer likesCount;

    @Column(name = "dislikes_count", nullable = false)
    private Integer dislikesCount;

    @Column(name = "comments_count", nullable = false)
    private Integer commentsCount;

    @Column(name = "last_analysis_version", nullable = false)
    private Integer lastAnalysisVersion;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
package com.fakedetector.repository;

import com.fakedetector.entity.AnalysisComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AnalysisCommentRepository extends JpaRepository<AnalysisComment, Long> {

    @Query("""
            SELECT c
            FROM AnalysisComment c
            WHERE c.post.id = :postId
              AND c.status = :status
            ORDER BY c.createdAt DESC
            """)
    List<AnalysisComment> findPublishedCommentsByPostId(
            @Param("postId") Long postId,
            @Param("status") AnalysisComment.CommentStatus status
    );

    @Query("""
            SELECT COUNT(c)
            FROM AnalysisComment c
            WHERE c.post.id = :postId
              AND c.status = :status
            """)
    long countPublishedCommentsByPostId(
            @Param("postId") Long postId,
            @Param("status") AnalysisComment.CommentStatus status
    );
}
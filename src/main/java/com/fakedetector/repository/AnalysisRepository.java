package com.fakedetector.repository;

import com.fakedetector.entity.AnalysisResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AnalysisRepository extends JpaRepository<AnalysisResult, Long> {

    Optional<AnalysisResult> findFirstByPost_IdAndLatestTrue(Long postId);

    List<AnalysisResult> findTop5ByPost_IdOrderByCreatedAtDesc(Long postId);

    List<AnalysisResult> findByPost_IdAndLatestTrue(Long postId);

    long countByPost_Id(Long postId);
}
package com.fakedetector.repository;

import com.fakedetector.entity.AnalysisResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AnalysisRepository extends JpaRepository<AnalysisResult, Long> {
    
    Optional<AnalysisResult> findByChannelIdAndMessageId(Long channelId, Long messageId);
    
    List<AnalysisResult> findByChannelIdOrderByCreatedAtDesc(Long channelId);
    
    List<AnalysisResult> findByVerdictOrderByCreatedAtDesc(AnalysisResult.Verdict verdict);
}

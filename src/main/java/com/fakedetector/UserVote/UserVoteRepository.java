package com.fakedetector.UserVote;

import com.fakedetector.UserVote.UserVote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserVoteRepository extends JpaRepository<UserVote, Long> {
    Optional<UserVote> findByUserIdAndAnalysisResultId(Long userId, Long analysisId);
}

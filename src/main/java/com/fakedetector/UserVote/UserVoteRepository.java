package com.fakedetector.UserVote;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserVoteRepository extends JpaRepository<UserVote, Long> {
    Optional<UserVote> findByUserIdAndPost_Id(Long userId, Long postId);
}
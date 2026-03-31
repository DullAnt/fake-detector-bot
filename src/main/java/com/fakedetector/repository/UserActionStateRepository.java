package com.fakedetector.repository;

import com.fakedetector.entity.UserActionState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface UserActionStateRepository extends JpaRepository<UserActionState, Long> {

    Optional<UserActionState> findByUserIdAndExpiresAtAfter(Long userId, LocalDateTime now);

    Optional<UserActionState> findByUserId(Long userId);

    void deleteByUserId(Long userId);
}
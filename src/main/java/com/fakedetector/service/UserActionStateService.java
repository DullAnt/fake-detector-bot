package com.fakedetector.service;

import com.fakedetector.entity.UserActionState;
import com.fakedetector.repository.UserActionStateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserActionStateService {

    private static final long COMMENT_EXPIRE_MINUTES = 15;

    private final UserActionStateRepository repository;

    @Transactional
    public void startWaitingComment(Long userId, Long chatId, Long postId) {
        Optional<UserActionState> existing = repository.findByUserId(userId);

        UserActionState state = existing.orElseGet(UserActionState::new);
        state.setUserId(userId);
        state.setChatId(chatId);
        state.setActionType(UserActionState.ActionType.WAITING_COMMENT);
        state.setTargetPostId(postId);
        state.setExpiresAt(LocalDateTime.now().plusMinutes(COMMENT_EXPIRE_MINUTES));

        repository.save(state);
    }

    @Transactional(readOnly = true)
    public Optional<UserActionState> getActiveState(Long userId) {
        return repository.findByUserIdAndExpiresAtAfter(userId, LocalDateTime.now());
    }

    @Transactional
    public void clearState(Long userId) {
        repository.deleteByUserId(userId);
    }
}
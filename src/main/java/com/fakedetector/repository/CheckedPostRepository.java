package com.fakedetector.repository;

import com.fakedetector.entity.CheckedPost;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CheckedPostRepository extends JpaRepository<CheckedPost, Long> {
    Optional<CheckedPost> findByPostKey(String postKey);
}
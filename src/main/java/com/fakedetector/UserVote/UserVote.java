package com.fakedetector.UserVote;

import com.fakedetector.entity.CheckedPost;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "user_votes", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"user_id", "post_id"})
})
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserVote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private CheckedPost post;

    @Column(name = "is_like", nullable = false)
    private boolean isLike;
}
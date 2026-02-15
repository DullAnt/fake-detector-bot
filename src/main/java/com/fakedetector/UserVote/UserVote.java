package com.fakedetector.UserVote;

import com.fakedetector.entity.AnalysisResult;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


@Entity
@Table(name = "user_votes", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"user_id", "analysis_id"})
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

    @ManyToOne
    @JoinColumn(name = "analysis_id", nullable = false)
    private AnalysisResult analysisResult;

    @Column(name = "is_like")
    private boolean isLike; // true = лайк, false = дизлайк
}

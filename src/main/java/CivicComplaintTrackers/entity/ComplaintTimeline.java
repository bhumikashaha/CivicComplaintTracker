package CivicComplaintTrackers.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "complaint_timeline")
@Getter
@Setter
@NoArgsConstructor
public class ComplaintTimeline {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complaint_id", nullable = false)
    private Complaint complaint;

    /** CREATED, AI_ANALYSIS, ASSIGNED, STATUS_CHANGE, ESCALATED, MERGED, REOPENED, EDITED, CLOSED */
    @Column(name = "action_type", nullable = false, length = 30)
    private String actionType;

    @Column(name = "status_after", length = 20)
    private String statusAfter;

    @Column(length = 1000)
    private String remarks;

    @Column(name = "actor_name", length = 100)
    private String actorName;

    /** ADMIN, OFFICER, CITIZEN or SYSTEM */
    @Column(name = "actor_role", length = 20)
    private String actorRole;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
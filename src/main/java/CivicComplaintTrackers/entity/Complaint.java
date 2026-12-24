package CivicComplaintTrackers.entity;

import java.time.LocalDateTime;
import java.time.Duration;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "complaints", indexes = {
        @Index(name = "idx_complaints_status", columnList = "status"),
        @Index(name = "idx_complaints_ward", columnList = "ward_id"),
        @Index(name = "idx_complaints_category", columnList = "category_id"),
        @Index(name = "idx_complaints_officer", columnList = "assigned_officer_id"),
        @Index(name = "idx_complaints_sla", columnList = "sla_deadline"),
        @Index(name = "idx_complaints_created", columnList = "created_at"),
        @Index(name = "idx_complaints_location", columnList = "latitude, longitude")
})
@Getter
@Setter
@NoArgsConstructor
public class Complaint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Format CMP-yyyyMMdd-XXXXXX */
    @Column(name = "tracking_id", nullable = false, unique = true, length = 30)
    private String trackingId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "citizen_id", nullable = false)
    private User citizen;

    @Column(nullable = false, length = 150)
    private String title;

    /** Original text written by the citizen (English / Hindi / Marathi) */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id", nullable = false)
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ward_id")
    private Ward ward;

    @Column(length = 255)
    private String address;

    private Double latitude;

    private Double longitude;

    /** Urgent, High, Medium, Low */
    @Column(nullable = false, length = 20)
    private String priority;

    @Column(name = "priority_reason", length = 500)
    private String priorityReason;

    /** SUBMITTED, ASSIGNED, IN_PROGRESS, RESOLVED, CLOSED, REJECTED, REOPENED, MERGED */
    @Column(nullable = false, length = 20)
    private String status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_officer_id")
    private User assignedOfficer;

    @Column(name = "escalation_level", nullable = false)
    private int escalationLevel = 0;

    @Column(name = "escalated_to_admin", nullable = false)
    private boolean escalatedToAdmin = false;

    @Column(name = "sla_deadline")
    private LocalDateTime slaDeadline;

    @Column(name = "photo_path", length = 255)
    private String photoPath;

    @Column(name = "resolution_photo_path", length = 255)
    private String resolutionPhotoPath;

    @Column(name = "resolution_remarks", columnDefinition = "TEXT")
    private String resolutionRemarks;

    @Column(name = "ai_photo_label", length = 100)
    private String aiPhotoLabel;

    @Column(name = "ai_photo_note", length = 500)
    private String aiPhotoNote;

    @Column(name = "ai_used", nullable = false)
    private boolean aiUsed = false;

    /** Comma separated complaint ids shown as "possible duplicates" when citizen chose Submit anyway */
    @Column(name = "possible_duplicate_ids", length = 255)
    private String possibleDuplicateIds;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "merged_into_id")
    private Complaint mergedInto;

    @Column(name = "duplicate_count", nullable = false)
    private int duplicateCount = 0;

    private Integer rating;

    @Column(length = 1000)
    private String feedback;

    @Column(name = "reopen_count", nullable = false)
    private int reopenCount = 0;

    @Column(name = "reject_reason", length = 500)
    private String rejectReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "assigned_at")
    private LocalDateTime assignedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }
    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    /** True while the complaint still needs work. */
    public boolean isOpen() {
        return "SUBMITTED".equals(status) || "ASSIGNED".equals(status)
                || "IN_PROGRESS".equals(status) || "REOPENED".equals(status);
    }

    public boolean isOverdue() {
        return isOpen() && slaDeadline != null && slaDeadline.isBefore(LocalDateTime.now());
    }

    /** "2d 5h left" or "Overdue by 3h 10m". Shows "-" when the complaint is not open. */
    public String getSlaLabel() {
        if (!isOpen() || slaDeadline == null) {
            return "-";
        }
        LocalDateTime now = LocalDateTime.now();
        boolean overdue = slaDeadline.isBefore(now);
        long minutes = Math.abs(Duration.between(now, slaDeadline).toMinutes());
        long days = minutes / 1440;
        long hours = (minutes % 1440) / 60;
        long mins = minutes % 60;
        String text = days > 0 ? days + "d " + hours + "h" : hours > 0 ? hours + "h " + mins + "m" : mins + "m";
        return overdue ? "Overdue by " + text : text + " left";
    }
}
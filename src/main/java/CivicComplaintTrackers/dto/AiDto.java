package CivicComplaintTrackers.dto;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** AI related objects in one file. */
public class AiDto {

    private AiDto() {
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DuplicateInfo {
        private Long id;
        private String trackingId;
        private String title;
        private String summary;
        private String status;
        private String categoryName;
        private int distanceMeters;
        private LocalDateTime createdAt;
    }

    /** Result of the AI (or keyword fallback) analysis. Also returned as JSON to the browser. */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class AiResult {
        private Long categoryId;
        private String categoryName;
        private Long departmentId;
        private String departmentName;
        private String priority;
        private String priorityReason;
        private String shortTitle;
        private String photoIssueLabel;
        private boolean photoMatchesDescription = true;
        private String photoNote;
        private boolean aiUsed;
        private String notice;
        private List<DuplicateInfo> duplicates = new ArrayList<>();
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class WeeklySummary {
        private String summary;
        private List<String> trends = new ArrayList<>();
        private List<String> recommendations = new ArrayList<>();
        /** The computed statistics (shown even when AI fails). */
        private List<String> statsLines = new ArrayList<>();
        private boolean aiUsed;
        private String notice;
        private LocalDateTime generatedAt = LocalDateTime.now();
    }
}
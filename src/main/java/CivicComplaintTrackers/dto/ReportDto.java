package CivicComplaintTrackers.dto;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Filters, chart rows, heatmap points and officer performance in one file. */
public class ReportDto {

    private ReportDto() {
    }

    /** Filter values for complaint lists. Citizen/officer id is never part of this. */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class ComplaintFilter {
        private String status;
        private String priority;
        private String keyword;
        private Long categoryId;
        private Long departmentId;
        private Long wardId;

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate from;

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate to;

        private Boolean overdue;
        private Boolean escalated;
    }

    /** One bar / slice of a chart or one row of a grouped table. */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChartRow {
        private String label;
        private long count;
    }

    /** One complaint location for the Leaflet heatmap (JSON). */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class HeatPoint {
        private Long id;
        private String trackingId;
        private String title;
        private String category;
        private String status;
        private String priority;
        private String ward;
        private double lat;
        private double lng;
        private double weight;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class OfficerPerformance {
        private Long officerId;
        private String officerName;
        private String department;
        private String level;
        private long totalAssigned;
        private long totalResolved;
        private double onTimePercent;
        private Double averageRating;
        private double averageResolutionHours;
        private double reopenPercent;
        private double speedScore;
        /** null when there is not enough data */
        private Double score;
        private boolean hasData;
    }
}
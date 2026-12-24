package CivicComplaintTrackers.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import CivicComplaintTrackers.dto.AiDto.WeeklySummary;
import CivicComplaintTrackers.dto.ReportDto.ChartRow;
import CivicComplaintTrackers.dto.ReportDto.ComplaintFilter;
import CivicComplaintTrackers.dto.ReportDto.HeatPoint;
import CivicComplaintTrackers.dto.ReportDto.OfficerPerformance;
import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.entity.SlaSetting;
import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.repository.ComplaintRepository;
import lombok.RequiredArgsConstructor;

/** Dashboard numbers, chart rows, heatmap points, officer performance and the weekly AI summary. */
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private static final List<String> OPEN = ComplaintService.OPEN_STATUSES;

    private final ComplaintRepository complaintRepository;
    private final UserService userService;
    private final MasterDataService masterDataService;
    private final ComplaintService complaintService;
    private final AiService aiService;

    /** The last generated weekly summary (kept in memory, no table needed). */
    private volatile WeeklySummary lastSummary;

    // =====================================================================
    // Totals
    // =====================================================================

    public Map<String, Long> publicStats() {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("total", complaintRepository.count());
        m.put("resolved", complaintRepository.countByStatusIn(List.of("RESOLVED", "CLOSED")));
        m.put("inProgress", complaintRepository.countByStatusIn(OPEN));
        return m;
    }

    public Map<String, Long> adminTotals() {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("total", complaintRepository.count());
        m.put("open", complaintRepository.countByStatusIn(OPEN));
        m.put("resolved", complaintRepository.countByStatus("RESOLVED"));
        m.put("closed", complaintRepository.countByStatus("CLOSED"));
        m.put("overdue", complaintRepository.countBySlaDeadlineBeforeAndStatusIn(LocalDateTime.now(), OPEN));
        m.put("escalated", complaintRepository.countByEscalatedToAdminTrueAndStatusIn(OPEN));
        m.put("unassigned", complaintRepository.countByAssignedOfficerIsNullAndStatusIn(List.of("SUBMITTED")));
        return m;
    }

    /** Number shown on the Admin sidebar badge: unassigned + escalated to admin. */
    public long adminBadge() {
        return complaintRepository.countByAssignedOfficerIsNullAndStatusIn(List.of("SUBMITTED"))
                + complaintRepository.countByEscalatedToAdminTrueAndStatusIn(OPEN);
    }

    public Map<String, Long> citizenTotals(Long citizenId) {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("total", complaintRepository.countByCitizenId(citizenId));
        m.put("open", complaintRepository.countByCitizenIdAndStatusIn(citizenId, OPEN));
        m.put("resolved", complaintRepository.countByCitizenIdAndStatusIn(citizenId, List.of("RESOLVED")));
        m.put("closed", complaintRepository.countByCitizenIdAndStatusIn(citizenId, List.of("CLOSED")));
        return m;
    }

    public Map<String, Long> officerTotals(Long officerId) {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("assigned", complaintRepository.countByAssignedOfficerIdAndStatusIn(officerId, OPEN));
        m.put("inProgress", complaintRepository.countByAssignedOfficerIdAndStatusIn(officerId, List.of("IN_PROGRESS")));
        m.put("resolvedThisMonth", complaintRepository.countByAssignedOfficerIdAndResolvedAtGreaterThanEqual(
                officerId, LocalDate.now().withDayOfMonth(1).atStartOfDay()));
        m.put("overdue", complaintRepository.countByAssignedOfficerIdAndSlaDeadlineBeforeAndStatusIn(
                officerId, LocalDateTime.now(), OPEN));
        m.put("escalated", escalatedToOfficerCount(officerId));
        return m;
    }

    public long escalatedToOfficerCount(Long officerId) {
        return complaintRepository.countByAssignedOfficerIdAndEscalationLevelGreaterThanAndStatusIn(
                officerId, 0, OPEN);
    }

    public List<Complaint> recentForCitizen(Long citizenId) {
        return complaintRepository.findTop5ByCitizenIdOrderByCreatedAtDesc(citizenId);
    }

    /** Open complaints of an officer, nearest SLA deadline first. */
    public List<Complaint> officerSlaList(Long officerId) {
        return complaintRepository.findTop5ByAssignedOfficerIdAndStatusInOrderBySlaDeadlineAsc(officerId, OPEN);
    }

    // =====================================================================
    // Chart rows
    // =====================================================================

    public List<ChartRow> statusRows() {
        return statusRows(complaintRepository.countGroupByStatus());
    }

    public List<ChartRow> statusRowsForCitizen(Long citizenId) {
        return statusRows(complaintRepository.countGroupByStatusForCitizen(citizenId));
    }

    public List<ChartRow> statusRowsForOfficer(Long officerId) {
        return statusRows(complaintRepository.countGroupByStatusForOfficer(officerId));
    }

    public List<ChartRow> categoryCounts() {
        return rows(complaintRepository.countGroupByCategory());
    }

    public List<ChartRow> wardCounts() {
        return rows(complaintRepository.countGroupByWard());
    }

    public List<ChartRow> departmentCounts() {
        return rows(complaintRepository.countGroupByDepartment());
    }

    public List<ChartRow> priorityCounts() {
        return rows(complaintRepository.countGroupByPriority());
    }

    /** Complaints created per month for the last N months (months without data show 0). */
    public List<ChartRow> monthlyTrend(int months) {
        YearMonth start = YearMonth.now().minusMonths(months - 1L);
        Map<YearMonth, Long> map = new LinkedHashMap<>();
        for (int i = 0; i < months; i++) {
            map.put(start.plusMonths(i), 0L);
        }
        for (Object[] r : complaintRepository.countMonthlyTrend(start.atDay(1).atStartOfDay())) {
            YearMonth ym = YearMonth.of(((Number) r[0]).intValue(), ((Number) r[1]).intValue());
            if (map.containsKey(ym)) {
                map.put(ym, ((Number) r[2]).longValue());
            }
        }
        List<ChartRow> result = new ArrayList<>();
        map.forEach((ym, count) -> result.add(new ChartRow(
                ym.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + ym.getYear(), count)));
        return result;
    }

    private List<ChartRow> rows(List<Object[]> raw) {
        List<ChartRow> result = new ArrayList<>();
        for (Object[] r : raw) {
            result.add(new ChartRow(String.valueOf(r[0]), ((Number) r[1]).longValue()));
        }
        return result;
    }

    private List<ChartRow> statusRows(List<Object[]> raw) {
        Map<String, Long> map = new HashMap<>();
        for (Object[] r : raw) {
            map.put(String.valueOf(r[0]), ((Number) r[1]).longValue());
        }
        List<ChartRow> result = new ArrayList<>();
        for (String status : ComplaintService.ALL_STATUSES) {
            long n = map.getOrDefault(status, 0L);
            if (n > 0) {
                result.add(new ChartRow(status, n));
            }
        }
        return result;
    }

    // =====================================================================
    // Heatmap
    // =====================================================================

    public List<HeatPoint> heatPoints(ComplaintFilter filter) {
        List<HeatPoint> points = new ArrayList<>();
        for (Complaint c : complaintService.searchAll(filter, null, null)) {
            if (c.getLatitude() == null || c.getLongitude() == null) {
                continue;
            }
            points.add(new HeatPoint(c.getId(), c.getTrackingId(), c.getTitle(), c.getCategory().getName(),
                    c.getStatus(), c.getPriority(), c.getWard() != null ? c.getWard().getName() : "-",
                    c.getLatitude(), c.getLongitude(), weight(c.getPriority())));
            if (points.size() >= 3000) {
                break;
            }
        }
        return points;
    }

    private double weight(String priority) {
        return switch (priority) {
            case "Urgent" -> 1.0;
            case "High" -> 0.8;
            case "Medium" -> 0.5;
            default -> 0.3;
        };
    }

    // =====================================================================
    // Officer performance
    // =====================================================================

    public OfficerPerformance performance(User officer) {
        List<Complaint> resolved = complaintRepository.findResolvedByOfficer(officer.getId());
        return buildPerformance(officer, resolved, countAssigned(officer.getId()), slaHoursMap());
    }

    /** All officers, best score first (officers without data at the end). */
    public List<OfficerPerformance> leaderboard() {
        Map<String, Integer> sla = slaHoursMap();
        Map<Long, List<Complaint>> byOfficer = complaintRepository.findAllResolvedWithOfficer().stream()
                .collect(Collectors.groupingBy(c -> c.getAssignedOfficer().getId()));
        List<OfficerPerformance> list = new ArrayList<>();
        for (User officer : userService.listOfficers()) {
            list.add(buildPerformance(officer, byOfficer.getOrDefault(officer.getId(), List.of()),
                    countAssigned(officer.getId()), sla));
        }
        list.sort(Comparator
                .comparingDouble((OfficerPerformance p) -> p.getScore() == null ? -1.0 : p.getScore())
                .reversed()
                .thenComparing(OfficerPerformance::getOfficerName));
        return list;
    }

    private long countAssigned(Long officerId) {
        return complaintRepository.countByAssignedOfficerIdAndStatusIn(officerId, ComplaintService.ALL_STATUSES);
    }

    /**
     * score = 40 x onTimeRate + 30 x (avgRating / 5) + 20 x speedScore + 10 x (1 - reopenRate).
     * If there are no ratings yet, the rating part is skipped and the rest is scaled to 100.
     */
    private OfficerPerformance buildPerformance(User officer, List<Complaint> resolved, long assigned,
                                                Map<String, Integer> slaHours) {
        OfficerPerformance p = new OfficerPerformance();
        p.setOfficerId(officer.getId());
        p.setOfficerName(officer.getFullName());
        p.setDepartment(officer.getDepartment() != null ? officer.getDepartment().getName() : "-");
        p.setLevel(officer.getOfficerLevel());
        p.setTotalAssigned(assigned);
        p.setTotalResolved(resolved.size());
        if (resolved.isEmpty()) {
            p.setHasData(false);
            return p;
        }
        int onTime = 0;
        int reopened = 0;
        int ratingCount = 0;
        double ratingSum = 0;
        double speedSum = 0;
        double hoursSum = 0;
        for (Complaint c : resolved) {
            if (c.getSlaDeadline() != null && !c.getResolvedAt().isAfter(c.getSlaDeadline())) {
                onTime++;
            }
            if (c.getReopenCount() > 0) {
                reopened++;
            }
            if (c.getRating() != null) {
                ratingSum += c.getRating();
                ratingCount++;
            }
            double hours = Duration.between(c.getCreatedAt(), c.getResolvedAt()).toMinutes() / 60.0;
            hoursSum += hours;
            int allowed = slaHours.getOrDefault(c.getPriority(), 168);
            speedSum += Math.max(0, 1 - hours / allowed);
        }
        int n = resolved.size();
        double onTimeRate = onTime / (double) n;
        double speedScore = speedSum / n;
        double reopenRate = reopened / (double) n;
        Double avgRating = ratingCount > 0 ? ratingSum / ratingCount : null;

        double score;
        if (avgRating != null) {
            score = 40 * onTimeRate + 30 * (avgRating / 5.0) + 20 * speedScore + 10 * (1 - reopenRate);
        } else {
            score = (40 * onTimeRate + 20 * speedScore + 10 * (1 - reopenRate)) / 70.0 * 100.0;
        }
        p.setHasData(true);
        p.setOnTimePercent(round1(onTimeRate * 100));
        p.setAverageRating(avgRating == null ? null : round1(avgRating));
        p.setAverageResolutionHours(round1(hoursSum / n));
        p.setReopenPercent(round1(reopenRate * 100));
        p.setSpeedScore(round1(speedScore * 100));
        p.setScore(round1(score));
        return p;
    }

    private Map<String, Integer> slaHoursMap() {
        Map<String, Integer> map = new HashMap<>();
        for (SlaSetting s : masterDataService.listSla()) {
            map.put(s.getPriority(), s.getResolutionHours());
        }
        return map;
    }

    /** Keys: resolved, slaCompliance (percent), avgResolutionHours. */
    public Map<String, Object> resolutionStats() {
        List<Complaint> list = complaintRepository.findAllResolvedWithOfficer();
        long onTime = 0;
        double hours = 0;
        for (Complaint c : list) {
            if (c.getSlaDeadline() != null && !c.getResolvedAt().isAfter(c.getSlaDeadline())) {
                onTime++;
            }
            hours += Duration.between(c.getCreatedAt(), c.getResolvedAt()).toMinutes() / 60.0;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("resolved", (long) list.size());
        m.put("slaCompliance", list.isEmpty() ? 0.0 : round1(onTime * 100.0 / list.size()));
        m.put("avgResolutionHours", list.isEmpty() ? 0.0 : round1(hours / list.size()));
        return m;
    }

    // =====================================================================
    // Weekly AI summary (last 7 days vs the 7 days before)
    // =====================================================================

    public WeeklySummary lastSummary() {
        return lastSummary;
    }

    public WeeklySummary generateWeeklySummary() {
        LocalDateTime now = LocalDateTime.now();
        List<Complaint> current = complaintRepository.findCreatedBetween(now.minusDays(7), now);
        List<Complaint> previous = complaintRepository.findCreatedBetween(now.minusDays(14), now.minusDays(7));
        List<String> lines = buildStatsLines(current, previous);

        WeeklySummary summary = aiService.summarizeWeek(String.join("\n", lines));
        summary.setStatsLines(lines);
        summary.setGeneratedAt(now);
        lastSummary = summary;
        return summary;
    }

    private List<String> buildStatsLines(List<Complaint> current, List<Complaint> previous) {
        List<String> lines = new ArrayList<>();
        lines.add("Period: the last 7 days compared with the 7 days before that");
        lines.add("Total complaints: " + current.size() + " (previous week: " + previous.size() + ", "
                + change(current.size(), previous.size()) + ")");
        addGroup(lines, "category", current, previous, c -> c.getCategory().getName());
        addGroup(lines, "ward", current, previous, c -> c.getWard() != null ? c.getWard().getName() : "Unknown");
        addGroup(lines, "department", current, previous, c -> c.getDepartment().getName());
        addGroup(lines, "priority", current, previous, Complaint::getPriority);
        lines.add("SLA breaches among these complaints: " + breaches(current) + " (previous week: "
                + breaches(previous) + ")");
        lines.add("Average resolution time in hours of resolved complaints: " + avgResolution(current)
                + " (previous week: " + avgResolution(previous) + ")");
        return lines;
    }

    private void addGroup(List<String> lines, String name, List<Complaint> current, List<Complaint> previous,
                          Function<Complaint, String> key) {
        lines.add("By " + name + " (this week): " + group(current, key));
        lines.add("By " + name + " (previous week): " + group(previous, key));
    }

    private String group(List<Complaint> list, Function<Complaint, String> key) {
        Map<String, Long> counts = list.stream().collect(Collectors.groupingBy(key, Collectors.counting()));
        if (counts.isEmpty()) {
            return "none";
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(6)
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining(", "));
    }

    private long breaches(List<Complaint> list) {
        long n = 0;
        for (Complaint c : list) {
            boolean late = c.getResolvedAt() != null && c.getSlaDeadline() != null
                    && c.getResolvedAt().isAfter(c.getSlaDeadline());
            if (late || c.isOverdue()) {
                n++;
            }
        }
        return n;
    }

    private String avgResolution(List<Complaint> list) {
        double total = 0;
        int n = 0;
        for (Complaint c : list) {
            if (c.getResolvedAt() != null) {
                total += Duration.between(c.getCreatedAt(), c.getResolvedAt()).toMinutes() / 60.0;
                n++;
            }
        }
        return n == 0 ? "not available" : String.format(Locale.ENGLISH, "%.1f", total / n);
    }

    private String change(long current, long previous) {
        if (previous == 0) {
            return current == 0 ? "no change" : "new activity";
        }
        return String.format(Locale.ENGLISH, "%+.0f%%", (current - previous) * 100.0 / previous);
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
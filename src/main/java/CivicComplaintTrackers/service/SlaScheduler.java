package CivicComplaintTrackers.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.entity.ComplaintTimeline;
import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.repository.ComplaintRepository;
import CivicComplaintTrackers.repository.ComplaintTimelineRepository;
import lombok.RequiredArgsConstructor;

/**
 * Scheduled jobs:
 *  1. SLA escalation: level 0 -> senior officer, level 1 (or no senior) -> Admin. Never the same level twice.
 *  2. Auto-close of RESOLVED complaints that the citizen did not answer.
 */
@Service
@RequiredArgsConstructor
public class SlaScheduler {

    private static final Logger log = LoggerFactory.getLogger(SlaScheduler.class);
    private static final List<String> ESCALATION_STATUSES = List.of("SUBMITTED", "ASSIGNED", "IN_PROGRESS", "REOPENED");

    private final ComplaintRepository complaintRepository;
    private final ComplaintTimelineRepository timelineRepository;
    private final UserService userService;
    private final MasterDataService masterDataService;
    private final EmailService emailService;

    @Value("${app.sla.autoclose-days:7}")
    private int autoCloseDays;

    @Scheduled(fixedDelayString = "${app.sla.scheduler-interval-ms:900000}",
            initialDelayString = "${app.sla.scheduler-interval-ms:900000}")
    @Transactional
    public void escalateOverdueComplaints() {
        LocalDateTime now = LocalDateTime.now();
        List<Complaint> overdue = complaintRepository.findOverdueForEscalation(now, ESCALATION_STATUSES);
        if (!overdue.isEmpty()) {
            log.info("SLA check: {} overdue complaint(s) found", overdue.size());
        }
        for (Complaint complaint : overdue) {
            try {
                escalate(complaint, now);
            } catch (Exception e) {
                log.error("Could not escalate complaint {}: {}", complaint.getTrackingId(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.sla.scheduler-interval-ms:900000}",
            initialDelayString = "${app.sla.scheduler-interval-ms:900000}")
    @Transactional
    public void autoCloseResolvedComplaints() {
        LocalDateTime now = LocalDateTime.now();
        List<Complaint> resolved = complaintRepository.findResolvedBefore(now.minusDays(autoCloseDays));
        for (Complaint complaint : resolved) {
            try {
                complaint.setStatus("CLOSED");
                complaint.setClosedAt(now);
                complaintRepository.save(complaint);
                addTimeline(complaint, "CLOSED", "CLOSED",
                        "Auto-closed: no response from the citizen within " + autoCloseDays + " days of resolution");
                emailService.statusUpdate(complaint, "Your complaint was resolved and has been closed automatically "
                        + "because we did not receive a response from you within " + autoCloseDays + " days.");
            } catch (Exception e) {
                log.error("Could not auto-close complaint {}: {}", complaint.getTrackingId(), e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------

    private void escalate(Complaint c, LocalDateTime now) {
        if (c.getEscalationLevel() == 0) {
            Long excludeId = c.getAssignedOfficer() != null ? c.getAssignedOfficer().getId() : null;
            Long wardId = c.getWard() != null ? c.getWard().getId() : null;
            Optional<User> senior = userService.pickOfficer(c.getDepartment().getId(), wardId, true, excludeId);
            if (senior.isPresent()) {
                User officer = senior.get();
                c.setAssignedOfficer(officer);
                c.setAssignedAt(now);
                c.setEscalationLevel(1);
                if ("SUBMITTED".equals(c.getStatus())) {
                    c.setStatus("ASSIGNED");
                }
                c.setSlaDeadline(now.plusHours(masterDataService.getSlaHours(c.getPriority())));
                complaintRepository.save(c);
                addTimeline(c, "ESCALATED", c.getStatus(),
                        "Auto-escalated to senior officer " + officer.getFullName() + " (SLA deadline missed)");
                emailService.escalatedToSenior(c, officer);
                emailService.escalatedToCitizen(c);
                return;
            }
        }
        // level 1 already done, or no senior officer available: escalate to Admin
        c.setEscalationLevel(2);
        c.setEscalatedToAdmin(true);
        complaintRepository.save(c);
        addTimeline(c, "ESCALATED", c.getStatus(), "Escalated to Admin (SLA deadline missed again)");
        emailService.escalatedToAdmin(c, userService.activeAdmins());
    }

    private void addTimeline(Complaint c, String actionType, String statusAfter, String remarks) {
        ComplaintTimeline entry = new ComplaintTimeline();
        entry.setComplaint(c);
        entry.setActionType(actionType);
        entry.setStatusAfter(statusAfter);
        entry.setRemarks(remarks);
        entry.setActorName("System");
        entry.setActorRole("SYSTEM");
        timelineRepository.save(entry);
    }
}
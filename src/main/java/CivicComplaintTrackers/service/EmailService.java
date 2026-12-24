package CivicComplaintTrackers.service;

import java.time.format.DateTimeFormatter;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.entity.User;

/**
 * All emails are composed in the caller's thread (so lazy fields can be read safely)
 * and sent asynchronously. A failed email never fails the main action.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    private final JavaMailSender mailSender;
    private final EmailService self;
    private final boolean enabled;
    private final String from;
    private final String baseUrl;

    public EmailService(JavaMailSender mailSender,
                        @Lazy EmailService self,
                        @Value("${app.mail.enabled:true}") boolean enabled,
                        @Value("${app.mail.from:}") String from,
                        @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        this.mailSender = mailSender;
        this.self = self;
        this.enabled = enabled;
        this.from = from;
        this.baseUrl = baseUrl;
    }

    /** Sends one plain text email in a background thread. */
    @Async
    public void send(String to, String subject, String body) {
        if (!enabled || to == null || to.isBlank() || to.endsWith("@civic.local")) {
            return;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            if (from != null && !from.isBlank()) {
                message.setFrom(from);
            }
            message.setTo(to);
            message.setSubject(subject);
            message.setText(body);
            mailSender.send(message);
        } catch (Exception e) {
            log.warn("Email to {} could not be sent: {}", to, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ composers

    public void complaintSubmitted(Complaint c) {
        try {
            String body = greeting(c.getCitizen())
                    + "Your complaint has been registered successfully.\n\n"
                    + details(c)
                    + (c.getSlaDeadline() != null ? "Expected resolution by: " + c.getSlaDeadline().format(FMT) + "\n" : "")
                    + "\nTrack it anytime (no login needed): " + trackUrl(c) + "\n" + footer();
            queue(c.getCitizen().getEmail(), "Complaint received - " + c.getTrackingId(), body);
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    public void complaintAssigned(Complaint c, User officer) {
        try {
            String body = greeting(officer)
                    + "A complaint has been assigned to you.\n\n"
                    + details(c)
                    + (c.getSlaDeadline() != null ? "Resolve before: " + c.getSlaDeadline().format(FMT) + "\n" : "")
                    + "\nPlease log in to the Officer portal: " + baseUrl + "/officer/login\n" + footer();
            queue(officer.getEmail(), "New complaint assigned - " + c.getTrackingId(), body);
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    /** Generic status mail to the citizen (in progress, resolved, rejected, closed ...). */
    public void statusUpdate(Complaint c, String message) {
        try {
            String body = greeting(c.getCitizen())
                    + message + "\n\n"
                    + details(c)
                    + "\nTrack it here: " + trackUrl(c) + "\n" + footer();
            queue(c.getCitizen().getEmail(), "Complaint " + c.getTrackingId() + " - status: " + c.getStatus(), body);
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    public void complaintMerged(Complaint merged, Complaint primary) {
        try {
            String body = greeting(merged.getCitizen())
                    + "Your complaint " + merged.getTrackingId() + " describes the same problem as complaint "
                    + primary.getTrackingId() + ", so both have been merged. "
                    + "You can follow the progress using the tracking ID " + primary.getTrackingId() + ".\n"
                    + "\nTrack it here: " + trackUrl(primary) + "\n" + footer();
            queue(merged.getCitizen().getEmail(), "Complaint " + merged.getTrackingId() + " merged", body);
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    public void escalatedToSenior(Complaint c, User senior) {
        try {
            String body = greeting(senior)
                    + "A complaint missed its SLA deadline and has been escalated to you.\n\n"
                    + details(c)
                    + (c.getSlaDeadline() != null ? "New deadline: " + c.getSlaDeadline().format(FMT) + "\n" : "")
                    + "\nOfficer portal: " + baseUrl + "/officer/login\n" + footer();
            queue(senior.getEmail(), "Escalated complaint - " + c.getTrackingId(), body);
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    public void escalatedToCitizen(Complaint c) {
        try {
            String body = greeting(c.getCitizen())
                    + "Your complaint took longer than expected, so it has been escalated to a senior officer "
                    + "for faster action.\n\n"
                    + details(c)
                    + "\nTrack it here: " + trackUrl(c) + "\n" + footer();
            queue(c.getCitizen().getEmail(), "Complaint " + c.getTrackingId() + " escalated", body);
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    public void escalatedToAdmin(Complaint c, List<User> admins) {
        try {
            String body = "Hello Admin,\n\nComplaint " + c.getTrackingId()
                    + " missed its SLA deadline again and needs your attention.\n\n"
                    + details(c)
                    + "\nAdmin portal: " + baseUrl + "/admin/login\n" + footer();
            for (User admin : admins) {
                queue(admin.getEmail(), "Complaint escalated to Admin - " + c.getTrackingId(), body);
            }
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    public void officerCreated(User officer, String tempPassword) {
        try {
            String body = greeting(officer)
                    + "An officer account has been created for you in the Civic Complaint Tracker.\n\n"
                    + "Login page: " + baseUrl + "/officer/login\n"
                    + "Username: " + officer.getUsername() + "\n"
                    + "Temporary password: " + tempPassword + "\n\n"
                    + "Please change your password after your first login.\n" + footer();
            queue(officer.getEmail(), "Your officer account", body);
        } catch (Exception e) {
            log.warn("Could not prepare email: {}", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ helpers

    private void queue(String to, String subject, String body) {
        try {
            self.send(to, subject, body);
        } catch (Exception e) {
            log.warn("Email to {} could not be queued: {}", to, e.getMessage());
        }
    }

    private String greeting(User user) {
        return "Dear " + user.getFullName() + ",\n\n";
    }

    private String trackUrl(Complaint c) {
        return baseUrl + "/track/" + c.getTrackingId();
    }

    private String details(Complaint c) {
        return "Tracking ID: " + c.getTrackingId() + "\n"
                + "Category: " + c.getCategory().getName() + "\n"
                + "Priority: " + c.getPriority() + "\n"
                + "Status: " + c.getStatus() + "\n";
    }

    private String footer() {
        return "\nRegards,\nCivic Complaint Tracker\n";
    }
}
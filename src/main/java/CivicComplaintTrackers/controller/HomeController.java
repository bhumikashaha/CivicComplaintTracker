package CivicComplaintTrackers.controller;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.service.AnalyticsService;
import CivicComplaintTrackers.service.ComplaintService;
import lombok.RequiredArgsConstructor;

/** Public pages: landing page and tracking by ID (no login, no personal data). */
@Controller
@RequiredArgsConstructor
public class HomeController {

    private static final Pattern TRACKING_PATTERN = Pattern.compile("^CMP-\\d{8}-[A-Z0-9]{6}$");

    private final AnalyticsService analyticsService;
    private final ComplaintService complaintService;

    @GetMapping("/")
    public String index(Model model) {
        model.addAttribute("stats", analyticsService.publicStats());
        return "index";
    }

    /** The "Track your complaint" box on the landing page submits here. */
    @GetMapping("/track")
    public String trackSearch(@RequestParam(required = false) String trackingId, RedirectAttributes ra) {
        String id = trackingId == null ? "" : trackingId.trim().toUpperCase(Locale.ROOT);
        if (!TRACKING_PATTERN.matcher(id).matches()) {
            ra.addFlashAttribute("trackError", "Enter a valid tracking ID, for example CMP-20261222-AB12CD");
            return "redirect:/";
        }
        return "redirect:/track/" + id;
    }

    @GetMapping("/track/{trackingId}")
    public String track(@PathVariable String trackingId, Model model) {
        String id = trackingId == null ? "" : trackingId.trim().toUpperCase(Locale.ROOT);
        Optional<Complaint> found = TRACKING_PATTERN.matcher(id).matches()
                ? complaintService.findByTrackingId(id)
                : Optional.empty();
        if (found.isEmpty()) {
            model.addAttribute("notFound", true);
            model.addAttribute("trackingId", id);
            return "track";
        }
        Complaint c = found.get();
        model.addAttribute("view", complaintService.publicView(c));
        model.addAttribute("timeline", complaintService.publicTimeline(c.getId()));
        return "track";
    }
}
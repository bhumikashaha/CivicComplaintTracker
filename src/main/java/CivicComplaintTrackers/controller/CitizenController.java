package CivicComplaintTrackers.controller;

import java.security.Principal;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import CivicComplaintTrackers.dto.AiDto.AiResult;
import CivicComplaintTrackers.dto.FormDto.ComplaintForm;
import CivicComplaintTrackers.dto.FormDto.PasswordForm;
import CivicComplaintTrackers.dto.FormDto.ProfileForm;
import CivicComplaintTrackers.dto.ReportDto.ComplaintFilter;
import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.exception.BusinessRuleException;
import CivicComplaintTrackers.service.AnalyticsService;
import CivicComplaintTrackers.service.ComplaintService;
import CivicComplaintTrackers.service.MasterDataService;
import CivicComplaintTrackers.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Citizen portal. The citizen is always taken from the login session. */
@Controller
@RequestMapping("/citizen")
@RequiredArgsConstructor
public class CitizenController {

    private final UserService userService;
    private final ComplaintService complaintService;
    private final AnalyticsService analyticsService;
    private final MasterDataService masterDataService;

    private User me(Principal principal) {
        return userService.findByUsername(principal.getName());
    }

    // ---------------------------------------------------------------- dashboard

    @GetMapping("/dashboard")
    public String dashboard(Principal principal, Model model) {
        User user = me(principal);
        model.addAttribute("active", "dashboard");
        model.addAttribute("stats", analyticsService.citizenTotals(user.getId()));
        model.addAttribute("recent", analyticsService.recentForCitizen(user.getId()));
        model.addAttribute("statusRows", analyticsService.statusRowsForCitizen(user.getId()));
        return "citizen/dashboard";
    }

    // ---------------------------------------------------------------- new complaint

    @GetMapping("/complaints/new")
    public String newComplaint(Model model) {
        model.addAttribute("complaintForm", new ComplaintForm());
        return prepareNewForm(model);
    }

    private String prepareNewForm(Model model) {
        model.addAttribute("active", "new");
        model.addAttribute("wards", masterDataService.listWards());
        model.addAttribute("categories", masterDataService.listCategories());
        return "citizen/complaint-new";
    }

    /** AJAX: "Analyze with AI". Returns JSON (category, priority, photo check, duplicates). */
    @PostMapping("/complaints/analyze")
    @ResponseBody
    public AiResult analyze(@RequestParam String description,
                            @RequestParam(required = false) Double latitude,
                            @RequestParam(required = false) Double longitude,
                            @RequestParam(value = "photo", required = false) MultipartFile photo) {
        return complaintService.analyze(description, photo, latitude, longitude);
    }

    @PostMapping("/complaints/new")
    public String submit(@Valid @ModelAttribute("complaintForm") ComplaintForm form, BindingResult result,
                         Principal principal, Model model, RedirectAttributes ra) {
        if (result.hasErrors()) {
            return prepareNewForm(model);
        }
        try {
            User citizen = me(principal);
            AiResult ai = complaintService.analyze(form.getDescription(), form.getPhoto(),
                    form.getLatitude(), form.getLongitude());
            if (!ai.getDuplicates().isEmpty() && !form.isSubmitAnyway()) {
                model.addAttribute("duplicates", ai.getDuplicates());
                model.addAttribute("duplicateWarning", true);
                model.addAttribute("errorMessage", "Similar complaints already exist nearby. Please review them. "
                        + "If yours is a different problem, choose Submit anyway (and select your photo again if you had one).");
                return prepareNewForm(model);
            }
            Complaint c = complaintService.create(citizen, form, ai);
            ra.addFlashAttribute("successMessage",
                    "Complaint submitted. Your tracking ID is " + c.getTrackingId());
            return "redirect:/citizen/complaints/" + c.getId();
        } catch (BusinessRuleException e) {
            model.addAttribute("errorMessage", e.getMessage());
            return prepareNewForm(model);
        }
    }

    // ---------------------------------------------------------------- my complaints

    @GetMapping("/complaints")
    public String list(@ModelAttribute("filter") ComplaintFilter filter,
                       @RequestParam(defaultValue = "0") int page,
                       Principal principal, Model model) {
        User user = me(principal);
        Page<Complaint> result = complaintService.search(filter, user.getId(), null, page);
        model.addAttribute("page", result);
        model.addAttribute("complaints", result.getContent());
        model.addAttribute("qs", ComplaintService.filterQuery(filter));
        model.addAttribute("categories", masterDataService.listCategories());
        model.addAttribute("statuses", ComplaintService.ALL_STATUSES);
        model.addAttribute("active", "complaints");
        return "citizen/complaints";
    }

    @GetMapping("/complaints/{id}")
    public String detail(@PathVariable Long id, Principal principal, Model model) {
        User user = me(principal);
        Complaint c = complaintService.getForCitizen(id, user.getId());
        model.addAttribute("complaint", c);
        model.addAttribute("timeline", complaintService.timeline(c.getId()));
        model.addAttribute("canClose", "RESOLVED".equals(c.getStatus()));
        model.addAttribute("canReopen", complaintService.canReopen(c));
        model.addAttribute("reopenDays", complaintService.getReopenDays());
        model.addAttribute("active", "complaints");
        return "citizen/complaint-detail";
    }

    @PostMapping("/complaints/{id}/close")
    public String close(@PathVariable Long id,
                        @RequestParam(required = false) Integer rating,
                        @RequestParam(required = false) String feedback,
                        Principal principal, RedirectAttributes ra) {
        try {
            complaintService.closeByCitizen(me(principal), id, rating, feedback);
            ra.addFlashAttribute("successMessage", "Thank you for your feedback. The complaint is now closed.");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/citizen/complaints/" + id;
    }

    @PostMapping("/complaints/{id}/reopen")
    public String reopen(@PathVariable Long id,
                         @RequestParam(required = false) String reason,
                         Principal principal, RedirectAttributes ra) {
        try {
            complaintService.reopen(me(principal), id, reason);
            ra.addFlashAttribute("successMessage", "The complaint has been reopened.");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/citizen/complaints/" + id;
    }

    // ---------------------------------------------------------------- track

    /** Own complaint -> full details. Someone else's -> the limited public page. */
    @GetMapping("/track")
    public String track(@RequestParam(required = false) String trackingId, Principal principal, Model model) {
        model.addAttribute("active", "track");
        if (trackingId == null || trackingId.isBlank()) {
            return "citizen/track";
        }
        String id = trackingId.trim().toUpperCase();
        Optional<Complaint> found = complaintService.findByTrackingId(id);
        if (found.isEmpty()) {
            model.addAttribute("trackingId", id);
            model.addAttribute("errorMessage", "No complaint found with this tracking ID");
            return "citizen/track";
        }
        Complaint c = found.get();
        if (c.getCitizen().getUsername().equals(principal.getName())) {
            return "redirect:/citizen/complaints/" + c.getId();
        }
        return "redirect:/track/" + c.getTrackingId();
    }

    // ---------------------------------------------------------------- profile

    @GetMapping("/profile")
    public String profile(Principal principal, Model model) {
        User user = me(principal);
        ProfileForm form = new ProfileForm();
        form.setFullName(user.getFullName());
        form.setPhone(user.getPhone());
        model.addAttribute("profileForm", form);
        model.addAttribute("passwordForm", new PasswordForm());
        model.addAttribute("active", "profile");
        return "citizen/profile";
    }

    @PostMapping("/profile")
    public String updateProfile(@Valid @ModelAttribute("profileForm") ProfileForm form, BindingResult result,
                                Principal principal, Model model, RedirectAttributes ra) {
        if (result.hasErrors()) {
            model.addAttribute("passwordForm", new PasswordForm());
            model.addAttribute("active", "profile");
            return "citizen/profile";
        }
        userService.updateProfile(me(principal).getId(), form);
        ra.addFlashAttribute("successMessage", "Profile updated");
        return "redirect:/citizen/profile";
    }

    @PostMapping("/profile/password")
    public String changePassword(@Valid @ModelAttribute("passwordForm") PasswordForm form, BindingResult result,
                                 Principal principal, Model model, RedirectAttributes ra) {
        User user = me(principal);
        if (result.hasErrors()) {
            ProfileForm profile = new ProfileForm();
            profile.setFullName(user.getFullName());
            profile.setPhone(user.getPhone());
            model.addAttribute("profileForm", profile);
            model.addAttribute("active", "profile");
            return "citizen/profile";
        }
        try {
            userService.changePassword(user.getId(), form);
            ra.addFlashAttribute("successMessage", "Password changed");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/citizen/profile";
    }
}
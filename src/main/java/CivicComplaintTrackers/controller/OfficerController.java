package CivicComplaintTrackers.controller;

import java.security.Principal;
import java.util.List;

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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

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

/** Officer portal. An officer only ever sees complaints assigned to him/her. */
@Controller
@RequestMapping("/officer")
@RequiredArgsConstructor
public class OfficerController {

    private final UserService userService;
    private final ComplaintService complaintService;
    private final AnalyticsService analyticsService;
    private final MasterDataService masterDataService;

    private User me(Principal principal) {
        return userService.findByUsername(principal.getName());
    }

    /** Count for the "Escalated to Me" badge in the sidebar (available as ${escalatedCount}). */
    @ModelAttribute("escalatedCount")
    public long escalatedCount(Principal principal) {
        return principal == null ? 0 : analyticsService.escalatedToOfficerCount(me(principal).getId());
    }

    // ---------------------------------------------------------------- dashboard

    @GetMapping("/dashboard")
    public String dashboard(Principal principal, Model model) {
        User user = me(principal);
        model.addAttribute("active", "dashboard");
        model.addAttribute("stats", analyticsService.officerTotals(user.getId()));
        model.addAttribute("slaList", analyticsService.officerSlaList(user.getId()));
        model.addAttribute("statusRows", analyticsService.statusRowsForOfficer(user.getId()));
        model.addAttribute("performance", analyticsService.performance(user));
        return "officer/dashboard";
    }

    // ---------------------------------------------------------------- complaints

    @GetMapping("/complaints")
    public String list(@ModelAttribute("filter") ComplaintFilter filter,
                       @RequestParam(defaultValue = "0") int page,
                       Principal principal, Model model) {
        User user = me(principal);
        Page<Complaint> result = complaintService.search(filter, null, user.getId(), page);
        model.addAttribute("page", result);
        model.addAttribute("complaints", result.getContent());
        model.addAttribute("qs", ComplaintService.filterQuery(filter));
        model.addAttribute("categories", masterDataService.listCategories());
        model.addAttribute("statuses", ComplaintService.ALL_STATUSES);
        model.addAttribute("priorities", ComplaintService.PRIORITIES);
        model.addAttribute("active", "complaints");
        return "officer/complaints";
    }

    @GetMapping("/escalated")
    public String escalated(@RequestParam(defaultValue = "0") int page, Principal principal, Model model) {
        User user = me(principal);
        Page<Complaint> result = complaintService.escalatedToOfficer(user.getId(), page);
        model.addAttribute("page", result);
        model.addAttribute("complaints", result.getContent());
        model.addAttribute("qs", "");
        model.addAttribute("active", "escalated");
        return "officer/escalated";
    }

    @GetMapping("/complaints/{id}")
    public String detail(@PathVariable Long id, Principal principal, Model model) {
        User user = me(principal);
        Complaint c = complaintService.getForOfficer(id, user.getId());
        model.addAttribute("complaint", c);
        model.addAttribute("timeline", complaintService.timeline(c.getId()));
        model.addAttribute("canStart", "ASSIGNED".equals(c.getStatus()) || "REOPENED".equals(c.getStatus()));
        model.addAttribute("canResolve", "IN_PROGRESS".equals(c.getStatus()));
        model.addAttribute("canMerge", c.isOpen());
        model.addAttribute("possibleDuplicates", complaintService.findPossibleDuplicates(c, user.getId()));
        model.addAttribute("mergedChildren", complaintService.mergedChildren(c.getId()));
        model.addAttribute("active", "complaints");
        return "officer/complaint-detail";
    }

    @PostMapping("/complaints/{id}/start")
    public String start(@PathVariable Long id, @RequestParam(required = false) String remarks,
                        Principal principal, RedirectAttributes ra) {
        try {
            complaintService.startWork(me(principal), id, remarks);
            ra.addFlashAttribute("successMessage", "Work started on the complaint");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/officer/complaints/" + id;
    }

    @PostMapping("/complaints/{id}/resolve")
    public String resolve(@PathVariable Long id,
                          @RequestParam(required = false) String remarks,
                          @RequestParam(value = "photo", required = false) MultipartFile photo,
                          Principal principal, RedirectAttributes ra) {
        try {
            complaintService.resolve(me(principal), id, remarks, photo);
            ra.addFlashAttribute("successMessage", "Complaint marked as resolved. The citizen has been notified.");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/officer/complaints/" + id;
    }

    @PostMapping("/complaints/{id}/merge")
    public String merge(@PathVariable Long id,
                        @RequestParam(required = false) List<Long> duplicateIds,
                        Principal principal, RedirectAttributes ra) {
        try {
            int merged = complaintService.merge(me(principal), id, duplicateIds);
            ra.addFlashAttribute("successMessage", merged + " duplicate complaint(s) merged");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/officer/complaints/" + id;
    }

    // ---------------------------------------------------------------- performance

    @GetMapping("/performance")
    public String performance(Principal principal, Model model) {
        User user = me(principal);
        model.addAttribute("performance", analyticsService.performance(user));
        model.addAttribute("statusRows", analyticsService.statusRowsForOfficer(user.getId()));
        model.addAttribute("active", "performance");
        return "officer/performance";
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
        return "officer/profile";
    }

    @PostMapping("/profile")
    public String updateProfile(@Valid @ModelAttribute("profileForm") ProfileForm form, BindingResult result,
                                Principal principal, Model model, RedirectAttributes ra) {
        if (result.hasErrors()) {
            model.addAttribute("passwordForm", new PasswordForm());
            model.addAttribute("active", "profile");
            return "officer/profile";
        }
        userService.updateProfile(me(principal).getId(), form);
        ra.addFlashAttribute("successMessage", "Profile updated");
        return "redirect:/officer/profile";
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
            return "officer/profile";
        }
        try {
            userService.changePassword(user.getId(), form);
            ra.addFlashAttribute("successMessage", "Password changed");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/officer/profile";
    }
}
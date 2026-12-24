package CivicComplaintTrackers.controller;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import CivicComplaintTrackers.dto.AiDto.WeeklySummary;
import CivicComplaintTrackers.dto.FormDto.OfficerForm;
import CivicComplaintTrackers.dto.ReportDto.ComplaintFilter;
import CivicComplaintTrackers.dto.ReportDto.HeatPoint;
import CivicComplaintTrackers.dto.ReportDto.OfficerPerformance;
import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.exception.BusinessRuleException;
import CivicComplaintTrackers.exception.ResourceNotFoundException;
import CivicComplaintTrackers.service.AiService;
import CivicComplaintTrackers.service.AnalyticsService;
import CivicComplaintTrackers.service.ComplaintService;
import CivicComplaintTrackers.service.MasterDataService;
import CivicComplaintTrackers.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Admin portal. */
@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final UserService userService;
    private final ComplaintService complaintService;
    private final AnalyticsService analyticsService;
    private final MasterDataService masterDataService;
    private final AiService aiService;

    private User me(Principal principal) {
        return userService.findByUsername(principal.getName());
    }

    /** Sidebar badge on "Complaints": unassigned + escalated to admin (available as ${pendingBadge}). */
    @ModelAttribute("pendingBadge")
    public long pendingBadge() {
        return analyticsService.adminBadge();
    }

    private List<String> adminStatuses() {
        List<String> list = new ArrayList<>(ComplaintService.ALL_STATUSES);
        list.add("UNASSIGNED");
        return list;
    }

    // ================================================================ dashboard

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        model.addAttribute("active", "dashboard");
        model.addAttribute("stats", analyticsService.adminTotals());
        model.addAttribute("statusRows", analyticsService.statusRows());
        model.addAttribute("categoryRows", analyticsService.categoryCounts());
        model.addAttribute("wardRows", analyticsService.wardCounts());
        model.addAttribute("monthlyRows", analyticsService.monthlyTrend(6));
        return "admin/dashboard";
    }

    // ================================================================ complaints

    @GetMapping("/complaints")
    public String complaints(@ModelAttribute("filter") ComplaintFilter filter,
                             @RequestParam(defaultValue = "0") int page, Model model) {
        Page<Complaint> result = complaintService.search(filter, null, null, page);
        model.addAttribute("page", result);
        model.addAttribute("complaints", result.getContent());
        model.addAttribute("qs", ComplaintService.filterQuery(filter));
        model.addAttribute("categories", masterDataService.listCategories());
        model.addAttribute("departments", masterDataService.listDepartments());
        model.addAttribute("wards", masterDataService.listWards());
        model.addAttribute("statuses", adminStatuses());
        model.addAttribute("priorities", ComplaintService.PRIORITIES);
        model.addAttribute("active", "complaints");
        return "admin/complaints";
    }

    @GetMapping("/complaints/{id}")
    public String complaintDetail(@PathVariable Long id, Model model) {
        Complaint c = complaintService.getForAdmin(id);
        model.addAttribute("complaint", c);
        model.addAttribute("timeline", complaintService.timeline(c.getId()));
        model.addAttribute("officers", userService.listOfficers().stream()
                .filter(o -> "ACTIVE".equals(o.getAccountStatus())).toList());
        model.addAttribute("categories", masterDataService.listCategories());
        model.addAttribute("priorities", ComplaintService.PRIORITIES);
        model.addAttribute("possibleDuplicates", complaintService.findPossibleDuplicates(c, null));
        model.addAttribute("mergedChildren", complaintService.mergedChildren(c.getId()));
        model.addAttribute("canAct", c.isOpen());
        model.addAttribute("canClose", c.isOpen() || "RESOLVED".equals(c.getStatus()));
        model.addAttribute("active", "complaints");
        return "admin/complaint-detail";
    }

    private String complaintAction(Long id, RedirectAttributes ra, Runnable action, String successMessage) {
        try {
            action.run();
            ra.addFlashAttribute("successMessage", successMessage);
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/complaints/" + id;
    }

    @PostMapping("/complaints/{id}/assign")
    public String assign(@PathVariable Long id, @RequestParam(required = false) Long officerId,
                         Principal principal, RedirectAttributes ra) {
        return complaintAction(id, ra, () -> complaintService.assign(me(principal), id, officerId),
                "Complaint assigned");
    }

    @PostMapping("/complaints/{id}/update")
    public String update(@PathVariable Long id, @RequestParam(required = false) Long categoryId,
                         @RequestParam(required = false) String priority,
                         Principal principal, RedirectAttributes ra) {
        return complaintAction(id, ra, () -> complaintService.updateDetails(me(principal), id, categoryId, priority),
                "Complaint details updated");
    }

    @PostMapping("/complaints/{id}/reject")
    public String reject(@PathVariable Long id, @RequestParam(required = false) String reason,
                         Principal principal, RedirectAttributes ra) {
        return complaintAction(id, ra, () -> complaintService.reject(me(principal), id, reason),
                "Complaint rejected");
    }

    @PostMapping("/complaints/{id}/close")
    public String close(@PathVariable Long id, @RequestParam(required = false) String remarks,
                        Principal principal, RedirectAttributes ra) {
        return complaintAction(id, ra, () -> complaintService.forceClose(me(principal), id, remarks),
                "Complaint closed");
    }

    @PostMapping("/complaints/{id}/merge")
    public String merge(@PathVariable Long id, @RequestParam(required = false) List<Long> duplicateIds,
                        Principal principal, RedirectAttributes ra) {
        try {
            int merged = complaintService.merge(me(principal), id, duplicateIds);
            ra.addFlashAttribute("successMessage", merged + " duplicate complaint(s) merged");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/complaints/" + id;
    }

    // ================================================================ officers

    @GetMapping("/officers")
    public String officers(Model model) {
        List<OfficerPerformance> leaderboard = analyticsService.leaderboard();
        Map<Long, OfficerPerformance> scores = new HashMap<>();
        for (OfficerPerformance p : leaderboard) {
            scores.put(p.getOfficerId(), p);
        }
        model.addAttribute("officers", userService.listOfficers());
        model.addAttribute("scores", scores);
        model.addAttribute("leaderboard", leaderboard);
        model.addAttribute("active", "officers");
        return "admin/officers";
    }

    private String officerFormPage(Model model, boolean editing, Long officerId) {
        model.addAttribute("editing", editing);
        model.addAttribute("officerId", officerId);
        model.addAttribute("departments", masterDataService.listDepartments());
        model.addAttribute("wards", masterDataService.listWards());
        model.addAttribute("active", "officers");
        return "admin/officer-form";
    }

    @GetMapping("/officers/new")
    public String newOfficer(Model model) {
        OfficerForm form = new OfficerForm();
        form.setOfficerLevel("JUNIOR");
        model.addAttribute("officerForm", form);
        return officerFormPage(model, false, null);
    }

    @PostMapping("/officers/new")
    public String createOfficer(@Valid @ModelAttribute("officerForm") OfficerForm form, BindingResult result,
                                Model model, RedirectAttributes ra) {
        if (result.hasErrors()) {
            return officerFormPage(model, false, null);
        }
        try {
            User officer = userService.createOfficer(form);
            ra.addFlashAttribute("successMessage", "Officer " + officer.getFullName() + " created");
            return "redirect:/admin/officers";
        } catch (BusinessRuleException e) {
            model.addAttribute("errorMessage", e.getMessage());
            return officerFormPage(model, false, null);
        }
    }

    @GetMapping("/officers/{id}/edit")
    public String editOfficer(@PathVariable Long id, Model model) {
        User o = userService.getOfficer(id);
        OfficerForm form = new OfficerForm();
        form.setFullName(o.getFullName());
        form.setEmail(o.getEmail());
        form.setUsername(o.getUsername());
        form.setPhone(o.getPhone());
        form.setOfficerLevel(o.getOfficerLevel());
        form.setDepartmentId(o.getDepartment() != null ? o.getDepartment().getId() : null);
        form.setWardId(o.getWard() != null ? o.getWard().getId() : null);
        model.addAttribute("officerForm", form);
        return officerFormPage(model, true, id);
    }

    @PostMapping("/officers/{id}/edit")
    public String updateOfficer(@PathVariable Long id, @Valid @ModelAttribute("officerForm") OfficerForm form,
                                BindingResult result, Model model, RedirectAttributes ra) {
        if (result.hasErrors()) {
            return officerFormPage(model, true, id);
        }
        try {
            userService.updateOfficer(id, form);
            ra.addFlashAttribute("successMessage", "Officer updated");
            return "redirect:/admin/officers";
        } catch (BusinessRuleException e) {
            model.addAttribute("errorMessage", e.getMessage());
            return officerFormPage(model, true, id);
        }
    }

    @PostMapping("/officers/{id}/enable")
    public String enableOfficer(@PathVariable Long id, RedirectAttributes ra) {
        userService.setOfficerEnabled(id, true);
        ra.addFlashAttribute("successMessage", "Officer enabled");
        return "redirect:/admin/officers";
    }

    @PostMapping("/officers/{id}/disable")
    public String disableOfficer(@PathVariable Long id, RedirectAttributes ra) {
        userService.setOfficerEnabled(id, false);
        ra.addFlashAttribute("successMessage", "Officer disabled");
        return "redirect:/admin/officers";
    }

    // ================================================================ departments

    @GetMapping("/departments")
    public String departments(Model model) {
        model.addAttribute("departments", masterDataService.listDepartments());
        model.addAttribute("active", "departments");
        return "admin/departments";
    }

    @PostMapping("/departments/save")
    public String saveDepartment(@RequestParam(required = false) Long id, @RequestParam String name,
                                 @RequestParam(required = false) String description, RedirectAttributes ra) {
        try {
            masterDataService.saveDepartment(id, name, description);
            ra.addFlashAttribute("successMessage", id == null ? "Department added" : "Department updated");
        } catch (BusinessRuleException | ResourceNotFoundException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/departments";
    }

    @PostMapping("/departments/{id}/delete")
    public String deleteDepartment(@PathVariable Long id, RedirectAttributes ra) {
        try {
            masterDataService.deleteDepartment(id);
            ra.addFlashAttribute("successMessage", "Department deleted");
        } catch (BusinessRuleException | ResourceNotFoundException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/departments";
    }

    // ================================================================ wards

    @GetMapping("/wards")
    public String wards(Model model) {
        model.addAttribute("wards", masterDataService.listWards());
        model.addAttribute("active", "wards");
        return "admin/wards";
    }

    @PostMapping("/wards/save")
    public String saveWard(@RequestParam(required = false) Long id, @RequestParam String name,
                           @RequestParam(required = false) String area,
                           @RequestParam(required = false) Double centerLat,
                           @RequestParam(required = false) Double centerLng, RedirectAttributes ra) {
        try {
            masterDataService.saveWard(id, name, area, centerLat, centerLng);
            ra.addFlashAttribute("successMessage", id == null ? "Ward added" : "Ward updated");
        } catch (BusinessRuleException | ResourceNotFoundException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/wards";
    }

    @PostMapping("/wards/{id}/delete")
    public String deleteWard(@PathVariable Long id, RedirectAttributes ra) {
        try {
            masterDataService.deleteWard(id);
            ra.addFlashAttribute("successMessage", "Ward deleted");
        } catch (BusinessRuleException | ResourceNotFoundException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/wards";
    }

    // ================================================================ categories

    @GetMapping("/categories")
    public String categories(Model model) {
        model.addAttribute("categories", masterDataService.listCategories());
        model.addAttribute("departments", masterDataService.listDepartments());
        model.addAttribute("active", "categories");
        return "admin/categories";
    }

    @PostMapping("/categories/save")
    public String saveCategory(@RequestParam(required = false) Long id, @RequestParam String name,
                               @RequestParam(required = false) String description,
                               @RequestParam(required = false) Long departmentId, RedirectAttributes ra) {
        try {
            masterDataService.saveCategory(id, name, description, departmentId);
            ra.addFlashAttribute("successMessage", id == null ? "Category added" : "Category updated");
        } catch (BusinessRuleException | ResourceNotFoundException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/categories";
    }

    @PostMapping("/categories/{id}/delete")
    public String deleteCategory(@PathVariable Long id, RedirectAttributes ra) {
        try {
            masterDataService.deleteCategory(id);
            ra.addFlashAttribute("successMessage", "Category deleted");
        } catch (BusinessRuleException | ResourceNotFoundException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/categories";
    }

    // ================================================================ heatmap

    @GetMapping("/heatmap")
    public String heatmap(Model model) {
        model.addAttribute("categories", masterDataService.listCategories());
        model.addAttribute("statuses", ComplaintService.ALL_STATUSES);
        model.addAttribute("wardRows", analyticsService.wardCounts());
        model.addAttribute("active", "heatmap");
        return "admin/heatmap";
    }

    /** JSON for the Leaflet heat layer (accepts the same filter parameters as the complaint list). */
    @GetMapping("/heatmap/data")
    @ResponseBody
    public List<HeatPoint> heatmapData(@ModelAttribute ComplaintFilter filter) {
        return analyticsService.heatPoints(filter);
    }

    // ================================================================ SLA settings

    @GetMapping("/sla")
    public String sla(Model model) {
        model.addAttribute("slaSettings", masterDataService.listSla());
        model.addAttribute("active", "sla");
        return "admin/sla";
    }

    @PostMapping("/sla")
    public String saveSla(@RequestParam(required = false) Integer urgent,
                          @RequestParam(required = false) Integer high,
                          @RequestParam(required = false) Integer medium,
                          @RequestParam(required = false) Integer low, RedirectAttributes ra) {
        Map<String, Integer> hours = new HashMap<>();
        hours.put("Urgent", urgent);
        hours.put("High", high);
        hours.put("Medium", medium);
        hours.put("Low", low);
        try {
            masterDataService.updateSla(hours);
            ra.addFlashAttribute("successMessage", "SLA settings saved. New values apply to new complaints.");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin/sla";
    }

    // ================================================================ AI weekly summary

    @GetMapping("/summary")
    public String summary(Model model) {
        model.addAttribute("summary", analyticsService.lastSummary());
        model.addAttribute("aiConfigured", aiService.isConfigured());
        model.addAttribute("active", "summary");
        return "admin/summary";
    }

    @PostMapping("/summary/generate")
    public String generateSummary(RedirectAttributes ra) {
        WeeklySummary summary = analyticsService.generateWeeklySummary();
        if (summary.isAiUsed()) {
            ra.addFlashAttribute("successMessage", "Weekly summary generated");
        } else {
            ra.addFlashAttribute("errorMessage", summary.getNotice());
        }
        return "redirect:/admin/summary";
    }

    // ================================================================ reports

    @GetMapping("/reports")
    public String reports(@ModelAttribute("filter") ComplaintFilter filter, Model model) {
        List<OfficerPerformance> leaderboard = analyticsService.leaderboard();
        model.addAttribute("categoryRows", analyticsService.categoryCounts());
        model.addAttribute("wardRows", analyticsService.wardCounts());
        model.addAttribute("departmentRows", analyticsService.departmentCounts());
        model.addAttribute("priorityRows", analyticsService.priorityCounts());
        model.addAttribute("monthlyRows", analyticsService.monthlyTrend(12));
        model.addAttribute("resolutionStats", analyticsService.resolutionStats());
        model.addAttribute("leaderboard", leaderboard);
        model.addAttribute("categories", masterDataService.listCategories());
        model.addAttribute("departments", masterDataService.listDepartments());
        model.addAttribute("wards", masterDataService.listWards());
        model.addAttribute("statuses", adminStatuses());
        model.addAttribute("priorities", ComplaintService.PRIORITIES);
        model.addAttribute("qs", ComplaintService.filterQuery(filter));
        model.addAttribute("active", "reports");
        return "admin/reports";
    }

    /** CSV of the filtered complaint list (same filter parameters as the complaint list). */
    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> export(@ModelAttribute("filter") ComplaintFilter filter) {
        byte[] csv = complaintService.exportCsv(filter);
        String fileName = "complaints-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv);
    }
}
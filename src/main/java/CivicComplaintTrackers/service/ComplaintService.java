package CivicComplaintTrackers.service;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import CivicComplaintTrackers.dto.AiDto.AiResult;
import CivicComplaintTrackers.dto.FormDto.ComplaintForm;
import CivicComplaintTrackers.dto.ReportDto.ComplaintFilter;
import CivicComplaintTrackers.entity.Category;
import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.entity.ComplaintTimeline;
import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.entity.Ward;
import CivicComplaintTrackers.exception.BusinessRuleException;
import CivicComplaintTrackers.exception.ResourceNotFoundException;
import CivicComplaintTrackers.repository.CategoryRepository;
import CivicComplaintTrackers.repository.ComplaintRepository;
import CivicComplaintTrackers.repository.ComplaintTimelineRepository;
import CivicComplaintTrackers.repository.UserRepository;
import CivicComplaintTrackers.repository.WardRepository;
import jakarta.persistence.criteria.Predicate;

/**
 * Everything about complaints: submit, assign, status flow, merge, search, CSV, file upload.
 * Ownership is checked here (citizen: own, officer: assigned, admin: all).
 */
@Service
public class ComplaintService {

    public static final List<String> OPEN_STATUSES = List.of("SUBMITTED", "ASSIGNED", "IN_PROGRESS", "REOPENED");
    public static final List<String> ALL_STATUSES = List.of("SUBMITTED", "ASSIGNED", "IN_PROGRESS", "RESOLVED",
            "CLOSED", "REJECTED", "REOPENED", "MERGED");
    public static final List<String> PRIORITIES = List.of("Urgent", "High", "Medium", "Low");

    private static final List<String> CLOSABLE_STATUSES = List.of("SUBMITTED", "ASSIGNED", "IN_PROGRESS",
            "REOPENED", "RESOLVED");
    private static final int PAGE_SIZE = 10;
    private static final long MAX_PHOTO_BYTES = 2L * 1024 * 1024;
    private static final double DUPLICATE_RADIUS_METERS = 200;
    private static final String TRACKING_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final DateTimeFormatter CSV_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ComplaintRepository complaintRepository;
    private final ComplaintTimelineRepository timelineRepository;
    private final CategoryRepository categoryRepository;
    private final WardRepository wardRepository;
    private final UserRepository userRepository;
    private final AiService aiService;
    private final UserService userService;
    private final MasterDataService masterDataService;
    private final EmailService emailService;
    private final Path uploadRoot;
    private final int reopenDays;
    private final SecureRandom random = new SecureRandom();

    public ComplaintService(ComplaintRepository complaintRepository,
                            ComplaintTimelineRepository timelineRepository,
                            CategoryRepository categoryRepository,
                            WardRepository wardRepository,
                            UserRepository userRepository,
                            AiService aiService,
                            UserService userService,
                            MasterDataService masterDataService,
                            EmailService emailService,
                            @Value("${app.upload-dir:uploads}") String uploadDir,
                            @Value("${app.sla.reopen-days:7}") int reopenDays) {
        this.complaintRepository = complaintRepository;
        this.timelineRepository = timelineRepository;
        this.categoryRepository = categoryRepository;
        this.wardRepository = wardRepository;
        this.userRepository = userRepository;
        this.aiService = aiService;
        this.userService = userService;
        this.masterDataService = masterDataService;
        this.emailService = emailService;
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.reopenDays = reopenDays;
    }

    public int getReopenDays() {
        return reopenDays;
    }

    // =====================================================================
    // AI analysis and submission (citizen)
    // =====================================================================

    /** Runs the AI (or keyword fallback) analysis. Used by the "Analyze with AI" button and again on submit. */
    public AiResult analyze(String description, MultipartFile photo, Double lat, Double lng) {
        String text = description == null ? "" : description.trim();
        if (text.length() < 15) {
            throw new BusinessRuleException("Please describe the problem in at least 15 characters");
        }
        if (text.length() > 2000) {
            throw new BusinessRuleException("Description can have at most 2000 characters");
        }
        byte[] bytes = null;
        String mime = null;
        if (hasFile(photo)) {
            bytes = readImage(photo);
            mime = detectMime(bytes);
        }
        boolean coords = validCoords(lat, lng);
        return aiService.analyze(text, bytes, mime, coords ? lat : null, coords ? lng : null);
    }

    /** Saves a new complaint. The AI result is always computed on the server, never taken from the browser. */
    @Transactional
    public Complaint create(User citizen, ComplaintForm form, AiResult ai) {
        Ward ward = wardRepository.findById(form.getWardId())
                .orElseThrow(() -> new BusinessRuleException("Selected ward does not exist"));
        Long categoryId = form.getCategoryId() != null ? form.getCategoryId() : ai.getCategoryId();
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new BusinessRuleException("Selected category does not exist"));
        String priority = PRIORITIES.contains(ai.getPriority()) ? ai.getPriority() : "Medium";
        String description = form.getDescription().trim();

        String photoPath = null;
        boolean hasPhoto = hasFile(form.getPhoto());
        if (hasPhoto) {
            byte[] bytes = readImage(form.getPhoto());
            photoPath = store(bytes, detectMime(bytes), "complaints");
        }

        Double lat = form.getLatitude();
        Double lng = form.getLongitude();
        if (!validCoords(lat, lng)) {
            lat = ward.getCenterLat();
            lng = ward.getCenterLng();
        }

        LocalDateTime now = LocalDateTime.now();
        Complaint c = new Complaint();
        c.setTrackingId(generateTrackingId(now));
        c.setCitizen(citizen);
        c.setDescription(description);
        String title = hasText(ai.getShortTitle()) ? ai.getShortTitle() : shorten(description, 80);
        c.setTitle(limit(title, 150));
        c.setCategory(category);
        c.setDepartment(category.getDepartment());
        c.setWard(ward);
        c.setAddress(hasText(form.getAddress()) ? form.getAddress().trim() : ward.getArea());
        c.setLatitude(lat);
        c.setLongitude(lng);
        c.setPriority(priority);
        c.setPriorityReason(limit(ai.getPriorityReason(), 500));
        c.setStatus("SUBMITTED");
        c.setSlaDeadline(now.plusHours(masterDataService.getSlaHours(priority)));
        c.setAiUsed(ai.isAiUsed());
        c.setPhotoPath(photoPath);
        if (hasPhoto) {
            c.setAiPhotoLabel(limit(ai.getPhotoIssueLabel(), 100));
            c.setAiPhotoNote(limit(ai.getPhotoNote(), 500));
        }
        if (form.isSubmitAnyway() && ai.getDuplicates() != null && !ai.getDuplicates().isEmpty()) {
            c.setPossibleDuplicateIds(String.join(",",
                    ai.getDuplicates().stream().map(d -> String.valueOf(d.getId())).toList()));
        }
        Complaint saved = complaintRepository.save(c);

        addTimeline(saved, "CREATED", "SUBMITTED", "Complaint submitted by citizen", citizen);

        StringBuilder note = new StringBuilder(ai.isAiUsed() ? "AI" : "Keyword analysis")
                .append(" suggested category ").append(category.getName())
                .append(", priority ").append(priority);
        if (hasText(ai.getPriorityReason())) {
            note.append(" (").append(ai.getPriorityReason()).append(")");
        }
        if (form.getCategoryId() != null && !form.getCategoryId().equals(ai.getCategoryId())) {
            note.append(". Citizen changed the category to ").append(category.getName());
        }
        if (hasText(ai.getPhotoNote())) {
            note.append(". ").append(ai.getPhotoNote());
        }
        if (saved.getPossibleDuplicateIds() != null) {
            note.append(". Citizen submitted anyway; possible duplicate complaint ids: ")
                    .append(saved.getPossibleDuplicateIds());
        }
        addTimeline(saved, "AI_ANALYSIS", "SUBMITTED", note.toString(), "System", "SYSTEM");

        autoAssign(saved);
        emailService.complaintSubmitted(saved);
        return saved;
    }

    private void autoAssign(Complaint c) {
        Long wardId = c.getWard() != null ? c.getWard().getId() : null;
        Optional<User> officer = userService.pickOfficer(c.getDepartment().getId(), wardId, false, null);
        if (officer.isEmpty()) {
            return; // stays SUBMITTED, shown as "Unassigned" to the admin
        }
        User o = officer.get();
        c.setAssignedOfficer(o);
        c.setAssignedAt(LocalDateTime.now());
        c.setStatus("ASSIGNED");
        complaintRepository.save(c);
        addTimeline(c, "ASSIGNED", "ASSIGNED",
                "Auto-assigned to " + o.getFullName() + " (" + c.getDepartment().getName() + ")", "System", "SYSTEM");
        emailService.complaintAssigned(c, o);
    }

    // =====================================================================
    // Lookups (ownership is enforced here)
    // =====================================================================

    public Complaint getForCitizen(Long id, Long citizenId) {
        return complaintRepository.findByIdAndCitizenId(id, citizenId)
                .orElseThrow(() -> new ResourceNotFoundException("Complaint not found"));
    }

    public Complaint getForOfficer(Long id, Long officerId) {
        return complaintRepository.findByIdAndAssignedOfficerId(id, officerId)
                .orElseThrow(() -> new ResourceNotFoundException("Complaint not found"));
    }

    public Complaint getForAdmin(Long id) {
        return complaintRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Complaint not found"));
    }

    public Optional<Complaint> findByTrackingId(String trackingId) {
        return complaintRepository.findByTrackingId(trackingId);
    }

    public List<ComplaintTimeline> timeline(Long complaintId) {
        return timelineRepository.findByComplaintIdOrderByCreatedAtAsc(complaintId);
    }

    public List<Complaint> mergedChildren(Long complaintId) {
        return complaintRepository.findByMergedIntoId(complaintId);
    }

    public boolean canReopen(Complaint c) {
        return "RESOLVED".equals(c.getStatus()) && c.getResolvedAt() != null
                && c.getResolvedAt().plusDays(reopenDays).isAfter(LocalDateTime.now());
    }

    /** Page of complaints. Pass citizenId or officerId to restrict (never taken from request parameters). */
    public Page<Complaint> search(ComplaintFilter filter, Long citizenId, Long officerId, int page) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt"));
        return complaintRepository.findAll(buildSpec(filter, citizenId, officerId), pageable);
    }

    public List<Complaint> searchAll(ComplaintFilter filter, Long citizenId, Long officerId) {
        return complaintRepository.findAll(buildSpec(filter, citizenId, officerId),
                Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    public Page<Complaint> escalatedToOfficer(Long officerId, int page) {
        return complaintRepository.findByAssignedOfficerIdAndEscalationLevelGreaterThanAndStatusIn(
                officerId, 0, OPEN_STATUSES,
                PageRequest.of(Math.max(page, 0), PAGE_SIZE, Sort.by(Sort.Direction.ASC, "slaDeadline")));
    }

    private Specification<Complaint> buildSpec(ComplaintFilter f, Long citizenId, Long officerId) {
        ComplaintFilter filter = f == null ? new ComplaintFilter() : f;
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (citizenId != null) {
                p.add(cb.equal(root.get("citizen").get("id"), citizenId));
            }
            if (officerId != null) {
                p.add(cb.equal(root.get("assignedOfficer").get("id"), officerId));
            }
            if (hasText(filter.getStatus())) {
                if ("UNASSIGNED".equals(filter.getStatus())) {
                    p.add(cb.isNull(root.get("assignedOfficer")));
                    p.add(cb.equal(root.get("status"), "SUBMITTED"));
                } else {
                    p.add(cb.equal(root.get("status"), filter.getStatus()));
                }
            }
            if (hasText(filter.getPriority())) {
                p.add(cb.equal(root.get("priority"), filter.getPriority()));
            }
            if (filter.getCategoryId() != null) {
                p.add(cb.equal(root.get("category").get("id"), filter.getCategoryId()));
            }
            if (filter.getDepartmentId() != null) {
                p.add(cb.equal(root.get("department").get("id"), filter.getDepartmentId()));
            }
            if (filter.getWardId() != null) {
                p.add(cb.equal(root.get("ward").get("id"), filter.getWardId()));
            }
            if (filter.getFrom() != null) {
                p.add(cb.greaterThanOrEqualTo(root.<LocalDateTime>get("createdAt"), filter.getFrom().atStartOfDay()));
            }
            if (filter.getTo() != null) {
                p.add(cb.lessThan(root.<LocalDateTime>get("createdAt"), filter.getTo().plusDays(1).atStartOfDay()));
            }
            if (Boolean.TRUE.equals(filter.getOverdue())) {
                p.add(cb.lessThan(root.<LocalDateTime>get("slaDeadline"), LocalDateTime.now()));
                p.add(root.get("status").in(OPEN_STATUSES));
            }
            if (Boolean.TRUE.equals(filter.getEscalated())) {
                p.add(cb.greaterThan(root.<Integer>get("escalationLevel"), 0));
            }
            if (hasText(filter.getKeyword())) {
                String like = "%" + escapeLike(filter.getKeyword().trim().toLowerCase(Locale.ROOT)) + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.<String>get("trackingId")), like, '\\'),
                        cb.like(cb.lower(root.<String>get("title")), like, '\\'),
                        cb.like(cb.lower(root.<String>get("description")), like, '\\'),
                        cb.like(cb.lower(root.<String>get("address")), like, '\\')));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    /** Query string (each parameter starts with '&') used by pagination and CSV links. */
    public static String filterQuery(ComplaintFilter f) {
        StringBuilder sb = new StringBuilder();
        if (f == null) {
            return "";
        }
        appendParam(sb, "status", f.getStatus());
        appendParam(sb, "priority", f.getPriority());
        appendParam(sb, "keyword", f.getKeyword());
        appendParam(sb, "categoryId", f.getCategoryId());
        appendParam(sb, "departmentId", f.getDepartmentId());
        appendParam(sb, "wardId", f.getWardId());
        appendParam(sb, "from", f.getFrom());
        appendParam(sb, "to", f.getTo());
        appendParam(sb, "overdue", Boolean.TRUE.equals(f.getOverdue()) ? "true" : null);
        appendParam(sb, "escalated", Boolean.TRUE.equals(f.getEscalated()) ? "true" : null);
        return sb.toString();
    }

    private static void appendParam(StringBuilder sb, String key, Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return;
        }
        sb.append('&').append(key).append('=')
                .append(URLEncoder.encode(String.valueOf(value), StandardCharsets.UTF_8));
    }

    // =====================================================================
    // Officer actions
    // =====================================================================

    @Transactional
    public void startWork(User officer, Long id, String remarks) {
        Complaint c = getForOfficer(id, officer.getId());
        requireStatus(c, "start work on", "ASSIGNED", "REOPENED");
        c.setStatus("IN_PROGRESS");
        complaintRepository.save(c);
        addTimeline(c, "STATUS_CHANGE", "IN_PROGRESS", hasText(remarks) ? remarks.trim() : "Work started", officer);
        emailService.statusUpdate(c, "Work has started on your complaint.");
    }

    @Transactional
    public void resolve(User officer, Long id, String remarks, MultipartFile photo) {
        Complaint c = getForOfficer(id, officer.getId());
        requireStatus(c, "resolve", "IN_PROGRESS");
        String r = remarks == null ? "" : remarks.trim();
        if (r.length() < 5) {
            throw new BusinessRuleException("Resolution remarks are required (at least 5 characters)");
        }
        if (r.length() > 2000) {
            throw new BusinessRuleException("Remarks can have at most 2000 characters");
        }
        if (!hasFile(photo)) {
            throw new BusinessRuleException("A resolution photo is required");
        }
        byte[] bytes = readImage(photo);
        String path = store(bytes, detectMime(bytes), "resolutions");

        c.setResolutionPhotoPath(path);
        c.setResolutionRemarks(r);
        c.setStatus("RESOLVED");
        c.setResolvedAt(LocalDateTime.now());
        complaintRepository.save(c);
        addTimeline(c, "STATUS_CHANGE", "RESOLVED", "Resolved: " + r, officer);
        emailService.statusUpdate(c, "Your complaint has been marked as resolved. Please log in to confirm and rate "
                + "the work. If the problem still exists you can reopen it within " + reopenDays + " days.");
    }

    // =====================================================================
    // Citizen actions
    // =====================================================================

    @Transactional
    public void closeByCitizen(User citizen, Long id, Integer rating, String feedback) {
        Complaint c = getForCitizen(id, citizen.getId());
        requireStatus(c, "close", "RESOLVED");
        if (rating == null || rating < 1 || rating > 5) {
            throw new BusinessRuleException("Please give a rating from 1 to 5");
        }
        if (feedback != null && feedback.trim().length() > 1000) {
            throw new BusinessRuleException("Feedback can have at most 1000 characters");
        }
        c.setRating(rating);
        c.setFeedback(hasText(feedback) ? feedback.trim() : null);
        c.setStatus("CLOSED");
        c.setClosedAt(LocalDateTime.now());
        complaintRepository.save(c);
        addTimeline(c, "CLOSED", "CLOSED", "Closed by citizen with rating " + rating + "/5", citizen);
        emailService.statusUpdate(c, "Thank you for your feedback. Your complaint is now closed.");
    }

    @Transactional
    public void reopen(User citizen, Long id, String reason) {
        Complaint c = getForCitizen(id, citizen.getId());
        requireStatus(c, "reopen", "RESOLVED");
        if (!canReopen(c)) {
            throw new BusinessRuleException("A complaint can be reopened only within " + reopenDays
                    + " days of its resolution");
        }
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 5) {
            throw new BusinessRuleException("Please tell us why you are reopening (at least 5 characters)");
        }
        if (r.length() > 500) {
            throw new BusinessRuleException("Reason can have at most 500 characters");
        }
        LocalDateTime now = LocalDateTime.now();
        c.setStatus("REOPENED");
        c.setReopenCount(c.getReopenCount() + 1);
        c.setEscalationLevel(0);
        c.setEscalatedToAdmin(false);
        c.setRating(null);
        c.setFeedback(null);
        c.setSlaDeadline(now.plusHours(masterDataService.getSlaHours(c.getPriority())));
        complaintRepository.save(c);
        addTimeline(c, "REOPENED", "REOPENED", "Citizen reopened the complaint: " + r, citizen);
        emailService.statusUpdate(c, "Your complaint has been reopened and the officer will look at it again.");
    }

    // =====================================================================
    // Admin actions
    // =====================================================================

    @Transactional
    public void assign(User admin, Long id, Long officerId) {
        Complaint c = getForAdmin(id);
        requireStatus(c, "assign", OPEN_STATUSES);
        if (officerId == null) {
            throw new BusinessRuleException("Please select an officer");
        }
        User officer = userRepository.findByIdAndRole(officerId, "OFFICER")
                .orElseThrow(() -> new BusinessRuleException("Selected officer does not exist"));
        if (!"ACTIVE".equals(officer.getAccountStatus())) {
            throw new BusinessRuleException("This officer account is disabled");
        }
        User previous = c.getAssignedOfficer();
        if (previous != null && previous.getId().equals(officer.getId())) {
            throw new BusinessRuleException("The complaint is already assigned to this officer");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean needsNewDeadline = c.isEscalatedToAdmin() || c.isOverdue();
        c.setAssignedOfficer(officer);
        c.setAssignedAt(now);
        if ("SUBMITTED".equals(c.getStatus())) {
            c.setStatus("ASSIGNED");
        }
        c.setEscalatedToAdmin(false);
        if (needsNewDeadline) {
            c.setSlaDeadline(now.plusHours(masterDataService.getSlaHours(c.getPriority())));
        }
        complaintRepository.save(c);
        String text = previous == null
                ? "Assigned to " + officer.getFullName() + " by admin"
                : "Reassigned from " + previous.getFullName() + " to " + officer.getFullName() + " by admin";
        addTimeline(c, "ASSIGNED", c.getStatus(), text, admin);
        emailService.complaintAssigned(c, officer);
    }

    /** Admin overrides the AI: category (and therefore department) and/or priority. */
    @Transactional
    public void updateDetails(User admin, Long id, Long categoryId, String priority) {
        Complaint c = getForAdmin(id);
        requireStatus(c, "edit", OPEN_STATUSES);
        LocalDateTime now = LocalDateTime.now();
        List<String> changes = new ArrayList<>();
        boolean departmentChanged = false;

        if (categoryId != null && !categoryId.equals(c.getCategory().getId())) {
            Category category = categoryRepository.findById(categoryId)
                    .orElseThrow(() -> new BusinessRuleException("Selected category does not exist"));
            changes.add("Category: " + c.getCategory().getName() + " -> " + category.getName());
            if (!category.getDepartment().getId().equals(c.getDepartment().getId())) {
                changes.add("Department: " + c.getDepartment().getName() + " -> " + category.getDepartment().getName());
                departmentChanged = true;
            }
            c.setCategory(category);
            c.setDepartment(category.getDepartment());
        }
        if (hasText(priority) && !priority.equals(c.getPriority())) {
            if (!PRIORITIES.contains(priority)) {
                throw new BusinessRuleException("Invalid priority");
            }
            changes.add("Priority: " + c.getPriority() + " -> " + priority);
            c.setPriority(priority);
            c.setPriorityReason("Changed by admin");
            c.setSlaDeadline(now.plusHours(masterDataService.getSlaHours(priority)));
        }
        if (changes.isEmpty()) {
            throw new BusinessRuleException("Nothing was changed");
        }
        complaintRepository.save(c);
        addTimeline(c, "EDITED", c.getStatus(), "Admin changed " + String.join("; ", changes), admin);

        if (departmentChanged) {
            c.setAssignedOfficer(null);
            c.setAssignedAt(null);
            c.setStatus("SUBMITTED");
            c.setEscalationLevel(0);
            c.setEscalatedToAdmin(false);
            complaintRepository.save(c);
            addTimeline(c, "EDITED", "SUBMITTED", "Department changed, complaint sent for fresh assignment",
                    "System", "SYSTEM");
            autoAssign(c);
        }
    }

    @Transactional
    public void reject(User admin, Long id, String reason) {
        Complaint c = getForAdmin(id);
        requireStatus(c, "reject", OPEN_STATUSES);
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 5) {
            throw new BusinessRuleException("A rejection reason is required (at least 5 characters)");
        }
        if (r.length() > 500) {
            throw new BusinessRuleException("Reason can have at most 500 characters");
        }
        c.setStatus("REJECTED");
        c.setRejectReason(r);
        complaintRepository.save(c);
        addTimeline(c, "STATUS_CHANGE", "REJECTED", "Rejected by admin: " + r, admin);
        emailService.statusUpdate(c, "Your complaint was rejected. Reason: " + r);
    }

    @Transactional
    public void forceClose(User admin, Long id, String remarks) {
        Complaint c = getForAdmin(id);
        requireStatus(c, "close", CLOSABLE_STATUSES);
        String r = remarks == null ? "" : remarks.trim();
        if (r.length() < 3) {
            throw new BusinessRuleException("Please enter remarks for closing the complaint");
        }
        if (r.length() > 500) {
            throw new BusinessRuleException("Remarks can have at most 500 characters");
        }
        c.setStatus("CLOSED");
        c.setClosedAt(LocalDateTime.now());
        complaintRepository.save(c);
        addTimeline(c, "CLOSED", "CLOSED", "Closed by admin: " + r, admin);
        emailService.statusUpdate(c, "Your complaint has been closed by the administration. Remarks: " + r);
    }

    // =====================================================================
    // Duplicates and merge (admin: all complaints, officer: only complaints assigned to him/her)
    // =====================================================================

    /** Open complaints that may describe the same problem (flagged by the citizen or nearby, same category). */
    public List<Complaint> findPossibleDuplicates(Complaint c, Long officerId) {
        if (!c.isOpen()) {
            return List.of();
        }
        Map<Long, Complaint> found = new LinkedHashMap<>();
        if (hasText(c.getPossibleDuplicateIds())) {
            for (String part : c.getPossibleDuplicateIds().split(",")) {
                try {
                    Long dupId = Long.valueOf(part.trim());
                    complaintRepository.findById(dupId).ifPresent(d -> {
                        if (isCandidate(d, c, officerId)) {
                            found.put(d.getId(), d);
                        }
                    });
                } catch (NumberFormatException ignored) {
                    // ignore a bad id
                }
            }
        }
        if (validCoords(c.getLatitude(), c.getLongitude())) {
            double lat = c.getLatitude();
            double lng = c.getLongitude();
            double dLat = DUPLICATE_RADIUS_METERS / 111_320.0;
            double dLng = DUPLICATE_RADIUS_METERS / (111_320.0 * Math.max(0.01, Math.cos(Math.toRadians(lat))));
            LocalDateTime since = c.getCreatedAt().minusDays(30);
            Specification<Complaint> spec = (root, query, cb) -> {
                List<Predicate> p = new ArrayList<>();
                p.add(cb.notEqual(root.get("id"), c.getId()));
                p.add(cb.equal(root.get("category").get("id"), c.getCategory().getId()));
                p.add(root.get("status").in(OPEN_STATUSES));
                p.add(cb.greaterThanOrEqualTo(root.<LocalDateTime>get("createdAt"), since));
                p.add(cb.between(root.<Double>get("latitude"), lat - dLat, lat + dLat));
                p.add(cb.between(root.<Double>get("longitude"), lng - dLng, lng + dLng));
                return cb.and(p.toArray(new Predicate[0]));
            };
            complaintRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdAt")).stream()
                    .filter(d -> isCandidate(d, c, officerId))
                    .filter(d -> AiService.distanceMeters(lat, lng, d.getLatitude(), d.getLongitude())
                            <= DUPLICATE_RADIUS_METERS)
                    .sorted((a, b) -> Double.compare(
                            AiService.distanceMeters(lat, lng, a.getLatitude(), a.getLongitude()),
                            AiService.distanceMeters(lat, lng, b.getLatitude(), b.getLongitude())))
                    .forEach(d -> found.putIfAbsent(d.getId(), d));
        }
        return found.values().stream().limit(10).toList();
    }

    private boolean isCandidate(Complaint d, Complaint c, Long officerId) {
        return !d.getId().equals(c.getId()) && d.isOpen() && d.getDuplicateCount() == 0
                && (officerId == null
                || (d.getAssignedOfficer() != null && d.getAssignedOfficer().getId().equals(officerId)));
    }

    /** Merges the selected duplicates into the primary complaint. Returns how many were merged. */
    @Transactional
    public int merge(User actor, Long primaryId, List<Long> duplicateIds) {
        boolean isOfficer = "OFFICER".equals(actor.getRole());
        Complaint primary = isOfficer ? getForOfficer(primaryId, actor.getId()) : getForAdmin(primaryId);
        requireStatus(primary, "merge into", OPEN_STATUSES);
        if (duplicateIds == null || duplicateIds.isEmpty()) {
            throw new BusinessRuleException("Select at least one complaint to merge");
        }
        LocalDateTime now = LocalDateTime.now();
        int before = primary.getDuplicateCount();
        int merged = 0;
        for (Long dupId : new LinkedHashSet<>(duplicateIds)) {
            if (dupId == null) {
                continue;
            }
            if (dupId.equals(primaryId)) {
                throw new BusinessRuleException("A complaint cannot be merged into itself");
            }
            Complaint dup = isOfficer ? getForOfficer(dupId, actor.getId()) : getForAdmin(dupId);
            requireStatus(dup, "merge", OPEN_STATUSES);
            if (dup.getDuplicateCount() > 0) {
                throw new BusinessRuleException("Complaint " + dup.getTrackingId()
                        + " already has merged duplicates. Merge into it instead.");
            }
            dup.setStatus("MERGED");
            dup.setMergedInto(primary);
            complaintRepository.save(dup);
            addTimeline(dup, "MERGED", "MERGED",
                    "Merged into complaint " + primary.getTrackingId() + " by " + actor.getFullName(), actor);
            addTimeline(primary, "MERGED", primary.getStatus(),
                    "Duplicate complaint " + dup.getTrackingId() + " merged into this complaint", actor);
            emailService.complaintMerged(dup, primary);
            merged++;
        }
        if (merged == 0) {
            throw new BusinessRuleException("Select at least one complaint to merge");
        }
        primary.setDuplicateCount(before + merged);
        if (before < 3 && primary.getDuplicateCount() >= 3) {
            raisePriority(primary, now);
        }
        complaintRepository.save(primary);
        return merged;
    }

    /** Low -> Medium -> High. Never raised to Urgent automatically. */
    private void raisePriority(Complaint c, LocalDateTime now) {
        String old = c.getPriority();
        String next = "Low".equals(old) ? "Medium" : "Medium".equals(old) ? "High" : null;
        if (next == null) {
            return;
        }
        c.setPriority(next);
        c.setPriorityReason("Raised automatically because 3 or more duplicate complaints were merged");
        LocalDateTime newDeadline = now.plusHours(masterDataService.getSlaHours(next));
        if (c.getSlaDeadline() == null || newDeadline.isBefore(c.getSlaDeadline())) {
            c.setSlaDeadline(newDeadline);
        }
        addTimeline(c, "EDITED", c.getStatus(),
                "Priority raised from " + old + " to " + next + " (3 or more duplicates merged)", "System", "SYSTEM");
    }

    // =====================================================================
    // Public tracking (no personal data: no citizen, no officer, no remarks)
    // =====================================================================

    public Map<String, Object> publicView(Complaint c) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("trackingId", c.getTrackingId());
        v.put("status", c.getStatus());
        v.put("category", c.getCategory().getName());
        v.put("ward", c.getWard() != null ? c.getWard().getName() : "-");
        v.put("priority", c.getPriority());
        v.put("createdAt", c.getCreatedAt());
        v.put("slaDeadline", c.getSlaDeadline());
        v.put("overdue", c.isOverdue());
        v.put("slaLabel", c.getSlaLabel());
        v.put("mergedInto", c.getMergedInto() != null ? c.getMergedInto().getTrackingId() : null);
        return v;
    }

    public List<Map<String, Object>> publicTimeline(Long complaintId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ComplaintTimeline t : timeline(complaintId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", publicLabel(t));
            row.put("status", t.getStatusAfter());
            row.put("at", t.getCreatedAt());
            rows.add(row);
        }
        return rows;
    }

    private String publicLabel(ComplaintTimeline t) {
        String status = t.getStatusAfter() == null ? "" : t.getStatusAfter();
        return switch (t.getActionType()) {
            case "CREATED" -> "Complaint registered";
            case "AI_ANALYSIS" -> "Classified and prioritised";
            case "ASSIGNED" -> "Assigned to an officer";
            case "STATUS_CHANGE" -> switch (status) {
                case "IN_PROGRESS" -> "Work started";
                case "RESOLVED" -> "Marked as resolved";
                case "REJECTED" -> "Rejected";
                default -> "Status updated";
            };
            case "ESCALATED" -> "Escalated for faster action";
            case "MERGED" -> "Merged with a similar complaint";
            case "REOPENED" -> "Reopened by the citizen";
            case "EDITED" -> "Details updated";
            case "CLOSED" -> "Closed";
            default -> "Update";
        };
    }

    // =====================================================================
    // CSV export
    // =====================================================================

    public byte[] exportCsv(ComplaintFilter filter) {
        List<Complaint> list = searchAll(filter, null, null);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Tracking ID,Title,Category,Department,Ward,Priority,Status,Assigned Officer,"
                + "Escalation Level,SLA Deadline,Created At,Resolved At,Rating\n");
        for (Complaint c : list) {
            sb.append(csv(c.getTrackingId())).append(',')
                    .append(csv(c.getTitle())).append(',')
                    .append(csv(c.getCategory().getName())).append(',')
                    .append(csv(c.getDepartment().getName())).append(',')
                    .append(csv(c.getWard() != null ? c.getWard().getName() : "")).append(',')
                    .append(csv(c.getPriority())).append(',')
                    .append(csv(c.getStatus())).append(',')
                    .append(csv(c.getAssignedOfficer() != null ? c.getAssignedOfficer().getFullName() : "")).append(',')
                    .append(csv(c.getEscalationLevel())).append(',')
                    .append(csv(c.getSlaDeadline() != null ? c.getSlaDeadline().format(CSV_DATE) : "")).append(',')
                    .append(csv(c.getCreatedAt().format(CSV_DATE))).append(',')
                    .append(csv(c.getResolvedAt() != null ? c.getResolvedAt().format(CSV_DATE) : "")).append(',')
                    .append(csv(c.getRating() != null ? c.getRating() : ""))
                    .append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Quotes the value and neutralises spreadsheet formulas (=, +, -, @). */
    private static String csv(Object value) {
        String s = value == null ? "" : String.valueOf(value);
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s;
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    // =====================================================================
    // Timeline, photo upload and small helpers
    // =====================================================================

    private void addTimeline(Complaint c, String action, String statusAfter, String remarks, User actor) {
        addTimeline(c, action, statusAfter, remarks,
                actor == null ? "System" : actor.getFullName(),
                actor == null ? "SYSTEM" : actor.getRole());
    }

    private void addTimeline(Complaint c, String action, String statusAfter, String remarks,
                             String actorName, String actorRole) {
        ComplaintTimeline t = new ComplaintTimeline();
        t.setComplaint(c);
        t.setActionType(action);
        t.setStatusAfter(statusAfter);
        t.setRemarks(limit(remarks, 1000));
        t.setActorName(actorName);
        t.setActorRole(actorRole);
        timelineRepository.save(t);
    }

    private void requireStatus(Complaint c, String action, Collection<String> allowed) {
        if (!allowed.contains(c.getStatus())) {
            throw new BusinessRuleException("You cannot " + action + " a complaint whose status is " + c.getStatus());
        }
    }

    private void requireStatus(Complaint c, String action, String... allowed) {
        requireStatus(c, action, List.of(allowed));
    }

    private String generateTrackingId(LocalDateTime now) {
        String id;
        do {
            StringBuilder sb = new StringBuilder("CMP-")
                    .append(now.format(DateTimeFormatter.BASIC_ISO_DATE))
                    .append('-');
            for (int i = 0; i < 6; i++) {
                sb.append(TRACKING_CHARS.charAt(random.nextInt(TRACKING_CHARS.length())));
            }
            id = sb.toString();
        } while (complaintRepository.existsByTrackingId(id));
        return id;
    }

    private boolean hasFile(MultipartFile file) {
        return file != null && !file.isEmpty();
    }

    /** Validates a jpg/png upload (size, extension and real file signature) and returns its bytes. */
    private byte[] readImage(MultipartFile file) {
        if (file.getSize() > MAX_PHOTO_BYTES) {
            throw new BusinessRuleException("Photo must be 2 MB or smaller");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!(name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png"))) {
            throw new BusinessRuleException("Only JPG and PNG photos are allowed");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length > MAX_PHOTO_BYTES) {
                throw new BusinessRuleException("Photo must be 2 MB or smaller");
            }
            if (detectMime(bytes) == null) {
                throw new BusinessRuleException("Only JPG and PNG photos are allowed");
            }
            return bytes;
        } catch (IOException e) {
            throw new BusinessRuleException("The photo could not be read. Please try again.");
        }
    }

    private String detectMime(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        return null;
    }

    /** Saves under uploads/{folder}/ with a random name. Returns the relative path stored in the database. */
    private String store(byte[] bytes, String mime, String folder) {
        String ext = "image/png".equals(mime) ? ".png" : ".jpg";
        String name = UUID.randomUUID().toString().replace("-", "") + ext;
        try {
            Path dir = uploadRoot.resolve(folder);
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), bytes);
        } catch (IOException e) {
            throw new BusinessRuleException("The photo could not be saved. Please try again.");
        }
        return folder + "/" + name;
    }

    private static boolean validCoords(Double lat, Double lng) {
        return lat != null && lng != null && !lat.isNaN() && !lng.isNaN()
                && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String limit(String s, int max) {
        String t = s == null ? "" : s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    private static String shorten(String s, int max) {
        String t = (s == null ? "" : s).replaceAll("\\s+", " ").trim();
        if (t.length() <= max) {
            return t;
        }
        int cut = t.lastIndexOf(' ', max - 3);
        if (cut < max / 2) {
            cut = max - 3;
        }
        return t.substring(0, cut) + "...";
    }
}
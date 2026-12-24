package CivicComplaintTrackers.config;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import CivicComplaintTrackers.entity.Category;
import CivicComplaintTrackers.entity.Complaint;
import CivicComplaintTrackers.entity.ComplaintTimeline;
import CivicComplaintTrackers.entity.Department;
import CivicComplaintTrackers.entity.SlaSetting;
import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.entity.Ward;
import CivicComplaintTrackers.repository.CategoryRepository;
import CivicComplaintTrackers.repository.ComplaintRepository;
import CivicComplaintTrackers.repository.ComplaintTimelineRepository;
import CivicComplaintTrackers.repository.DepartmentRepository;
import CivicComplaintTrackers.repository.SlaSettingRepository;
import CivicComplaintTrackers.repository.UserRepository;
import CivicComplaintTrackers.repository.WardRepository;
import lombok.RequiredArgsConstructor;

/** Seeds demo data on first run (only if the users table is empty). Never calls the AI or sends emails. */
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final WardRepository wardRepository;
    private final CategoryRepository categoryRepository;
    private final SlaSettingRepository slaSettingRepository;
    private final ComplaintRepository complaintRepository;
    private final ComplaintTimelineRepository timelineRepository;
    private final PasswordEncoder passwordEncoder;

    // category, language, priority, description, english summary (empty if already English), priority reason
    // category, priority, description, priority reason
    private static final String[][] TEMPLATES = {
            {"Pothole/Road Damage", "High",
                    "There is a very big pothole near the bus stop on the main road. Two-wheelers are slipping here every day.",
                    "Large pothole on a busy road, risk of accidents"},
            {"Pothole/Road Damage", "Urgent",
                    "A huge pothole on the road made a child fall from a bicycle last night and he got injured.",
                    "A child was injured, danger to life"},
            {"Garbage Not Collected", "High",
                    "Garbage has not been collected from our lane for five days and the smell is unbearable.",
                    "Large garbage pile uncollected for days"},
            {"Garbage Not Collected", "High",
                    "The garbage van has not come to our lane for a whole week and dirt is spreading everywhere.",
                    "Garbage not collected for a week"},
            {"Streetlight Not Working", "Medium",
                    "The street light near the park gate has not been working for two weeks and the lane is very dark at night.",
                    "Normal civic issue"},
            {"Streetlight Not Working", "Urgent",
                    "A broken electric wire is hanging on the road. There is a risk of electric shock in the rain.",
                    "Live electric wire, danger to life"},
            {"Water Leakage", "Medium",
                    "The main water pipeline is leaking near the school and water is flowing on the road.",
                    "Normal civic issue, water is being wasted"},
            {"No Water Supply", "High",
                    "There has been no water supply in our area for the last three days.",
                    "No water for several days"},
            {"No Water Supply", "Medium",
                    "Low pressure and no water in the morning slot for our society since Monday.",
                    "Water supply problem of limited duration"},
            {"Drainage Blockage", "High",
                    "The drain in front of the vegetable market is blocked and dirty water is collecting on the road.",
                    "Blocked drain affecting the road"},
            {"Sewage Overflow", "Urgent",
                    "Sewage water is flowing near the drinking water line and it smells very bad.",
                    "Sewage near the drinking water line"},
            {"Tree/Park Issue", "Medium",
                    "A large branch has fallen on the footpath inside the garden and is blocking the way.",
                    "Normal civic issue"},
            {"Tree/Park Issue", "Low",
                    "The benches in the children's park need repainting.",
                    "Cosmetic issue"},
            {"Mosquito/Health Hazard", "Medium",
                    "Stagnant water in the drain is causing a lot of mosquito trouble in our lane.",
                    "Health nuisance, normal priority"},
            {"Garbage Not Collected", "Medium",
                    "The dustbin near the temple is overflowing and needs to be emptied.",
                    "Normal civic issue"},
            {"Pothole/Road Damage", "Low",
                    "A small crack has appeared on the road near the signal.",
                    "Minor issue"}
    };

    private static final String[] FEEDBACK = {
            "Resolved quickly, thank you.", "Good work by the officer.",
            "Took longer than expected but the issue is fixed.", "Problem solved, the site is clean now.",
            "Average service, the response was slow."};

    private static final String[] REMARKS = {
            "Work completed and the site was inspected.", "Issue fixed by the field team.",
            "Repair done, area cleaned.", "Resolved after inspection and necessary work."};

    @Override
    @Transactional
    public void run(String... args) {
        if (userRepository.count() > 0) {
            return;
        }
        log.info("Empty database found: creating demo data...");

        // ---------- SLA settings
        Map<String, Integer> sla = Map.of("Urgent", 24, "High", 72, "Medium", 168, "Low", 336);
        for (String priority : List.of("Urgent", "High", "Medium", "Low")) {
            SlaSetting s = new SlaSetting();
            s.setPriority(priority);
            s.setResolutionHours(sla.get(priority));
            slaSettingRepository.save(s);
        }

        // ---------- departments
        Map<String, Department> departments = new HashMap<>();
        String[][] deptData = {
                {"Roads & Infrastructure", "Roads, footpaths, bridges and potholes"},
                {"Water Supply", "Drinking water supply and pipelines"},
                {"Sanitation & Solid Waste", "Garbage collection and cleanliness"},
                {"Street Lights & Electricity", "Street lighting and public electrical issues"},
                {"Drainage & Sewerage", "Drains, sewer lines and overflow"},
                {"Parks & Gardens", "Public parks, gardens and trees"},
                {"Public Health", "Health hazards, mosquito control and hygiene"}};
        for (String[] d : deptData) {
            Department department = new Department();
            department.setName(d[0]);
            department.setDescription(d[1]);
            departments.put(d[0], departmentRepository.save(department));
        }

        // ---------- categories
        Map<String, Category> categories = new HashMap<>();
        String[][] catData = {
                {"Pothole/Road Damage", "Potholes, cracks and damaged roads", "Roads & Infrastructure"},
                {"Garbage Not Collected", "Garbage not picked up or overflowing bins", "Sanitation & Solid Waste"},
                {"Streetlight Not Working", "Street lights off, broken poles or hanging wires", "Street Lights & Electricity"},
                {"Water Leakage", "Leaking pipelines and wasted water", "Water Supply"},
                {"No Water Supply", "No or very low water supply", "Water Supply"},
                {"Drainage Blockage", "Blocked or broken drains", "Drainage & Sewerage"},
                {"Sewage Overflow", "Sewage overflowing on roads or near water lines", "Drainage & Sewerage"},
                {"Tree/Park Issue", "Fallen trees, branches and park maintenance", "Parks & Gardens"},
                {"Mosquito/Health Hazard", "Mosquito breeding, stagnant water and health hazards", "Public Health"}};
        for (String[] c : catData) {
            Category category = new Category();
            category.setName(c[0]);
            category.setDescription(c[1]);
            category.setDepartment(departments.get(c[2]));
            categories.put(c[0], categoryRepository.save(category));
        }

        // ---------- wards (approximate coordinates, can be edited by the admin)
        Map<String, Ward> wardMap = new HashMap<>();
        List<Ward> wards = new ArrayList<>();
        Object[][] wardData = {
                {"Panchavati", "Panchavati, Nashik", 20.0059, 73.7917},
                {"Nashik Road", "Nashik Road, Nashik", 19.9500, 73.8400},
                {"Satpur", "Satpur MIDC, Nashik", 20.0000, 73.7300},
                {"CIDCO / New Nashik", "CIDCO, New Nashik", 19.9720, 73.7440},
                {"Gangapur Road", "Gangapur Road, Nashik", 20.0100, 73.7580},
                {"Indira Nagar", "Indira Nagar, Nashik", 19.9800, 73.8050},
                {"Deolali Camp", "Deolali Camp, Nashik", 19.9400, 73.8300},
                {"Pathardi Phata", "Pathardi Phata, Nashik", 19.9560, 73.7700}};
        for (Object[] w : wardData) {
            Ward ward = new Ward();
            ward.setName((String) w[0]);
            ward.setArea((String) w[1]);
            ward.setCenterLat((Double) w[2]);
            ward.setCenterLng((Double) w[3]);
            Ward saved = wardRepository.save(ward);
            wardMap.put(saved.getName(), saved);
            wards.add(saved);
        }

        // ---------- admin
        newUser("admin", "admin@civic.local", "System Administrator", "9800000000", "ADMIN",
                "Admin@123", null, null, null);

        // ---------- officers
        String[][] officerData = {
                {"officer1", "Suresh Gaikwad", "Roads & Infrastructure", "SENIOR", "Panchavati", "9800000001"},
                {"officer2", "Anita Shinde", "Roads & Infrastructure", "JUNIOR", "Satpur", "9800000002"},
                {"officer3", "Prakash Sonawane", "Sanitation & Solid Waste", "SENIOR", "Nashik Road", "9800000003"},
                {"officer4", "Meena Pawar", "Sanitation & Solid Waste", "JUNIOR", "Panchavati", "9800000004"},
                {"officer5", "Rajesh Thakur", "Water Supply", "JUNIOR", "CIDCO / New Nashik", "9800000005"},
                {"officer6", "Kavita Bhosale", "Street Lights & Electricity", "JUNIOR", "Gangapur Road", "9800000006"}};
        List<User> officers = new ArrayList<>();
        for (String[] o : officerData) {
            officers.add(newUser(o[0], o[0] + "@civic.local", o[1], o[5], "OFFICER", "Officer@123",
                    o[3], departments.get(o[2]), wardMap.get(o[4])));
        }

        // ---------- citizens
        String[] citizenNames = {"Amit Patil", "Sneha Kulkarni", "Rahul Deshmukh", "Pooja Jadhav", "Vikram More"};
        List<User> citizens = new ArrayList<>();
        for (int i = 0; i < citizenNames.length; i++) {
            citizens.add(newUser("citizen" + (i + 1), "citizen" + (i + 1) + "@civic.local", citizenNames[i],
                    "991000000" + (i + 1), "CITIZEN", "Citizen@123", null, null, null));
        }

        seedComplaints(categories, wards, officers, citizens, sla);
        log.info("Demo data created. Admin login: admin / Admin@123 (see README for all logins)");
    }

    // =====================================================================
    // Complaints
    // =====================================================================

    private void seedComplaints(Map<String, Category> categories, List<Ward> wards, List<User> officers,
                                List<User> citizens, Map<String, Integer> sla) {
        Random rnd = new Random(42);
        LocalDateTime now = LocalDateTime.now();
        Set<String> usedIds = new HashSet<>();
        List<Complaint> saved = new ArrayList<>();

        for (int i = 0; i < 40; i++) {
            String[] t = TEMPLATES[i % TEMPLATES.length];
            int scenario = (i * 3) % 8;
            if (scenario == 7) {
                scenario = switch (i / 8) {
                    case 0 -> 8;   // rejected
                    case 1 -> 9;   // reopened
                    case 2 -> 10;  // merged duplicate
                    case 3 -> 0;   // closed on time
                    default -> 3;  // in progress
                };
            }
            User citizen = citizens.get(rnd.nextInt(citizens.size()));

            if (scenario == 10) {
                Complaint primary = findMergePrimary(saved);
                if (primary != null) {
                    if (citizen.getId().equals(primary.getCitizen().getId())) {
                        citizen = citizens.get((citizens.indexOf(citizen) + 1) % citizens.size());
                    }
                    seedMerged(primary, citizen, rnd, now, usedIds);
                    continue;
                }
                scenario = 6;
            }

            Category category = categories.get(t[0]);
            Department dept = category.getDepartment();
            Ward ward = wards.get(rnd.nextInt(wards.size()));
            int slaHours = sla.get(t[1]);
            User officer = pickSeedOfficer(officers, dept, ward, false);
            if (officer == null && scenario != 8) {
                scenario = 6; // departments without officers stay SUBMITTED (unassigned)
            }

            LocalDateTime createdAt;
            LocalDateTime resolvedAt = null;
            switch (scenario) {
                case 0, 1 -> createdAt = now.minusDays(20 + rnd.nextInt(38)).minusHours(rnd.nextInt(12));
                case 2 -> {
                    resolvedAt = now.minusDays(1).minusHours(rnd.nextInt(60));
                    createdAt = resolvedAt.minusHours(Math.max(4L, (long) (slaHours * (0.3 + rnd.nextDouble() * 0.9))));
                }
                case 3 -> createdAt = now.minusDays(2 + rnd.nextInt(12)).minusHours(rnd.nextInt(12));
                case 4 -> createdAt = now.minusHours(2 + rnd.nextInt(60));
                case 5 -> createdAt = now.minusHours(slaHours + 6 + rnd.nextInt(72));
                case 6 -> createdAt = now.minusDays(1 + rnd.nextInt(9)).minusHours(rnd.nextInt(12));
                case 8 -> createdAt = now.minusDays(10 + rnd.nextInt(30));
                default -> createdAt = now.minusDays(12 + rnd.nextInt(25));
            }

            Complaint c = newComplaint(t, citizen, category, ward, createdAt, slaHours, rnd, usedIds);
            List<ComplaintTimeline> tls = new ArrayList<>();
            tls.add(entry("CREATED", "SUBMITTED", "Complaint submitted by citizen",
                    citizen.getFullName(), "CITIZEN", createdAt));
            LocalDateTime lastEvent = createdAt;

            if (scenario == 8) {
                String reason = "This is not a municipal corporation matter. Please contact the concerned authority.";
                c.setStatus("REJECTED");
                c.setRejectReason(reason);
                lastEvent = createdAt.plusHours(5);
                tls.add(entry("STATUS_CHANGE", "REJECTED", "Rejected: " + reason,
                        "System Administrator", "ADMIN", lastEvent));
            } else if (officer != null) {
                LocalDateTime assignedAt = createdAt.plusMinutes(2);
                c.setAssignedOfficer(officer);
                c.setAssignedAt(assignedAt);
                c.setStatus("ASSIGNED");
                tls.add(entry("ASSIGNED", "ASSIGNED", "Auto-assigned to " + officer.getFullName()
                        + " (" + dept.getName() + ")", "System", "SYSTEM", assignedAt));
                lastEvent = assignedAt;

                switch (scenario) {
                    case 0, 1 -> {
                        boolean onTime = scenario == 0;
                        LocalDateTime started = createdAt.plusHours(1 + rnd.nextInt(3));
                        LocalDateTime resolved = onTime
                                ? createdAt.plusHours((long) (slaHours * (0.25 + rnd.nextDouble() * 0.55)))
                                : createdAt.plusHours(slaHours + 6 + rnd.nextInt(48));
                        LocalDateTime closed = resolved.plusDays(1 + rnd.nextInt(3));
                        c.setStatus("CLOSED");
                        c.setResolvedAt(resolved);
                        c.setClosedAt(closed);
                        c.setResolutionRemarks(REMARKS[rnd.nextInt(REMARKS.length)]);
                        c.setRating(onTime ? 4 + rnd.nextInt(2) : 2 + rnd.nextInt(3));
                        c.setFeedback(FEEDBACK[rnd.nextInt(FEEDBACK.length)]);
                        tls.add(entry("STATUS_CHANGE", "IN_PROGRESS", "Work started",
                                officer.getFullName(), "OFFICER", started));
                        tls.add(entry("STATUS_CHANGE", "RESOLVED", "Resolved: " + c.getResolutionRemarks(),
                                officer.getFullName(), "OFFICER", resolved));
                        tls.add(entry("CLOSED", "CLOSED", "Closed by citizen with rating " + c.getRating(),
                                citizen.getFullName(), "CITIZEN", closed));
                        lastEvent = closed;
                    }
                    case 2 -> {
                        c.setStatus("RESOLVED");
                        c.setResolvedAt(resolvedAt);
                        c.setResolutionRemarks(REMARKS[rnd.nextInt(REMARKS.length)]);
                        tls.add(entry("STATUS_CHANGE", "IN_PROGRESS", "Work started",
                                officer.getFullName(), "OFFICER", createdAt.plusHours(2)));
                        tls.add(entry("STATUS_CHANGE", "RESOLVED", "Resolved: " + c.getResolutionRemarks(),
                                officer.getFullName(), "OFFICER", resolvedAt));
                        lastEvent = resolvedAt;
                    }
                    case 3 -> {
                        LocalDateTime started = createdAt.plusHours(3 + rnd.nextInt(10));
                        c.setStatus("IN_PROGRESS");
                        tls.add(entry("STATUS_CHANGE", "IN_PROGRESS", "Work started",
                                officer.getFullName(), "OFFICER", started));
                        lastEvent = started;
                    }
                    case 5 -> {
                        LocalDateTime started = createdAt.plusHours(3);
                        LocalDateTime escalatedAt = createdAt.plusHours(slaHours);
                        User senior = pickSeedOfficer(officers, dept, ward, true);
                        c.setStatus("IN_PROGRESS");
                        tls.add(entry("STATUS_CHANGE", "IN_PROGRESS", "Work started",
                                officer.getFullName(), "OFFICER", started));
                        if (senior != null && !senior.getId().equals(officer.getId())) {
                            c.setAssignedOfficer(senior);
                            c.setAssignedAt(escalatedAt);
                            c.setEscalationLevel(1);
                            tls.add(entry("ESCALATED", "IN_PROGRESS", "Auto-escalated to senior officer "
                                    + senior.getFullName() + " (SLA deadline missed)", "System", "SYSTEM", escalatedAt));
                        } else {
                            c.setEscalationLevel(2);
                            c.setEscalatedToAdmin(true);
                            tls.add(entry("ESCALATED", "IN_PROGRESS", "Escalated to Admin (SLA deadline missed)",
                                    "System", "SYSTEM", escalatedAt));
                        }
                        c.setSlaDeadline(escalatedAt.plusHours(slaHours));
                        lastEvent = escalatedAt;
                    }
                    case 9 -> {
                        LocalDateTime started = createdAt.plusHours(2);
                        LocalDateTime resolved = createdAt.plusHours((long) (slaHours * 0.6));
                        LocalDateTime reopened = resolved.plusDays(1 + rnd.nextInt(3));
                        c.setStatus("REOPENED");
                        c.setResolvedAt(resolved);
                        c.setReopenCount(1);
                        c.setResolutionRemarks(REMARKS[rnd.nextInt(REMARKS.length)]);
                        c.setSlaDeadline(reopened.plusHours(slaHours));
                        tls.add(entry("STATUS_CHANGE", "IN_PROGRESS", "Work started",
                                officer.getFullName(), "OFFICER", started));
                        tls.add(entry("STATUS_CHANGE", "RESOLVED", "Resolved: " + c.getResolutionRemarks(),
                                officer.getFullName(), "OFFICER", resolved));
                        tls.add(entry("REOPENED", "REOPENED",
                                "Citizen reopened the complaint: the problem still exists",
                                citizen.getFullName(), "CITIZEN", reopened));
                        lastEvent = reopened;
                    }
                    default -> {
                        // scenario 4 and 6: stays ASSIGNED
                    }
                }
            }

            c.setUpdatedAt(lastEvent);
            Complaint savedComplaint = complaintRepository.save(c);
            for (ComplaintTimeline e : tls) {
                e.setComplaint(savedComplaint);
            }
            timelineRepository.saveAll(tls);
            saved.add(savedComplaint);
        }
    }

    private Complaint findMergePrimary(List<Complaint> saved) {
        for (int k = saved.size() - 1; k >= 0; k--) {
            String status = saved.get(k).getStatus();
            if ("ASSIGNED".equals(status) || "IN_PROGRESS".equals(status)) {
                return saved.get(k);
            }
        }
        return null;
    }

    private void seedMerged(Complaint primary, User citizen, Random rnd, LocalDateTime now, Set<String> usedIds) {
        LocalDateTime createdAt = primary.getCreatedAt().plusHours(6 + rnd.nextInt(40));
        if (createdAt.isAfter(now.minusHours(2))) {
            createdAt = now.minusHours(2);
        }
        if (createdAt.isBefore(primary.getCreatedAt())) {
            createdAt = primary.getCreatedAt().plusMinutes(30);
        }
        Complaint c = new Complaint();
        c.setTrackingId(trackingId(createdAt, rnd, usedIds));
        c.setCitizen(citizen);
        c.setTitle(primary.getTitle());
        c.setDescription(primary.getDescription());
        c.setCategory(primary.getCategory());
        c.setDepartment(primary.getDepartment());
        c.setWard(primary.getWard());
        c.setAddress(primary.getAddress());
        c.setLatitude(primary.getLatitude() + (rnd.nextDouble() - 0.5) * 0.0006);
        c.setLongitude(primary.getLongitude() + (rnd.nextDouble() - 0.5) * 0.0006);
        c.setPriority(primary.getPriority());
        c.setPriorityReason(primary.getPriorityReason());
        c.setStatus("MERGED");
        c.setMergedInto(primary);
        c.setCreatedAt(createdAt);
        c.setUpdatedAt(createdAt.plusHours(1));
        Complaint savedMerged = complaintRepository.save(c);

        primary.setDuplicateCount(primary.getDuplicateCount() + 1);
        complaintRepository.save(primary);

        List<ComplaintTimeline> tls = new ArrayList<>();
        tls.add(entry("CREATED", "SUBMITTED", "Complaint submitted by citizen",
                citizen.getFullName(), "CITIZEN", createdAt));
        tls.add(entry("MERGED", "MERGED", "Merged into complaint " + primary.getTrackingId() + " (same issue)",
                "System Administrator", "ADMIN", createdAt.plusHours(1)));
        for (ComplaintTimeline e : tls) {
            e.setComplaint(savedMerged);
        }
        timelineRepository.saveAll(tls);

        ComplaintTimeline onPrimary = entry("MERGED", primary.getStatus(),
                "Duplicate complaint " + savedMerged.getTrackingId() + " merged into this complaint",
                "System Administrator", "ADMIN", createdAt.plusHours(1));
        onPrimary.setComplaint(primary);
        timelineRepository.save(onPrimary);
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    private Complaint newComplaint(String[] t, User citizen, Category category, Ward ward, LocalDateTime createdAt,
                                   int slaHours, Random rnd, Set<String> usedIds) {
        Complaint c = new Complaint();
        c.setTrackingId(trackingId(createdAt, rnd, usedIds));
        c.setCitizen(citizen);
        c.setTitle(shorten(t[2], 80));
        c.setDescription(t[2]);
        c.setCategory(category);
        c.setDepartment(category.getDepartment());
        c.setWard(ward);
        c.setAddress(ward.getArea());
        c.setLatitude(ward.getCenterLat() + (rnd.nextDouble() - 0.5) * 0.008);
        c.setLongitude(ward.getCenterLng() + (rnd.nextDouble() - 0.5) * 0.008);
        c.setPriority(t[1]);
        c.setPriorityReason(t[3]);
        c.setStatus("SUBMITTED");
        c.setSlaDeadline(createdAt.plusHours(slaHours));
        c.setCreatedAt(createdAt);
        c.setAiUsed(false);
        return c;
    }

    private ComplaintTimeline entry(String action, String statusAfter, String remarks, String actorName,
                                    String actorRole, LocalDateTime at) {
        ComplaintTimeline e = new ComplaintTimeline();
        e.setActionType(action);
        e.setStatusAfter(statusAfter);
        e.setRemarks(remarks);
        e.setActorName(actorName);
        e.setActorRole(actorRole);
        e.setCreatedAt(at);
        return e;
    }

    private User newUser(String username, String email, String fullName, String phone, String role,
                         String rawPassword, String level, Department department, Ward ward) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setFullName(fullName);
        user.setPhone(phone);
        user.setRole(role);
        user.setAccountStatus("ACTIVE");
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setOfficerLevel(level);
        user.setDepartment(department);
        user.setWard(ward);
        return userRepository.save(user);
    }

    /** Same ward first, then JUNIOR before SENIOR. With seniorOnly only SENIOR officers are considered. */
    private User pickSeedOfficer(List<User> officers, Department dept, Ward ward, boolean seniorOnly) {
        User best = null;
        int bestScore = Integer.MAX_VALUE;
        for (User o : officers) {
            if (!o.getDepartment().getId().equals(dept.getId())) {
                continue;
            }
            if (seniorOnly && !"SENIOR".equals(o.getOfficerLevel())) {
                continue;
            }
            int score = 0;
            if (o.getWard() == null || ward == null || !o.getWard().getId().equals(ward.getId())) {
                score += 2;
            }
            if (!"JUNIOR".equals(o.getOfficerLevel())) {
                score += 1;
            }
            if (score < bestScore) {
                bestScore = score;
                best = o;
            }
        }
        return best;
    }

    private String trackingId(LocalDateTime createdAt, Random rnd, Set<String> used) {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        String id;
        do {
            StringBuilder sb = new StringBuilder("CMP-")
                    .append(createdAt.format(DateTimeFormatter.BASIC_ISO_DATE))
                    .append('-');
            for (int k = 0; k < 6; k++) {
                sb.append(chars.charAt(rnd.nextInt(chars.length())));
            }
            id = sb.toString();
        } while (!used.add(id));
        return id;
    }

    private static String shorten(String s, int max) {
        String t = s.replaceAll("\\s+", " ").trim();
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
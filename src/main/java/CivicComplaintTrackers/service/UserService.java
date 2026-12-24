package CivicComplaintTrackers.service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CivicComplaintTrackers.dto.FormDto.OfficerForm;
import CivicComplaintTrackers.dto.FormDto.PasswordForm;
import CivicComplaintTrackers.dto.FormDto.ProfileForm;
import CivicComplaintTrackers.dto.FormDto.RegisterForm;
import CivicComplaintTrackers.entity.User;
import CivicComplaintTrackers.exception.BusinessRuleException;
import CivicComplaintTrackers.exception.ResourceNotFoundException;
import CivicComplaintTrackers.repository.ComplaintRepository;
import CivicComplaintTrackers.repository.DepartmentRepository;
import CivicComplaintTrackers.repository.UserRepository;
import CivicComplaintTrackers.repository.WardRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class UserService {

    /** Statuses that count as "open work" of an officer. */
    public static final List<String> OPEN_STATUSES = List.of("SUBMITTED", "ASSIGNED", "IN_PROGRESS", "REOPENED");

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final WardRepository wardRepository;
    private final ComplaintRepository complaintRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;

    // ====================================================== lookups

    public User findByUsername(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    public User getById(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    public List<User> activeAdmins() {
        return userRepository.findByRoleAndAccountStatus("ADMIN", "ACTIVE");
    }

    // ====================================================== citizen registration and profile

    @Transactional
    public User registerCitizen(RegisterForm form) {
        if (!form.getPassword().equals(form.getConfirmPassword())) {
            throw new BusinessRuleException("Password and confirm password do not match");
        }
        String username = form.getUsername().trim();
        String email = form.getEmail().trim().toLowerCase();
        if (userRepository.existsByUsername(username)) {
            throw new BusinessRuleException("This username is already taken");
        }
        if (userRepository.existsByEmail(email)) {
            throw new BusinessRuleException("This email is already registered");
        }
        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setFullName(form.getFullName().trim());
        user.setPhone(blankToNull(form.getPhone()));
        user.setPassword(passwordEncoder.encode(form.getPassword()));
        user.setRole("CITIZEN");
        user.setAccountStatus("ACTIVE");
        return userRepository.save(user);
    }

    @Transactional
    public void updateProfile(Long userId, ProfileForm form) {
        User user = getById(userId);
        user.setFullName(form.getFullName().trim());
        user.setPhone(blankToNull(form.getPhone()));
        userRepository.save(user);
    }

    @Transactional
    public void changePassword(Long userId, PasswordForm form) {
        User user = getById(userId);
        if (!passwordEncoder.matches(form.getCurrentPassword(), user.getPassword())) {
            throw new BusinessRuleException("Current password is incorrect");
        }
        if (!form.getNewPassword().equals(form.getConfirmPassword())) {
            throw new BusinessRuleException("New password and confirm password do not match");
        }
        user.setPassword(passwordEncoder.encode(form.getNewPassword()));
        userRepository.save(user);
    }

    // ====================================================== officers (admin)

    public List<User> listOfficers() {
        return userRepository.findAllOfficers();
    }

    public User getOfficer(Long id) {
        return userRepository.findByIdAndRole(id, "OFFICER")
                .orElseThrow(() -> new ResourceNotFoundException("Officer not found"));
    }

    @Transactional
    public User createOfficer(OfficerForm form) {
        String username = form.getUsername().trim();
        String email = form.getEmail().trim().toLowerCase();
        if (userRepository.existsByUsername(username)) {
            throw new BusinessRuleException("This username is already taken");
        }
        if (userRepository.existsByEmail(email)) {
            throw new BusinessRuleException("This email is already registered");
        }
        if (form.getPassword() == null || form.getPassword().isBlank()) {
            throw new BusinessRuleException("A temporary password is required for a new officer");
        }
        User officer = new User();
        officer.setUsername(username);
        officer.setEmail(email);
        officer.setRole("OFFICER");
        officer.setAccountStatus("ACTIVE");
        officer.setPassword(passwordEncoder.encode(form.getPassword()));
        applyOfficerFields(officer, form);
        User saved = userRepository.save(officer);
        emailService.officerCreated(saved, form.getPassword());
        return saved;
    }

    @Transactional
    public User updateOfficer(Long id, OfficerForm form) {
        User officer = getOfficer(id);
        String email = form.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmailAndIdNot(email, id)) {
            throw new BusinessRuleException("This email is already registered");
        }
        officer.setEmail(email);
        if (form.getPassword() != null && !form.getPassword().isBlank()) {
            officer.setPassword(passwordEncoder.encode(form.getPassword()));
        }
        applyOfficerFields(officer, form);
        return userRepository.save(officer);
    }

    @Transactional
    public void setOfficerEnabled(Long id, boolean enabled) {
        User officer = getOfficer(id);
        officer.setAccountStatus(enabled ? "ACTIVE" : "DISABLED");
        userRepository.save(officer);
    }

    private void applyOfficerFields(User officer, OfficerForm form) {
        String level = form.getOfficerLevel();
        if (!"JUNIOR".equals(level) && !"SENIOR".equals(level)) {
            throw new BusinessRuleException("Officer level must be JUNIOR or SENIOR");
        }
        officer.setFullName(form.getFullName().trim());
        officer.setPhone(blankToNull(form.getPhone()));
        officer.setOfficerLevel(level);
        officer.setDepartment(departmentRepository.findById(form.getDepartmentId())
                .orElseThrow(() -> new BusinessRuleException("Selected department does not exist")));
        officer.setWard(form.getWardId() == null ? null : wardRepository.findById(form.getWardId())
                .orElseThrow(() -> new BusinessRuleException("Selected ward does not exist")));
    }

    // ====================================================== officer selection (used for assignment and escalation)

    /**
     * Picks the best active officer of a department: same ward first, then JUNIOR before SENIOR,
     * then the fewest open complaints. With seniorOnly=true only SENIOR officers are considered.
     */
    public Optional<User> pickOfficer(Long departmentId, Long wardId, boolean seniorOnly, Long excludeOfficerId) {
        List<User> candidates = userRepository.findActiveOfficersByDepartment(departmentId).stream()
                .filter(u -> excludeOfficerId == null || !u.getId().equals(excludeOfficerId))
                .filter(u -> !seniorOnly || "SENIOR".equals(u.getOfficerLevel()))
                .toList();
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        Map<Long, Long> load = new HashMap<>();
        for (User u : candidates) {
            load.put(u.getId(), complaintRepository.countByAssignedOfficerIdAndStatusIn(u.getId(), OPEN_STATUSES));
        }
        Comparator<User> comparator = Comparator
                .comparingInt((User u) -> wardId != null && u.getWard() != null && wardId.equals(u.getWard().getId()) ? 0 : 1)
                .thenComparingInt(u -> "JUNIOR".equals(u.getOfficerLevel()) ? 0 : 1)
                .thenComparingLong(u -> load.get(u.getId()))
                .thenComparing(User::getId);
        return candidates.stream().min(comparator);
    }

    /** Sorted list of all users with a role (for admin lists if needed). */
    public List<User> listByRole(String role) {
        return userRepository.findAll(Sort.by("fullName")).stream()
                .filter(u -> role.equals(u.getRole()))
                .toList();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
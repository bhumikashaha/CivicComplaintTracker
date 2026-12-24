package CivicComplaintTrackers.service;

import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CivicComplaintTrackers.entity.Category;
import CivicComplaintTrackers.entity.Department;
import CivicComplaintTrackers.entity.SlaSetting;
import CivicComplaintTrackers.entity.Ward;
import CivicComplaintTrackers.exception.BusinessRuleException;
import CivicComplaintTrackers.exception.ResourceNotFoundException;
import CivicComplaintTrackers.repository.CategoryRepository;
import CivicComplaintTrackers.repository.ComplaintRepository;
import CivicComplaintTrackers.repository.DepartmentRepository;
import CivicComplaintTrackers.repository.SlaSettingRepository;
import CivicComplaintTrackers.repository.UserRepository;
import CivicComplaintTrackers.repository.WardRepository;
import lombok.RequiredArgsConstructor;

/** Departments, wards, categories and SLA settings (admin master data). */
@Service
@RequiredArgsConstructor
public class MasterDataService {

    private static final List<String> PRIORITIES = List.of("Urgent", "High", "Medium", "Low");

    private final DepartmentRepository departmentRepository;
    private final WardRepository wardRepository;
    private final CategoryRepository categoryRepository;
    private final SlaSettingRepository slaSettingRepository;
    private final ComplaintRepository complaintRepository;
    private final UserRepository userRepository;

    // ====================================================== departments

    public List<Department> listDepartments() {
        return departmentRepository.findAll(Sort.by("name"));
    }

    public Department getDepartment(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found"));
    }

    @Transactional
    public Department saveDepartment(Long id, String name, String description) {
        String n = cleanName(name, "Department name");
        if (id == null ? departmentRepository.existsByName(n) : departmentRepository.existsByNameAndIdNot(n, id)) {
            throw new BusinessRuleException("A department with this name already exists");
        }
        Department department = id == null ? new Department() : getDepartment(id);
        department.setName(n);
        department.setDescription(cleanOptional(description, 255));
        return departmentRepository.save(department);
    }

    @Transactional
    public void deleteDepartment(Long id) {
        Department department = getDepartment(id);
        if (categoryRepository.existsByDepartmentId(id) || userRepository.existsByDepartmentId(id)
                || complaintRepository.existsByDepartmentId(id)) {
            throw new BusinessRuleException("Department '" + department.getName()
                    + "' is in use (categories, officers or complaints) and cannot be deleted");
        }
        departmentRepository.delete(department);
    }

    // ====================================================== wards

    public List<Ward> listWards() {
        return wardRepository.findAll(Sort.by("name"));
    }

    public Ward getWard(Long id) {
        return wardRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Ward not found"));
    }

    @Transactional
    public Ward saveWard(Long id, String name, String area, Double centerLat, Double centerLng) {
        String n = cleanName(name, "Ward name");
        if (id == null ? wardRepository.existsByName(n) : wardRepository.existsByNameAndIdNot(n, id)) {
            throw new BusinessRuleException("A ward with this name already exists");
        }
        if ((centerLat == null) != (centerLng == null)) {
            throw new BusinessRuleException("Enter both latitude and longitude, or leave both empty");
        }
        if (centerLat != null && (centerLat < -90 || centerLat > 90 || centerLng < -180 || centerLng > 180)) {
            throw new BusinessRuleException("Latitude or longitude is out of range");
        }
        Ward ward = id == null ? new Ward() : getWard(id);
        ward.setName(n);
        ward.setArea(cleanOptional(area, 150));
        ward.setCenterLat(centerLat);
        ward.setCenterLng(centerLng);
        return wardRepository.save(ward);
    }

    @Transactional
    public void deleteWard(Long id) {
        Ward ward = getWard(id);
        if (userRepository.existsByWardId(id) || complaintRepository.existsByWardId(id)) {
            throw new BusinessRuleException("Ward '" + ward.getName()
                    + "' is in use (officers or complaints) and cannot be deleted");
        }
        wardRepository.delete(ward);
    }

    // ====================================================== categories

    public List<Category> listCategories() {
        return categoryRepository.findAllWithDepartment();
    }

    public Category getCategory(Long id) {
        return categoryRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Category not found"));
    }

    @Transactional
    public Category saveCategory(Long id, String name, String description, Long departmentId) {
        String n = cleanName(name, "Category name");
        if (id == null ? categoryRepository.existsByName(n) : categoryRepository.existsByNameAndIdNot(n, id)) {
            throw new BusinessRuleException("A category with this name already exists");
        }
        if (departmentId == null) {
            throw new BusinessRuleException("Select a department for this category");
        }
        Category category = id == null ? new Category() : getCategory(id);
        category.setName(n);
        category.setDescription(cleanOptional(description, 255));
        category.setDepartment(getDepartment(departmentId));
        return categoryRepository.save(category);
    }

    @Transactional
    public void deleteCategory(Long id) {
        Category category = getCategory(id);
        if (complaintRepository.existsByCategoryId(id)) {
            throw new BusinessRuleException("Category '" + category.getName()
                    + "' is used by complaints and cannot be deleted");
        }
        categoryRepository.delete(category);
    }

    // ====================================================== SLA

    /** Settings in the order Urgent, High, Medium, Low. */
    public List<SlaSetting> listSla() {
        List<SlaSetting> all = slaSettingRepository.findAll();
        all.sort((a, b) -> Integer.compare(PRIORITIES.indexOf(a.getPriority()), PRIORITIES.indexOf(b.getPriority())));
        return all;
    }

    /** Resolution hours for a priority (defaults to 168 hours if a row is missing). */
    public int getSlaHours(String priority) {
        return slaSettingRepository.findByPriority(priority)
                .map(SlaSetting::getResolutionHours)
                .orElse(168);
    }

    @Transactional
    public void updateSla(Map<String, Integer> hoursByPriority) {
        for (String priority : PRIORITIES) {
            Integer hours = hoursByPriority.get(priority);
            if (hours == null) {
                continue;
            }
            if (hours < 1 || hours > 8760) {
                throw new BusinessRuleException("Resolution hours for " + priority + " must be between 1 and 8760");
            }
            SlaSetting setting = slaSettingRepository.findByPriority(priority).orElseGet(() -> {
                SlaSetting s = new SlaSetting();
                s.setPriority(priority);
                return s;
            });
            setting.setResolutionHours(hours);
            slaSettingRepository.save(setting);
        }
    }

    // ====================================================== helpers

    private String cleanName(String value, String label) {
        String v = value == null ? "" : value.trim();
        if (v.length() < 2 || v.length() > 100) {
            throw new BusinessRuleException(label + " must be 2 to 100 characters");
        }
        return v;
    }

    private String cleanOptional(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        if (v.length() > max) {
            throw new BusinessRuleException("Text can have at most " + max + " characters");
        }
        return v;
    }
}
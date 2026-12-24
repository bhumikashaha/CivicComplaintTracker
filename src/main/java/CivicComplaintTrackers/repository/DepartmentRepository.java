package CivicComplaintTrackers.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import CivicComplaintTrackers.entity.Department;

public interface DepartmentRepository extends JpaRepository<Department, Long> {

    Optional<Department> findByName(String name);

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);
}
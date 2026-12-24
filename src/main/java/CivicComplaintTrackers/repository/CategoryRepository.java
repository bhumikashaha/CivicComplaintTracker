package CivicComplaintTrackers.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CivicComplaintTrackers.entity.Category;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    Optional<Category> findByName(String name);

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    boolean existsByDepartmentId(Long departmentId);

    @Query("select c from Category c join fetch c.department order by c.name")
    List<Category> findAllWithDepartment();
}
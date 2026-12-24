package CivicComplaintTrackers.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import CivicComplaintTrackers.entity.User;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    Optional<User> findByIdAndRole(Long id, String role);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, Long id);

    long countByRole(String role);

    List<User> findByRoleAndAccountStatus(String role, String accountStatus);

    boolean existsByDepartmentId(Long departmentId);

    boolean existsByWardId(Long wardId);

    @Query("select u from User u left join fetch u.department left join fetch u.ward "
            + "where u.role = 'OFFICER' order by u.fullName")
    List<User> findAllOfficers();

    @Query("select u from User u left join fetch u.ward "
            + "where u.role = 'OFFICER' and u.accountStatus = 'ACTIVE' and u.department.id = :departmentId")
    List<User> findActiveOfficersByDepartment(@Param("departmentId") Long departmentId);
}
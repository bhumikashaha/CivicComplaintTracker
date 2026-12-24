package CivicComplaintTrackers.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import CivicComplaintTrackers.entity.Complaint;

public interface ComplaintRepository extends JpaRepository<Complaint, Long>, JpaSpecificationExecutor<Complaint> {

    // ---------- filtered lists (Specification + entity graph = no N+1) ----------

    @Override
    @EntityGraph(attributePaths = {"category", "department", "ward", "assignedOfficer", "citizen"})
    Page<Complaint> findAll(Specification<Complaint> spec, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"category", "department", "ward", "assignedOfficer", "citizen"})
    List<Complaint> findAll(Specification<Complaint> spec, Sort sort);

    @Override
    @EntityGraph(attributePaths = {"category", "department", "ward", "assignedOfficer", "citizen"})
    List<Complaint> findAll(Specification<Complaint> spec);

    // ---------- single complaint lookups ----------

    @EntityGraph(attributePaths = {"category", "department", "ward", "assignedOfficer", "citizen", "mergedInto"})
    Optional<Complaint> findByTrackingId(String trackingId);

    boolean existsByTrackingId(String trackingId);

    @EntityGraph(attributePaths = {"category", "department", "ward", "assignedOfficer", "citizen", "mergedInto"})
    Optional<Complaint> findByIdAndCitizenId(Long id, Long citizenId);

    @EntityGraph(attributePaths = {"category", "department", "ward", "assignedOfficer", "citizen", "mergedInto"})
    Optional<Complaint> findByIdAndAssignedOfficerId(Long id, Long officerId);

    List<Complaint> findByMergedIntoId(Long mergedIntoId);

    List<Complaint> findByAssignedOfficerIsNullAndStatus(String status);

    // ---------- officer: escalated to me ----------

    @EntityGraph(attributePaths = {"category", "department", "ward", "assignedOfficer", "citizen"})
    Page<Complaint> findByAssignedOfficerIdAndEscalationLevelGreaterThanAndStatusIn(
            Long officerId, int level, Collection<String> statuses, Pageable pageable);

    // ---------- dashboard lists ----------

    @EntityGraph(attributePaths = {"category", "ward"})
    List<Complaint> findTop5ByCitizenIdOrderByCreatedAtDesc(Long citizenId);

    @EntityGraph(attributePaths = {"category", "ward"})
    List<Complaint> findTop5ByAssignedOfficerIdAndStatusInOrderBySlaDeadlineAsc(
            Long officerId, Collection<String> statuses);

    // ---------- counts ----------

    long countByStatus(String status);

    long countByStatusIn(Collection<String> statuses);

    long countByCitizenId(Long citizenId);

    long countByCitizenIdAndStatusIn(Long citizenId, Collection<String> statuses);

    long countByAssignedOfficerIdAndStatusIn(Long officerId, Collection<String> statuses);

    long countByAssignedOfficerIdAndResolvedAtGreaterThanEqual(Long officerId, LocalDateTime from);

    long countByAssignedOfficerIdAndSlaDeadlineBeforeAndStatusIn(
            Long officerId, LocalDateTime now, Collection<String> statuses);

    long countByAssignedOfficerIdAndEscalationLevelGreaterThanAndStatusIn(
            Long officerId, int level, Collection<String> statuses);

    long countBySlaDeadlineBeforeAndStatusIn(LocalDateTime now, Collection<String> statuses);

    long countByAssignedOfficerIsNullAndStatusIn(Collection<String> statuses);

    long countByEscalatedToAdminTrueAndStatusIn(Collection<String> statuses);

    // ---------- used to block deletes of master data ----------

    boolean existsByCategoryId(Long categoryId);

    boolean existsByDepartmentId(Long departmentId);

    boolean existsByWardId(Long wardId);

    // ---------- duplicate detection (bounding box, Haversine is done in Java) ----------

    @Query("select c from Complaint c where c.category.id = :categoryId "
            + "and c.status not in :excluded "
            + "and c.createdAt >= :since "
            + "and c.latitude between :minLat and :maxLat "
            + "and c.longitude between :minLng and :maxLng "
            + "order by c.createdAt desc")
    List<Complaint> findDuplicateCandidates(@Param("categoryId") Long categoryId,
                                            @Param("excluded") Collection<String> excluded,
                                            @Param("since") LocalDateTime since,
                                            @Param("minLat") double minLat,
                                            @Param("maxLat") double maxLat,
                                            @Param("minLng") double minLng,
                                            @Param("maxLng") double maxLng);

    // ---------- SLA scheduler ----------

    @Query("select c from Complaint c "
            + "left join fetch c.assignedOfficer left join fetch c.citizen "
            + "left join fetch c.department left join fetch c.category "
            + "where c.slaDeadline < :now and c.status in :statuses and c.escalatedToAdmin = false")
    List<Complaint> findOverdueForEscalation(@Param("now") LocalDateTime now,
                                             @Param("statuses") Collection<String> statuses);

    @Query("select c from Complaint c left join fetch c.citizen "
            + "where c.status = 'RESOLVED' and c.resolvedAt < :before")
    List<Complaint> findResolvedBefore(@Param("before") LocalDateTime before);

    // ---------- officer performance ----------

    @Query("select c from Complaint c where c.assignedOfficer.id = :officerId "
            + "and c.status in ('RESOLVED', 'CLOSED') and c.resolvedAt is not null")
    List<Complaint> findResolvedByOfficer(@Param("officerId") Long officerId);

    @Query("select c from Complaint c join fetch c.assignedOfficer "
            + "where c.status in ('RESOLVED', 'CLOSED') and c.resolvedAt is not null")
    List<Complaint> findAllResolvedWithOfficer();

    // ---------- weekly AI summary ----------

    @Query("select c from Complaint c join fetch c.category join fetch c.department left join fetch c.ward "
            + "where c.createdAt >= :from and c.createdAt < :to")
    List<Complaint> findCreatedBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    // ---------- grouped statistics (return Object[]: [label, count]) ----------

    @Query("select c.status, count(c) from Complaint c group by c.status")
    List<Object[]> countGroupByStatus();

    @Query("select c.category.name, count(c) from Complaint c group by c.category.name order by count(c) desc")
    List<Object[]> countGroupByCategory();

    @Query("select c.ward.name, count(c) from Complaint c group by c.ward.name order by count(c) desc")
    List<Object[]> countGroupByWard();

    @Query("select c.department.name, count(c) from Complaint c group by c.department.name order by count(c) desc")
    List<Object[]> countGroupByDepartment();

    @Query("select c.priority, count(c) from Complaint c group by c.priority")
    List<Object[]> countGroupByPriority();

    @Query("select c.status, count(c) from Complaint c where c.citizen.id = :citizenId group by c.status")
    List<Object[]> countGroupByStatusForCitizen(@Param("citizenId") Long citizenId);

    @Query("select c.status, count(c) from Complaint c where c.assignedOfficer.id = :officerId group by c.status")
    List<Object[]> countGroupByStatusForOfficer(@Param("officerId") Long officerId);

    /** [year, month, count] */
    @Query("select year(c.createdAt), month(c.createdAt), count(c) from Complaint c "
            + "where c.createdAt >= :since "
            + "group by year(c.createdAt), month(c.createdAt) "
            + "order by year(c.createdAt), month(c.createdAt)")
    List<Object[]> countMonthlyTrend(@Param("since") LocalDateTime since);
}
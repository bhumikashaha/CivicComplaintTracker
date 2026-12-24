package CivicComplaintTrackers.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import CivicComplaintTrackers.entity.ComplaintTimeline;

public interface ComplaintTimelineRepository extends JpaRepository<ComplaintTimeline, Long> {

    List<ComplaintTimeline> findByComplaintIdOrderByCreatedAtAsc(Long complaintId);
}
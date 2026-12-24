package CivicComplaintTrackers.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import CivicComplaintTrackers.entity.SlaSetting;

public interface SlaSettingRepository extends JpaRepository<SlaSetting, Long> {

    Optional<SlaSetting> findByPriority(String priority);
}
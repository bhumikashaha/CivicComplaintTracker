package CivicComplaintTrackers.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import CivicComplaintTrackers.entity.Ward;

public interface WardRepository extends JpaRepository<Ward, Long> {

    Optional<Ward> findByName(String name);

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);
}
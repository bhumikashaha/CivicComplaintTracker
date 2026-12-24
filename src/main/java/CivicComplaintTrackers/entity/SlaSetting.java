package CivicComplaintTrackers.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "sla_settings")
@Getter
@Setter
@NoArgsConstructor
public class SlaSetting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Urgent, High, Medium or Low */
    @Column(nullable = false, unique = true, length = 20)
    private String priority;

    @Column(name = "resolution_hours", nullable = false)
    private int resolutionHours;
}
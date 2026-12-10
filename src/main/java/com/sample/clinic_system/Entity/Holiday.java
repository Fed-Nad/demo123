package com.sample.clinic_system.Entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "holidays")
@Getter
@Setter
@NoArgsConstructor
public class Holiday {
    /** NATIONAL：國定假日；CLINIC_CLOSED：診所自訂休診；OTHER：僅供記錄，不影響排班。 */
    public enum Type {
        NATIONAL, CLINIC_CLOSED, OTHER;

        public boolean closesClinic() {
            return this != OTHER;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "holiday_date", nullable = false, unique = true)
    private LocalDate holidayDate;

    @Column(name = "holiday_name", nullable = false, length = 100)
    private String holidayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "holiday_type", nullable = false, length = 20)
    private Type holidayType = Type.NATIONAL;
}

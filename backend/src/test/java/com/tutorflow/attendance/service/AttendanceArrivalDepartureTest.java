package com.tutorflow.attendance.service;

import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttendanceArrivalDepartureTest {

    @Test
    void recordsArrivalDepartureAndComputesPolicyPercentage() {
        AttendanceRecord rec = new AttendanceRecord();
        rec.setStatus(AttendanceStatus.LATE);
        rec.setArrivalTime("16:15");
        rec.setDepartureTime("17:30");
        rec.setLateArrival(true);
        rec.setEarlyDeparture(true);

        AttendanceDtos.AttendanceRecordDto dto = AttendanceDtos.AttendanceRecordDto.from(rec);
        assertThat(dto.arrivalTime()).isEqualTo("16:15");
        assertThat(dto.departureTime()).isEqualTo("17:30");
        assertThat(dto.lateArrival()).isTrue();
        assertThat(dto.earlyDeparture()).isTrue();

        double pct = AttendanceService.computePercentage(8, 1, 1, 1, "HALF_DAY", "EXCLUDE_FROM_ABSENCE");
        assertThat(pct).isEqualTo(85.0);
    }
}

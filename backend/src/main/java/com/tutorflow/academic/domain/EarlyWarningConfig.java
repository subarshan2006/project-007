package com.tutorflow.academic.domain;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "early_warning_configs")
public class EarlyWarningConfig extends BaseTenantEntity {

    @Column(name = "continuous_absence_days", nullable = false)
    private int continuousAbsenceDays = 3;

    @Column(name = "repeated_late_count", nullable = false)
    private int repeatedLateCount = 3;

    @Column(name = "incomplete_homework_count", nullable = false)
    private int incompleteHomeworkCount = 3;

    @Column(name = "marks_decline_pct", nullable = false)
    private int marksDeclinePct = 15;

    @Column(name = "lookback_days", nullable = false)
    private int lookbackDays = 30;

    public int getContinuousAbsenceDays() {
        return continuousAbsenceDays;
    }

    public void setContinuousAbsenceDays(int continuousAbsenceDays) {
        this.continuousAbsenceDays = continuousAbsenceDays;
    }

    public int getRepeatedLateCount() {
        return repeatedLateCount;
    }

    public void setRepeatedLateCount(int repeatedLateCount) {
        this.repeatedLateCount = repeatedLateCount;
    }

    public int getIncompleteHomeworkCount() {
        return incompleteHomeworkCount;
    }

    public void setIncompleteHomeworkCount(int incompleteHomeworkCount) {
        this.incompleteHomeworkCount = incompleteHomeworkCount;
    }

    public int getMarksDeclinePct() {
        return marksDeclinePct;
    }

    public void setMarksDeclinePct(int marksDeclinePct) {
        this.marksDeclinePct = marksDeclinePct;
    }

    public int getLookbackDays() {
        return lookbackDays;
    }

    public void setLookbackDays(int lookbackDays) {
        this.lookbackDays = lookbackDays;
    }
}

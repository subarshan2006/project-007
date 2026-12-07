package com.tutorflow.identity.domain;

/**
 * Granular permissions matching {@code V2__seed_roles_and_permissions.sql}.
 */
public enum PermissionCode {
    CENTRE_VIEW(PermissionGroup.CENTRE),
    CENTRE_MANAGE(PermissionGroup.CENTRE),

    STUDENT_VIEW_ALL(PermissionGroup.STUDENT),
    STUDENT_VIEW_ASSIGNED(PermissionGroup.STUDENT),
    STUDENT_REGISTER(PermissionGroup.STUDENT),
    STUDENT_ARCHIVE(PermissionGroup.STUDENT),

    BATCH_VIEW_ALL(PermissionGroup.BATCH),
    BATCH_VIEW_ASSIGNED(PermissionGroup.BATCH),
    BATCH_MANAGE(PermissionGroup.BATCH),

    ATTENDANCE_MARK(PermissionGroup.ATTENDANCE),
    ATTENDANCE_CORRECT(PermissionGroup.ATTENDANCE),
    ATTENDANCE_VIEW_ALL(PermissionGroup.ATTENDANCE),

    FEES_VIEW_ALL(PermissionGroup.FEES),
    FEES_MANAGE(PermissionGroup.FEES),
    PAYMENT_RECORD(PermissionGroup.FEES),
    PAYMENT_ADJUST(PermissionGroup.FEES),

    ACADEMICS_MANAGE(PermissionGroup.ACADEMICS),
    ACADEMICS_APPROVE_AI(PermissionGroup.ACADEMICS),

    REPORTS_VIEW_ALL(PermissionGroup.REPORTS),
    REPORTS_VIEW_ASSIGNED(PermissionGroup.REPORTS),

    USERS_MANAGE_TUTORS(PermissionGroup.USERS),

    SETTINGS_MANAGE(PermissionGroup.SETTINGS);

    private final PermissionGroup group;

    PermissionCode(PermissionGroup group) {
        this.group = group;
    }

    public PermissionGroup group() {
        return group;
    }
}

-- Seed baseline roles and granular permission catalog across all 9 permission groups.

INSERT INTO roles (id, code, name, is_system) VALUES
    ('11111111-1111-1111-1111-111111111101', 'CENTRE_ADMIN', 'Centre Admin / Owner', TRUE),
    ('11111111-1111-1111-1111-111111111102', 'TUTOR',        'Tutor',                TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO permissions (id, code, permission_group, description) VALUES
    -- Centre
    ('22222222-2222-2222-2222-222222220101', 'CENTRE_VIEW',               'CENTRE',     'View centre workspace overview'),
    ('22222222-2222-2222-2222-222222220102', 'CENTRE_MANAGE',             'CENTRE',     'Manage centre profile and lifecycle'),
    -- Student
    ('22222222-2222-2222-2222-222222220201', 'STUDENT_VIEW_ALL',          'STUDENT',    'View all students in centre'),
    ('22222222-2222-2222-2222-222222220202', 'STUDENT_VIEW_ASSIGNED',     'STUDENT',    'View students in assigned batches'),
    ('22222222-2222-2222-2222-222222220203', 'STUDENT_REGISTER',          'STUDENT',    'Register and edit student/guardian records'),
    ('22222222-2222-2222-2222-222222220204', 'STUDENT_ARCHIVE',           'STUDENT',    'Deactivate, archive, and rejoin students'),
    -- Batch
    ('22222222-2222-2222-2222-222222220301', 'BATCH_VIEW_ALL',            'BATCH',      'View all centre batches and schedules'),
    ('22222222-2222-2222-2222-222222220302', 'BATCH_VIEW_ASSIGNED',       'BATCH',      'View assigned batches and schedules'),
    ('22222222-2222-2222-2222-222222220303', 'BATCH_MANAGE',              'BATCH',      'Create, edit, enroll, and schedule batches'),
    -- Attendance
    ('22222222-2222-2222-2222-222222220401', 'ATTENDANCE_MARK',           'ATTENDANCE', 'Mark and finalize attendance for eligible sessions'),
    ('22222222-2222-2222-2222-222222220402', 'ATTENDANCE_CORRECT',        'ATTENDANCE', 'Correct finalized attendance with audit trail'),
    ('22222222-2222-2222-2222-222222220403', 'ATTENDANCE_VIEW_ALL',       'ATTENDANCE', 'View centre-wide attendance records'),
    -- Fees
    ('22222222-2222-2222-2222-222222220501', 'FEES_VIEW_ALL',             'FEES',       'View centre-wide fee structures, invoices, and ledger'),
    ('22222222-2222-2222-2222-222222220502', 'FEES_MANAGE',               'FEES',       'Configure fee structures and generate invoices'),
    ('22222222-2222-2222-2222-222222220503', 'PAYMENT_RECORD',            'FEES',       'Record offline fee payments'),
    ('22222222-2222-2222-2222-222222220504', 'PAYMENT_ADJUST',            'FEES',       'Record refunds, reversals, waivers, and adjustments'),
    -- Academics
    ('22222222-2222-2222-2222-222222220601', 'ACADEMICS_MANAGE',          'ACADEMICS',  'Create tests, record results, and add tutor remarks'),
    ('22222222-2222-2222-2222-222222220602', 'ACADEMICS_APPROVE_AI',      'ACADEMICS',  'Review and approve AI academic summaries'),
    -- Reports
    ('22222222-2222-2222-2222-222222220701', 'REPORTS_VIEW_ALL',          'REPORTS',    'View and export centre-wide reports'),
    ('22222222-2222-2222-2222-222222220702', 'REPORTS_VIEW_ASSIGNED',     'REPORTS',    'View reports scoped to assigned batches'),
    -- Users
    ('22222222-2222-2222-2222-222222220801', 'USERS_MANAGE_TUTORS',       'USERS',      'Invite, assign, disable, and manage tutor permissions'),
    -- Settings
    ('22222222-2222-2222-2222-222222220901', 'SETTINGS_MANAGE',           'SETTINGS',   'Manage centre settings, timezone, and notification config')
ON CONFLICT (code) DO NOTHING;

-- CENTRE_ADMIN receives all baseline permissions
INSERT INTO role_permissions (role_id, permission_id)
SELECT '11111111-1111-1111-1111-111111111101', id
FROM permissions
ON CONFLICT DO NOTHING;

-- TUTOR receives default assigned-scope permissions only
INSERT INTO role_permissions (role_id, permission_id)
SELECT '11111111-1111-1111-1111-111111111102', id
FROM permissions
WHERE code IN (
    'CENTRE_VIEW',
    'STUDENT_VIEW_ASSIGNED',
    'BATCH_VIEW_ASSIGNED',
    'ATTENDANCE_MARK',
    'ACADEMICS_MANAGE',
    'ACADEMICS_APPROVE_AI',
    'REPORTS_VIEW_ASSIGNED'
)
ON CONFLICT DO NOTHING;

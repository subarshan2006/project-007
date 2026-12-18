import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import App from './App';

const MOCK_CENTRE = {
  id: '11111111-1111-1111-1111-111111111111',
  code: 'apex-academy',
  name: 'Apex Science Academy',
  ownerName: 'Meera Sharma',
  contactEmail: 'meera@apex.in',
  phone: '+91 9876543210',
  address: '42 MG Road, Bengaluru',
  status: 'ACTIVE',
  timezone: 'Asia/Kolkata',
  currencyCode: 'INR',
  attendanceLatePolicy: 'COUNT_AS_PRESENT',
  billingMode: 'PER_BATCH',
  whatsappEnabled: false,
  createdAt: '2026-12-08T10:00:00Z',
  updatedAt: '2026-12-08T10:00:00Z',
};

const MOCK_SESSION = {
  accessToken: 'mock-access-jwt',
  refreshToken: 'mock-refresh-token',
  tokenType: 'Bearer',
  expiresInSeconds: 1800,
  accessTokenExpiresAt: '2026-12-08T12:30:00Z',
  sessionId: '22222222-2222-2222-2222-222222222222',
  user: {
    id: '33333333-3333-3333-3333-333333333333',
    email: 'meera@apex.in',
    fullName: 'Meera Sharma',
    phone: '+91 9876543210',
    status: 'ACTIVE',
    emailVerified: true,
    owner: true,
    roles: ['CENTRE_ADMIN'],
    permissions: [
      'CENTRE_VIEW',
      'CENTRE_MANAGE',
      'STUDENT_VIEW_ALL',
      'STUDENT_VIEW_ASSIGNED',
      'STUDENT_REGISTER',
      'STUDENT_ARCHIVE',
      'BATCH_VIEW_ALL',
      'BATCH_VIEW_ASSIGNED',
      'BATCH_MANAGE',
      'ATTENDANCE_MARK',
      'ATTENDANCE_CORRECT',
      'ATTENDANCE_VIEW_ALL',
      'FEES_VIEW_ALL',
      'FEES_MANAGE',
      'PAYMENT_RECORD',
      'PAYMENT_ADJUST',
      'REPORTS_VIEW_ALL',
      'REPORTS_VIEW_ASSIGNED',
      'ACADEMICS_MANAGE',
      'ACADEMICS_APPROVE_AI',
      'USERS_MANAGE_TUTORS',
      'SETTINGS_MANAGE',
    ],
    availableModes: ['ADMIN', 'TUTOR'],
    lastLoginAt: '2026-12-08T11:55:00Z',
  },
  centre: MOCK_CENTRE,
};

const MOCK_ADMIN_DASHBOARD = {
  centre: {
    id: MOCK_CENTRE.id,
    code: MOCK_CENTRE.code,
    name: MOCK_CENTRE.name,
    currencyCode: MOCK_CENTRE.currencyCode,
    timezone: MOCK_CENTRE.timezone,
  },
  studentStats: { total: 12, active: 10, inactive: 1, archived: 1 },
  batchStats: { total: 3, active: 3, inactive: 0, unassignedActiveCount: 0, totalActiveEnrollments: 18 },
  tutorStats: { activeTutors: 2, todayClassesCount: 1, pendingAttendanceCount: 1 },
  todayClasses: [],
  upcomingClasses: [],
  unassignedBatches: [],
  hooks: {
    attendance: { sprintTag: 'Sprint 5', pendingAttendanceSessions: 1, todaySessionsTotal: 1, ready: false },
    fees: { sprintTag: 'Sprint 7', currencyCode: 'INR', pendingInvoicesCount: 0, overdueAmount: '0.00', ready: false },
    notifications: { sprintTag: 'Sprint 6', queuedCount: 0, ready: false },
  },
  recentActivity: [],
};

const MOCK_TUTOR_DASHBOARD = {
  centre: {
    id: MOCK_CENTRE.id,
    code: MOCK_CENTRE.code,
    name: MOCK_CENTRE.name,
    currencyCode: MOCK_CENTRE.currencyCode,
    timezone: MOCK_CENTRE.timezone,
  },
  hasTutorProfile: true,
  tutorProfile: {
    id: '99999999-9999-9999-9999-999999999999',
    fullName: 'Ravi Verma',
    email: 'ravi@apex.in',
    subjects: ['Physics'],
    status: 'ACTIVE',
    createdAt: '2026-12-01T10:00:00Z',
  },
  canSwitchToAdmin: false,
  summary: {
    assignedBatchCount: 1,
    assignedStudentCount: 4,
    todayClassesCount: 1,
    upcomingClassesCount: 2,
    pendingAttendanceCount: 1,
  },
  assignedBatches: [
    {
      id: '88888888-8888-8888-8888-888888888888',
      name: 'Grade 10 Physics Batch',
      grade: 'Grade 10',
      subjects: ['Physics'],
      status: 'ACTIVE',
      activeEnrollmentCount: 4,
      createdAt: '2026-12-01T10:00:00Z',
      updatedAt: '2026-12-08T10:00:00Z',
    },
  ],
  todayClasses: [],
  pendingAttendanceSessions: [],
  upcomingClasses: [],
  hooks: {
    attendance: { sprintTag: 'Sprint 5', pendingAttendanceSessions: 1, todaySessionsTotal: 1, ready: false },
    academics: { sprintTag: 'Sprint 9', recentTestsCount: 0, pendingRemarksCount: 0, ready: false },
    notifications: { sprintTag: 'Sprint 6', queuedCount: 0, ready: false },
  },
};

describe('TutorFlow Sprint 1 Auth & Centre Workspace UI', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    window.localStorage.clear();
  });

  it('shows backend connectivity UP and offline fallback on AuthPortal', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce({
      ok: true,
      status: 200,
      text: async () =>
        JSON.stringify({
          status: 'UP',
          service: 'tutorflow-backend',
          profile: 'dev',
          utcTimestamp: '2026-12-08T12:00:00Z',
        }),
    } as Response);

    const { unmount } = render(<App />);

    await waitFor(() => {
      expect(screen.getByText('API UP')).toBeInTheDocument();
    });
    expect(screen.getByText('Sign in to your centre')).toBeInTheDocument();
    unmount();

    vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new Error('Connection refused'));
    render(<App />);
    await waitFor(() => {
      expect(screen.getByText('Offline')).toBeInTheDocument();
    });
    expect(screen.getByText('Connection refused')).toBeInTheDocument();
  });

  it('registers centre, activates owner account, logs in, toggles Admin/Tutor modes, and opens Centre Settings', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;

      if (url.endsWith('/api/v1/system/health')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: 'UP',
              service: 'tutorflow-backend',
              profile: 'dev',
              utcTimestamp: '2026-12-08T12:00:00Z',
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/auth/register-centre')) {
        return {
          ok: true,
          status: 201,
          text: async () =>
            JSON.stringify({
              tenantId: MOCK_CENTRE.id,
              tenantCode: 'apex-academy',
              centreName: 'Apex Science Academy',
              timezone: 'Asia/Kolkata',
              ownerUserId: MOCK_SESSION.user.id,
              email: 'meera@apex.in',
              accountStatus: 'PENDING_ACTIVATION',
              activationRequired: true,
              devActivationToken: 'dev-act-token-123',
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/auth/activate')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              activated: true,
              email: 'meera@apex.in',
              tenantCode: 'apex-academy',
              centreName: 'Apex Science Academy',
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/auth/login')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_SESSION),
        } as Response;
      }

      if (url.endsWith('/api/v1/dashboard/admin')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD),
        } as Response;
      }

      if (url.endsWith('/api/v1/dashboard/tutor')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ ...MOCK_TUTOR_DASHBOARD, canSwitchToAdmin: true }),
        } as Response;
      }

      if (url.endsWith('/api/v1/auth/sessions')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify([
              {
                id: MOCK_SESSION.sessionId,
                userAgent: 'Vitest Browser',
                ipAddress: '127.0.0.1',
                createdAt: '2026-12-08T12:00:00Z',
                lastUsedAt: '2026-12-08T12:00:00Z',
                expiresAt: '2026-12-15T12:00:00Z',
                current: true,
              },
            ]),
        } as Response;
      }

      if (url.endsWith('/api/v1/centre/members')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify([
              {
                userId: MOCK_SESSION.user.id,
                email: 'meera@apex.in',
                fullName: 'Meera Sharma',
                phone: '+91 9876543210',
                userStatus: 'ACTIVE',
                membershipStatus: 'ACTIVE',
                owner: true,
                roles: ['CENTRE_ADMIN'],
                joinedAt: '2026-12-08T10:00:00Z',
              },
            ]),
        } as Response;
      }

      if (url.includes('/api/v1/centre/audit-logs')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [
                {
                  id: '44444444-4444-4444-4444-444444444444',
                  actorUserId: MOCK_SESSION.user.id,
                  action: 'LOGIN_SUCCEEDED',
                  entityType: 'AUTH_SESSION',
                  entityId: MOCK_SESSION.sessionId,
                  correlationId: 'req-123',
                  createdAt: '2026-12-08T12:00:00Z',
                },
              ],
              page: 0,
              size: 10,
              totalElements: 1,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/auth/logout')) {
        return { ok: true, status: 204, text: async () => '' } as Response;
      }

      throw new Error(`Unexpected fetch URL in test: ${url}`);
    });

    render(<App />);

    // 1. Register Centre
    fireEvent.click(screen.getByRole('tab', { name: /Register Centre/i }));
    fireEvent.change(screen.getByLabelText(/Centre Name/i), { target: { value: 'Apex Science Academy' } });
    fireEvent.change(screen.getByLabelText(/Owner Full Name/i), { target: { value: 'Meera Sharma' } });
    fireEvent.change(screen.getByLabelText(/Owner Email/i), { target: { value: 'meera@apex.in' } });
    fireEvent.change(screen.getByLabelText(/Centre Phone/i), { target: { value: '+91 9876543210' } });
    fireEvent.change(screen.getByLabelText(/Centre Address/i), { target: { value: '42 MG Road, Bengaluru' } });
    fireEvent.change(screen.getByLabelText(/Password \(min 8 chars/i), { target: { value: 'SecretPass123' } });
    fireEvent.click(screen.getByRole('button', { name: /Create Centre Workspace/i }));

    await waitFor(() => {
      expect(screen.getByText(/Activate owner account/i)).toBeInTheDocument();
    });
    expect(screen.getByLabelText(/Activation Token/i)).toHaveValue('dev-act-token-123');

    // 2. Activate
    fireEvent.click(screen.getByRole('button', { name: /Activate Account/i }));
    await waitFor(() => {
      expect(screen.getByText(/Account activated for Apex Science Academy/i)).toBeInTheDocument();
    });

    // 3. Login
    fireEvent.change(screen.getByLabelText(/Password/i), { target: { value: 'SecretPass123' } });
    fireEvent.click(screen.getByRole('button', { name: /^Sign In$/i }));

    await waitFor(() => {
      expect(screen.getByText('ADMIN MODE • Centre-Wide')).toBeInTheDocument();
    });
    expect(screen.getByText('Apex Science Academy • Asia/Kolkata')).toBeInTheDocument();

    // 4. Mode switcher works inside authenticated shell
    fireEvent.click(screen.getByRole('button', { name: /Tutor Mode/i }));
    expect(screen.getByText('TUTOR MODE • Assigned Only')).toBeInTheDocument();
    expect(document.documentElement.getAttribute('data-mode')).toBe('tutor');

    fireEvent.click(screen.getByRole('button', { name: /Admin Mode/i }));
    expect(screen.getByText('ADMIN MODE • Centre-Wide')).toBeInTheDocument();

    // 5. Open Centre Settings & verify sessions + audit trail render
    fireEvent.click(screen.getByRole('button', { name: /Centre Settings & Sessions/i }));
    await waitFor(() => {
      expect(screen.getByText('LOGIN_SUCCEEDED')).toBeInTheDocument();
    });
    expect(screen.getByText('Active Sessions (1)')).toBeInTheDocument();

    // 6. Sign out returns to AuthPortal
    fireEvent.click(screen.getByRole('button', { name: /Sign Out$/i }));
    await waitFor(() => {
      expect(screen.getByText('Sign in to your centre')).toBeInTheDocument();
    });
  });

  it('displays ProblemDetail error banner when login fails', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.endsWith('/api/v1/system/health')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: 'UP',
              service: 'tutorflow-backend',
              profile: 'dev',
              utcTimestamp: '2026-12-08T12:00:00Z',
            }),
        } as Response;
      }
      return {
        ok: false,
        status: 401,
        headers: new Headers({ 'X-Request-Id': 'corr-401' }),
        json: async () => ({
          status: 401,
          errorCode: 'UNAUTHORIZED',
          detail: 'Invalid email or password.',
          correlationId: 'corr-401',
        }),
      } as Response;
    });

    render(<App />);
    fireEvent.change(screen.getByLabelText(/Email address/i), { target: { value: 'wrong@apex.in' } });
    fireEvent.change(screen.getByLabelText(/Password/i), { target: { value: 'Wrong1234' } });
    fireEvent.click(screen.getByRole('button', { name: /^Sign In$/i }));

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent('Invalid email or password.');
    });
  });

  it('supports Students & Guardians directory, consolidated profile tabs, archive, and rejoin flows', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));
    let currentStatus = 'ACTIVE';

    const buildStudent = () => ({
      id: '55555555-5555-5555-5555-555555555555',
      fullName: 'Aarav Patel',
      admissionNumber: 'ADM-2026-001',
      schoolName: 'National Public School',
      grade: 'Grade 10',
      subjects: ['Mathematics', 'Physics'],
      joiningDate: '2026-12-01',
      dateOfBirth: '2011-05-10',
      status: currentStatus,
      createdAt: '2026-12-01T10:00:00Z',
      updatedAt: '2026-12-08T10:00:00Z',
      guardians: [
        {
          guardianId: '66666666-6666-6666-6666-666666666666',
          fullName: 'Priya Patel',
          relationship: 'MOTHER',
          primaryPhone: '+919876543210',
          whatsappEnabled: true,
          consentStatus: 'OPTED_IN',
          consentUpdatedAt: '2026-12-01T10:00:00Z',
          consentSource: 'ADMISSION_FORM',
          primaryContact: true,
          receivesNotifications: true,
          totalLinkedStudents: 2,
        },
      ],
    });

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              user: MOCK_SESSION.user,
              centre: MOCK_CENTRE,
              sessionId: MOCK_SESSION.sessionId,
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/dashboard/admin')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD) } as Response;
      }

      if (url.endsWith('/api/v1/system/health')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: 'UP',
              service: 'tutorflow-backend',
              profile: 'dev',
              utcTimestamp: '2026-12-08T12:00:00Z',
            }),
        } as Response;
      }

      if (url.includes('/api/v1/students?') && !url.includes('/profile')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [buildStudent()],
              page: 0,
              size: 50,
              totalElements: 1,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }

      if (url.includes('/api/v1/guardians?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [
                {
                  id: '66666666-6666-6666-6666-666666666666',
                  fullName: 'Priya Patel',
                  primaryPhone: '+919876543210',
                  whatsappEnabled: true,
                  consentStatus: 'OPTED_IN',
                  preferredLanguage: 'en',
                  status: 'ACTIVE',
                  createdAt: '2026-12-01T10:00:00Z',
                  updatedAt: '2026-12-01T10:00:00Z',
                  students: [
                    {
                      studentId: '55555555-5555-5555-5555-555555555555',
                      fullName: 'Aarav Patel',
                      admissionNumber: 'ADM-2026-001',
                      grade: 'Grade 10',
                      status: currentStatus,
                      relationship: 'MOTHER',
                      primaryContact: true,
                      receivesNotifications: true,
                    },
                  ],
                },
              ],
              page: 0,
              size: 50,
              totalElements: 1,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/students/55555555-5555-5555-5555-555555555555/profile')) {
        const student = buildStudent();
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              student,
              guardians: student.guardians,
              lifecycleHistory: [
                {
                  id: '77777777-7777-7777-7777-777777777777',
                  action: currentStatus === 'ARCHIVED' ? 'STUDENT_ARCHIVED' : 'STUDENT_CREATED',
                  entityType: 'STUDENT',
                  entityId: student.id,
                  createdAt: '2026-12-08T12:00:00Z',
                },
              ],
              batches: { sprintTarget: 'Sprint 3', items: [] },
              attendance: {
                sprintTarget: 'Sprint 5',
                totalSessions: 0,
                presentCount: 0,
                absentCount: 0,
                lateCount: 0,
                leaveCount: 0,
                records: [],
              },
              fees: {
                sprintTarget: 'Sprint 7',
                currencyCode: 'INR',
                totalBilled: 0,
                totalPaid: 0,
                outstandingBalance: 0,
                invoices: [],
              },
              academics: { sprintTarget: 'Sprint 9', testsCount: 0, results: [], remarks: [] },
              communications: { sprintTarget: 'Sprint 6', notificationsCount: 0, messages: [] },
            }),
        } as Response;
      }

      if (url.endsWith('/archive')) {
        currentStatus = 'ARCHIVED';
        return { ok: true, status: 200, text: async () => JSON.stringify(buildStudent()) } as Response;
      }

      if (url.endsWith('/rejoin')) {
        currentStatus = 'ACTIVE';
        return { ok: true, status: 200, text: async () => JSON.stringify(buildStudent()) } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 2 test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Students & Guardians/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Students & Guardians/i }));

    await waitFor(() => {
      expect(screen.getByText('Aarav Patel')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /View Profile/i }));

    await waitFor(() => {
      expect(screen.getByText('Siblings Linked (2)')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('tab', { name: /Fees & Payments/i }));
    expect(screen.getByText(/Fee & Payment History/i)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /^Archive$/i }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Rejoin Student/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Rejoin Student/i }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^Archive$/i })).toBeInTheDocument();
    });
  });

  it('supports Batches & Timetable management, weekly schedule creation, and deterministic session generation', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    const batchA = {
      id: '88888888-8888-8888-8888-888888888888',
      name: 'Grade 10 Evening Maths',
      code: 'G10-MTH',
      subjects: ['Mathematics'],
      grade: 'Grade 10',
      capacity: 25,
      assignedTutor: {
        id: '99999999-9999-9999-9999-999999999999',
        fullName: 'Prof. Arvind Rao',
        email: 'arvind@apex.in',
        status: 'ACTIVE',
      },
      defaultRoom: 'Room 101',
      status: 'ACTIVE',
      activeEnrollmentCount: 1,
      createdAt: '2026-12-01T10:00:00Z',
      updatedAt: '2026-12-08T10:00:00Z',
    };

    const schedules: Array<Record<string, unknown>> = [];
    const sessions: Array<Record<string, unknown>> = [];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              user: MOCK_SESSION.user,
              centre: MOCK_CENTRE,
              sessionId: MOCK_SESSION.sessionId,
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/dashboard/admin')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD) } as Response;
      }

      if (url.endsWith('/api/v1/system/health')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ status: 'UP', service: 'tutorflow-backend', profile: 'dev', utcTimestamp: '2026-12-08T12:00:00Z' }),
        } as Response;
      }

      if (url.includes('/api/v1/batches?') && method === 'GET') {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [batchA],
              page: 0,
              size: 50,
              totalElements: 1,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }

      if (url.endsWith(`/api/v1/batches/${batchA.id}`) && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(batchA) } as Response;
      }

      if (url.endsWith('/api/v1/tutors')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify([{ ...batchA.assignedTutor, subjects: ['Mathematics'], createdAt: '2026-12-01T10:00:00Z' }]),
        } as Response;
      }

      if (url.endsWith('/api/v1/holidays')) {
        return { ok: true, status: 200, text: async () => JSON.stringify([]) } as Response;
      }

      if (url.includes('/api/v1/class-sessions?')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(sessions) } as Response;
      }

      if (url.endsWith(`/api/v1/batches/${batchA.id}/enrollments`)) {
        return { ok: true, status: 200, text: async () => JSON.stringify([]) } as Response;
      }

      if (url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [],
              page: 0,
              size: 100,
              totalElements: 0,
              totalPages: 0,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }

      if (url.endsWith(`/api/v1/batches/${batchA.id}/schedules`) && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(schedules) } as Response;
      }

      if (url.endsWith(`/api/v1/batches/${batchA.id}/schedules`) && method === 'POST') {
        const nextSched = {
          id: 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
          batchId: batchA.id,
          dayOfWeek: 'MONDAY',
          startTime: '17:00:00',
          endTime: '18:30:00',
          spansNextDay: false,
          effectiveFrom: '2026-12-08',
          room: 'Room 101',
          active: true,
        };
        schedules.push(nextSched);
        return { ok: true, status: 201, text: async () => JSON.stringify(nextSched) } as Response;
      }

      if (url.endsWith(`/api/v1/batches/${batchA.id}/sessions/generate`) && method === 'POST') {
        const genSess = {
          id: 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb',
          batchId: batchA.id,
          batchName: batchA.name,
          sessionDate: '2026-12-14',
          startsAt: '2026-12-14T11:30:00Z',
          endsAt: '2026-12-14T13:00:00Z',
          timezone: 'Asia/Kolkata',
          room: 'Room 101',
          sessionType: 'RECURRING',
          status: 'SCHEDULED',
          hasAttendance: false,
        };
        sessions.push(genSess);
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              batchId: batchA.id,
              fromDate: '2026-12-08',
              toDate: '2027-01-05',
              createdCount: 1,
              alreadyExistingCount: 0,
              skippedHolidayCount: 0,
              sessions: [genSess],
            }),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 3 test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Batches & Timetable/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Batches & Timetable/i }));

    await waitFor(() => {
      expect(screen.getByText('Grade 10 Evening Maths')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Manage Batch & Timetable/i }));

    await waitFor(() => {
      expect(screen.getByRole('tab', { name: /Weekly Timetable/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('tab', { name: /Weekly Timetable/i }));
    fireEvent.click(screen.getByRole('button', { name: /Add Slot/i }));

    await waitFor(() => {
      expect(screen.getByText(/Recurring schedule slot added/i)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Generate Class Sessions/i }));
    await waitFor(() => {
      expect(screen.getByText(/Generated 1 sessions/i)).toBeInTheDocument();
    });
  });

  it('supports Admin Tutors & Access management and 9-group permission delegation', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    let accounts: Array<{
      userId: string;
      tutorProfileId: string | null;
      fullName: string;
      email: string;
      phone?: string;
      userStatus: string;
      membershipStatus: string;
      owner: boolean;
      tutorStatus: string | null;
      subjects: string[];
      roles: string[];
      permissions: string[];
      availableModes: ('ADMIN' | 'TUTOR')[];
      permissionOverrides: Array<{ permissionCode: string; effect: 'GRANT' | 'REVOKE' }>;
      assignedBatches: Array<{ batchId: string; name: string; grade: string; status: string; activeEnrollmentCount: number }>;
      pendingSessionCount: number;
      joinedAt: string;
    }> = [
      {
        userId: MOCK_SESSION.user.id,
        tutorProfileId: null,
        fullName: 'Meera Sharma',
        email: 'meera@apex.in',
        phone: '+91 9876543210',
        userStatus: 'ACTIVE',
        membershipStatus: 'ACTIVE',
        owner: true,
        tutorStatus: null,
        subjects: [],
        roles: ['CENTRE_ADMIN'],
        permissions: MOCK_SESSION.user.permissions,
        availableModes: ['ADMIN', 'TUTOR'],
        permissionOverrides: [],
        assignedBatches: [],
        pendingSessionCount: 0,
        joinedAt: '2026-12-01T10:00:00Z',
      },
      {
        userId: 'aaaa1111-1111-1111-1111-111111111111',
        tutorProfileId: '99999999-9999-9999-9999-999999999999',
        fullName: 'Ravi Verma',
        email: 'ravi@apex.in',
        userStatus: 'ACTIVE',
        membershipStatus: 'ACTIVE',
        owner: false,
        tutorStatus: 'ACTIVE',
        subjects: ['Physics'],
        roles: ['TUTOR'],
        permissions: ['CENTRE_VIEW', 'STUDENT_VIEW_ASSIGNED', 'BATCH_VIEW_ASSIGNED', 'ATTENDANCE_MARK'],
        availableModes: ['TUTOR'],
        permissionOverrides: [],
        assignedBatches: [],
        pendingSessionCount: 0,
        joinedAt: '2026-12-02T10:00:00Z',
      },
    ];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ user: MOCK_SESSION.user, centre: MOCK_CENTRE, sessionId: MOCK_SESSION.sessionId }),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD) } as Response;
      }
      if (url.endsWith('/api/v1/system/health')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ status: 'UP', service: 'tutorflow-backend', profile: 'dev', utcTimestamp: '2026-12-08T12:00:00Z' }),
        } as Response;
      }
      if (url.endsWith('/api/v1/centre/tutors') && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(accounts) } as Response;
      }
      if (url.endsWith('/api/v1/centre/permissions')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              groups: [
                {
                  group: 'STUDENT',
                  permissions: [
                    { code: 'STUDENT_REGISTER', permissionGroup: 'STUDENT', description: 'Register or edit students' },
                    { code: 'STUDENT_VIEW_ASSIGNED', permissionGroup: 'STUDENT', description: 'View assigned students' },
                  ],
                },
                {
                  group: 'ATTENDANCE',
                  permissions: [
                    { code: 'ATTENDANCE_MARK', permissionGroup: 'ATTENDANCE', description: 'Mark class attendance' },
                  ],
                },
              ],
              roles: [
                { code: 'CENTRE_ADMIN', name: 'Centre Admin', permissions: ['STUDENT_REGISTER', 'STUDENT_VIEW_ASSIGNED', 'ATTENDANCE_MARK'] },
                { code: 'TUTOR', name: 'Tutor', permissions: ['STUDENT_VIEW_ASSIGNED', 'ATTENDANCE_MARK'] },
              ],
            }),
        } as Response;
      }
      if (url.includes('/api/v1/batches?')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ items: [], page: 0, size: 100, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false }),
        } as Response;
      }
      if (url.endsWith('/api/v1/centre/tutors/aaaa1111-1111-1111-1111-111111111111/permissions') && method === 'PUT') {
        accounts = accounts.map((a) =>
          a.userId === 'aaaa1111-1111-1111-1111-111111111111'
            ? {
                ...a,
                permissionOverrides: [{ permissionCode: 'STUDENT_REGISTER', effect: 'GRANT' }],
                permissions: [...a.permissions, 'STUDENT_REGISTER'],
              }
            : a
        );
        return { ok: true, status: 200, text: async () => JSON.stringify(accounts[1]) } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 4 Admin test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText(/Apex Science Academy — Admin Control Center/i)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Tutors & Access/i }));

    await waitFor(() => {
      expect(screen.getByText('Ravi Verma')).toBeInTheDocument();
    });

    const permissionButtons = screen.getAllByRole('button', { name: /Permissions/i });
    fireEvent.click(permissionButtons[1]);

    await waitFor(() => {
      expect(screen.getByText(/Roles & 9-Group Granular Permissions — Ravi Verma/i)).toBeInTheDocument();
    });

    fireEvent.change(screen.getByLabelText('Permission STUDENT_REGISTER'), { target: { value: 'GRANT' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Access Policy/i }));

    await waitFor(() => {
      expect(screen.getByText(/Updated roles & permissions for Ravi Verma/i)).toBeInTheDocument();
    });
  });

  it('locks dedicated Tutor user to Cerulean Tutor Mode and surfaces delegated STUDENT_REGISTER', async () => {
    const tutorSession = {
      ...MOCK_SESSION,
      user: {
        ...MOCK_SESSION.user,
        id: 'aaaa1111-1111-1111-1111-111111111111',
        fullName: 'Ravi Verma',
        email: 'ravi@apex.in',
        owner: false,
        roles: ['TUTOR'],
        permissions: [
          'CENTRE_VIEW',
          'STUDENT_VIEW_ASSIGNED',
          'STUDENT_REGISTER',
          'BATCH_VIEW_ASSIGNED',
          'ATTENDANCE_MARK',
        ],
        availableModes: ['TUTOR'],
      },
    };
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(tutorSession));

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ user: tutorSession.user, centre: MOCK_CENTRE, sessionId: MOCK_SESSION.sessionId }),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/tutor')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_TUTOR_DASHBOARD) } as Response;
      }
      if (url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false }),
        } as Response;
      }
      if (url.includes('/api/v1/guardians?')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false }),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 4 Tutor test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText('Tutor Mode Locked')).toBeInTheDocument();
      expect(screen.getByText(/Grade 10 Physics Batch/i)).toBeInTheDocument();
    });
    expect(screen.queryByRole('button', { name: /Admin Mode/i })).not.toBeInTheDocument();
    expect(screen.getByText('TUTOR MODE • Assigned Only')).toBeInTheDocument();
    expect(screen.getByText('Register Students')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /View My Students/i }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Register Student/i })).toBeInTheDocument();
    });
  });

  it('supports Sprint 5 bulk confirmation safeguard, session finalization, and audited attendance correction UI', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    const sessionRow = {
      id: 'cccc1111-1111-1111-1111-111111111111',
      batchId: '88888888-8888-8888-8888-888888888888',
      batchName: 'Grade 10 Evening Maths',
      sessionDate: new Date().toISOString().slice(0, 10),
      startsAt: '2026-12-08T11:30:00Z',
      endsAt: '2026-12-08T13:00:00Z',
      timezone: 'Asia/Kolkata',
      room: 'Room 101',
      sessionType: 'RECURRING',
      status: 'SCHEDULED',
      hasAttendance: false,
      attendanceFinalized: false,
      attendanceVersion: 0,
    };

    let finalized = false;
    let studentStatus = 'PRESENT';
    const corrections: Array<Record<string, unknown>> = [];

    const buildSheet = () => ({
      session: { ...sessionRow, hasAttendance: finalized, attendanceFinalized: finalized, status: finalized ? 'COMPLETED' : 'SCHEDULED' },
      attendanceLatePolicy: 'COUNT_AS_PRESENT',
      attendanceLeavePolicy: 'EXCLUDE_FROM_ABSENCE',
      attendanceVersion: finalized ? 1 : 0,
      finalized,
      finalizedAt: finalized ? '2026-12-08T13:10:00Z' : null,
      canMark: !finalized,
      canCorrect: finalized,
      eligibleCount: 2,
      presentCount: finalized ? (studentStatus === 'PRESENT' ? 2 : 1) : 0,
      absentCount: finalized && studentStatus === 'ABSENT' ? 1 : 0,
      lateCount: 0,
      leaveCount: 0,
      unmarkedCount: finalized ? 0 : 2,
      absentOutboxQueuedCount: finalized && studentStatus === 'ABSENT' ? 1 : 0,
      rows: [
        {
          recordId: finalized ? 'rec-1111' : null,
          studentId: 'stud-1',
          fullName: 'Aarav Patel',
          admissionNumber: 'ADM-001',
          grade: 'Grade 10',
          enrolledFrom: '2026-12-01',
          status: finalized ? 'PRESENT' : null,
          finalized,
          version: 0,
        },
        {
          recordId: finalized ? 'rec-2222' : null,
          studentId: 'stud-2',
          fullName: 'Diya Sen',
          admissionNumber: 'ADM-002',
          grade: 'Grade 10',
          enrolledFrom: '2026-12-01',
          status: finalized ? studentStatus : null,
          finalized,
          version: 0,
        },
      ],
      corrections,
    });

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ user: MOCK_SESSION.user, centre: MOCK_CENTRE, sessionId: MOCK_SESSION.sessionId }),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD) } as Response;
      }
      if (url.endsWith('/api/v1/system/health')) {
        return { ok: true, status: 200, text: async () => JSON.stringify({ status: 'UP', service: 'tutorflow-backend', profile: 'dev', utcTimestamp: '2026-12-08T12:00:00Z' }) } as Response;
      }
      if (url.includes('/api/v1/class-sessions?')) {
        return { ok: true, status: 200, text: async () => JSON.stringify([buildSheet().session]) } as Response;
      }
      if (url.endsWith(`/api/v1/attendance/sessions/${sessionRow.id}`) && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(buildSheet()) } as Response;
      }
      if (url.endsWith(`/api/v1/attendance/sessions/${sessionRow.id}/finalize`) && method === 'POST') {
        finalized = true;
        studentStatus = 'ABSENT';
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              classSessionId: sessionRow.id,
              finalized: true,
              attendanceVersion: 1,
              savedAt: '2026-12-08T13:10:00Z',
              totalProcessed: 2,
              presentCount: 1,
              absentCount: 1,
              lateCount: 0,
              leaveCount: 0,
              absentOutboxEventsQueued: 1,
              sheet: buildSheet(),
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/attendance/records/rec-2222/correct') && method === 'POST') {
        studentStatus = 'PRESENT';
        const corr = {
          id: 'corr-1',
          attendanceRecordId: 'rec-2222',
          classSessionId: sessionRow.id,
          studentId: 'stud-2',
          studentName: 'Diya Sen',
          oldStatus: 'ABSENT',
          newStatus: 'PRESENT',
          reason: 'Entered late with excuse',
          alertSuperseded: true,
          correctedAt: '2026-12-08T13:12:00Z',
        };
        corrections.push(corr);
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              record: { id: 'rec-2222', status: 'PRESENT', finalized: true, version: 1 },
              correction: corr,
              outboxNotificationQueued: false,
              alertSuperseded: true,
            }),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 5 test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^Attendance\s+S5$/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /^Attendance\s+S5$/i }));

    await waitFor(() => {
      expect(screen.getByText('Aarav Patel')).toBeInTheDocument();
    });

    // Bulk mark safeguard confirmation
    fireEvent.click(screen.getByRole('button', { name: /Mark All Present/i }));
    expect(screen.getByRole('button', { name: /Confirm Bulk Present/i })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Confirm Bulk Present/i }));

    // Finalize attendance
    fireEvent.click(screen.getByRole('button', { name: /Finalize Attendance/i }));
    await waitFor(() => {
      expect(screen.getByText(/Queued 1 absent outbox notification event/i)).toBeInTheDocument();
    });

    // Post-finalization audited correction
    const correctBtns = screen.getAllByRole('button', { name: /Correct Record/i });
    fireEvent.click(correctBtns[1]);
    fireEvent.change(screen.getByLabelText(/Audit Reason/i), { target: { value: 'Entered late with excuse' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Audited Correction/i }));

    await waitFor(() => {
      expect(screen.getByText('ALERT SUPERSEDED')).toBeInTheDocument();
      expect(screen.getByText(/Reason: Entered late with excuse/i)).toBeInTheDocument();
    });
  });

  it('supports Sprint 6 WhatsApp Logs filters, manual queue dispatch, retry, and template approval', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    let whatsappEnabled = false;
    let notifStatus: 'DELIVERED' | 'FAILED' | 'QUEUED' = 'FAILED';
    let failureCode: string | null = 'NO_CONSENT';
    let failureReason: string | null = 'Guardian consent status is NOT_ASKED.';
    let templateStatus: 'DRAFT' | 'APPROVED' = 'DRAFT';

    const buildNotificationList = () => {
      const items = [
        {
          id: 'notif-1',
          templateId: 'tpl-1',
          studentId: 'stud-1',
          studentName: 'Aarav Patel',
          guardianId: 'guard-1',
          guardianName: 'Priya Patel',
          attendanceRecordId: 'att-1',
          classSessionId: 'sess-1',
          channel: 'WHATSAPP',
          eventType: 'ATTENDANCE_ABSENT_FINALIZED',
          recipientPhone: '+919876543210',
          templateName: 'tutorflow_absent_alert',
          languageCode: 'en',
          templateParams: ['Aarav Patel', 'Grade 10 Physics', '2026-12-08', 'Apex Science Academy'],
          renderedMessage: 'Hello, Aarav Patel was marked absent for Grade 10 Physics on 2026-12-08 (Apex Science Academy).',
          status: notifStatus,
          failureCode,
          failureReason,
          retryCount: notifStatus === 'FAILED' ? 1 : 2,
          maxRetries: 3,
          nextAttemptAt: null,
          providerMessageId: notifStatus === 'DELIVERED' ? 'wamid.s6.1' : null,
          sentAt: notifStatus === 'DELIVERED' ? '2026-12-08T13:15:00Z' : null,
          deliveredAt: notifStatus === 'DELIVERED' ? '2026-12-08T13:15:05Z' : null,
          readAt: null,
          cancelledAt: null,
          createdAt: '2026-12-08T13:10:00Z',
          attempts: [],
        },
      ];
      return {
        whatsappEnabled,
        counts: {
          pending: 0,
          queued: notifStatus === 'QUEUED' ? 1 : 0,
          sent: 0,
          delivered: notifStatus === 'DELIVERED' ? 1 : 0,
          read: 0,
          failed: notifStatus === 'FAILED' ? 1 : 0,
          cancelled: 0,
        },
        items,
        page: 0,
        size: 15,
        totalElements: items.length,
        totalPages: 1,
        hasNext: false,
        hasPrevious: false,
      };
    };

    const buildTemplates = () => [
      {
        id: 'tpl-1',
        code: 'ABSENT_ALERT_V1',
        name: 'Absent Attendance Alert',
        providerTemplateName: 'tutorflow_absent_alert',
        languageCode: 'en',
        eventType: 'ATTENDANCE_ABSENT_FINALIZED',
        bodyTemplate: 'Hello, {{1}} was marked absent for {{2}} on {{3}} ({{4}}).',
        approvalStatus: 'APPROVED',
        active: true,
        createdAt: '2026-12-08T10:00:00Z',
        updatedAt: '2026-12-08T10:00:00Z',
      },
      {
        id: 'tpl-2',
        code: 'ABSENT_ALERT_HI',
        name: 'Hindi Absent Alert',
        providerTemplateName: 'tutorflow_absent_alert_hi',
        languageCode: 'hi',
        eventType: 'ATTENDANCE_ABSENT_FINALIZED',
        bodyTemplate: 'Namaste, {{1}} absent on {{3}}.',
        approvalStatus: templateStatus,
        active: true,
        createdAt: '2026-12-08T10:05:00Z',
        updatedAt: '2026-12-08T10:05:00Z',
      },
    ];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              user: MOCK_SESSION.user,
              centre: { ...MOCK_CENTRE, whatsappEnabled },
              sessionId: MOCK_SESSION.sessionId,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD),
        } as Response;
      }
      if (url.includes('/api/v1/notifications/templates/') && method === 'PATCH') {
        templateStatus = 'APPROVED';
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(buildTemplates()[1]),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/templates')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(buildTemplates()),
        } as Response;
      }
      if (url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [
                {
                  id: 'stud-1',
                  fullName: 'Aarav Nair',
                  admissionNumber: 'ADM-1',
                  grade: 'Grade 10',
                  subjects: ['Physics'],
                  joiningDate: '2026-12-01',
                  status: 'ACTIVE',
                  createdAt: '2026-12-01T00:00:00Z',
                  updatedAt: '2026-12-01T00:00:00Z',
                  guardians: [
                    {
                      guardianId: 'g-1',
                      fullName: 'Priya Nair',
                      relationship: 'MOTHER',
                      primaryPhone: '+919811100001',
                      whatsappEnabled: true,
                      whatsappNumber: '+919811100001',
                      consentStatus: 'OPTED_IN',
                      primaryContact: true,
                      receivesNotifications: true,
                      totalLinkedStudents: 1,
                    },
                  ],
                },
                {
                  id: 'stud-2',
                  fullName: 'Superson',
                  admissionNumber: 'ADM-2',
                  grade: 'Grade 10',
                  subjects: ['Physics'],
                  joiningDate: '2026-12-01',
                  status: 'ACTIVE',
                  createdAt: '2026-12-01T00:00:00Z',
                  updatedAt: '2026-12-01T00:00:00Z',
                  guardians: [
                    {
                      guardianId: 'g-2',
                      fullName: 'SUBARSHAN',
                      relationship: 'FATHER',
                      primaryPhone: '8610669887',
                      whatsappEnabled: true,
                      whatsappNumber: '8610669887',
                      consentStatus: 'OPTED_IN',
                      primaryContact: true,
                      receivesNotifications: true,
                      totalLinkedStudents: 1,
                    },
                  ],
                },
              ],
              page: 0,
              size: 100,
              totalElements: 2,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/queue-students') && method === 'POST') {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              requestedCount: 2,
              queuedCount: 2,
              failedCount: 0,
              cancelledCount: 0,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/dispatch-now') && method === 'POST') {
        whatsappEnabled = true;
        notifStatus = 'DELIVERED';
        failureCode = null;
        failureReason = null;
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              outboxEventsProcessed: 1,
              notificationsCreated: 1,
              deliveriesAttempted: 1,
              sentCount: 1,
              failedCount: 0,
              scheduledRetryCount: 0,
              cancelledCount: 0,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/notif-1/retry') && method === 'POST') {
        notifStatus = 'QUEUED';
        failureCode = null;
        failureReason = null;
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(buildNotificationList().items[0]),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/whatsapp/status')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: 'DISCONNECTED',
              bridgeEnabled: true,
              bridgeAvailable: true,
              deliveryMode: 'SANDBOX',
            }),
        } as Response;
      }
      if (url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [],
              page: 0,
              size: 100,
              totalElements: 0,
              totalPages: 0,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      if (url.includes('/api/v1/notifications?')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(buildNotificationList()),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 6 test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^WhatsApp Logs\s+S6$/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /^WhatsApp Logs\s+S6$/i }));

    await waitFor(() => {
      expect(screen.getByText(/WhatsApp automation is currently turned off/i)).toBeInTheDocument();
      expect(screen.getByText(/NO_CONSENT:/i)).toBeInTheDocument();
    });

    // Retry failed notification
    fireEvent.click(screen.getByRole('button', { name: /^Retry$/i }));
    await waitFor(() => {
      expect(screen.getByText(/Notification re-queued/i)).toBeInTheDocument();
    });

    // Approve Hindi draft template
    fireEvent.click(screen.getByRole('button', { name: /Approve Template/i }));
    await waitFor(() => {
      expect(screen.getByText(/Template approval status updated to APPROVED/i)).toBeInTheDocument();
    });

    // Dispatch queue manually
    fireEvent.click(screen.getByRole('button', { name: /Process Queue Now/i }));
    await waitFor(() => {
      expect(screen.getByText(/Queue processed: 1 outbox event\(s\), 1 sent/i)).toBeInTheDocument();
    });
  });

  it('connects WhatsApp number via QR, sends test message, enables automation, and dispatches queue', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    let qrStatus: 'DISCONNECTED' | 'QR_READY' | 'CONNECTED' = 'DISCONNECTED';
    let whatsappEnabled = false;

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              user: MOCK_SESSION.user,
              centre: { ...MOCK_CENTRE, whatsappEnabled },
              sessionId: MOCK_SESSION.sessionId,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD),
        } as Response;
      }
      if (url.endsWith('/api/v1/centre') && method === 'PATCH') {
        whatsappEnabled = true;
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ ...MOCK_CENTRE, whatsappEnabled: true }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/whatsapp/connect') && method === 'POST') {
        qrStatus = 'QR_READY';
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: 'QR_READY',
              qrCodeDataUrl: 'data:image/png;base64,FAKEQR',
              bridgeEnabled: true,
              bridgeAvailable: true,
              deliveryMode: 'SANDBOX',
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/whatsapp/status')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: qrStatus,
              phoneNumber: qrStatus === 'CONNECTED' ? '+919876500001' : null,
              displayName: qrStatus === 'CONNECTED' ? 'Beacon Academy' : null,
              qrCodeDataUrl: qrStatus === 'QR_READY' ? 'data:image/png;base64,FAKEQR' : null,
              bridgeEnabled: true,
              bridgeAvailable: true,
              deliveryMode: 'SANDBOX',
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/whatsapp/test-send') && method === 'POST') {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              sent: true,
              recipientPhone: '+919876543210',
              providerMessageId: 'waqr.ui.1',
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/whatsapp/disconnect') && method === 'POST') {
        qrStatus = 'DISCONNECTED';
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: 'DISCONNECTED',
              bridgeEnabled: true,
              bridgeAvailable: true,
              deliveryMode: 'SANDBOX',
            }),
        } as Response;
      }
      if (url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [
                {
                  id: 'stud-1',
                  fullName: 'Aarav Nair',
                  admissionNumber: 'ADM-1',
                  grade: 'Grade 10',
                  subjects: ['Physics'],
                  joiningDate: '2026-12-01',
                  status: 'ACTIVE',
                  createdAt: '2026-12-01T00:00:00Z',
                  updatedAt: '2026-12-01T00:00:00Z',
                  guardians: [
                    {
                      guardianId: 'g-1',
                      fullName: 'Priya Nair',
                      relationship: 'MOTHER',
                      primaryPhone: '+919811100001',
                      whatsappEnabled: true,
                      whatsappNumber: '+919811100001',
                      consentStatus: 'OPTED_IN',
                      primaryContact: true,
                      receivesNotifications: true,
                      totalLinkedStudents: 1,
                    },
                  ],
                },
                {
                  id: 'stud-2',
                  fullName: 'Superson',
                  admissionNumber: 'ADM-2',
                  grade: 'Grade 10',
                  subjects: ['Physics'],
                  joiningDate: '2026-12-01',
                  status: 'ACTIVE',
                  createdAt: '2026-12-01T00:00:00Z',
                  updatedAt: '2026-12-01T00:00:00Z',
                  guardians: [
                    {
                      guardianId: 'g-2',
                      fullName: 'SUBARSHAN',
                      relationship: 'FATHER',
                      primaryPhone: '8610669887',
                      whatsappEnabled: true,
                      whatsappNumber: '8610669887',
                      consentStatus: 'OPTED_IN',
                      primaryContact: true,
                      receivesNotifications: true,
                      totalLinkedStudents: 1,
                    },
                  ],
                },
              ],
              page: 0,
              size: 100,
              totalElements: 2,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/queue-students') && method === 'POST') {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              requestedCount: 2,
              queuedCount: 2,
              failedCount: 0,
              cancelledCount: 0,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/dispatch-now') && method === 'POST') {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              outboxEventsProcessed: 1,
              notificationsCreated: 1,
              deliveriesAttempted: 1,
              sentCount: 1,
              failedCount: 0,
              scheduledRetryCount: 0,
              cancelledCount: 0,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/notifications/templates')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify([]),
        } as Response;
      }
      if (url.includes('/api/v1/notifications?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              whatsappEnabled,
              counts: { pending: 0, queued: 0, sent: 1, delivered: 0, read: 0, failed: 0, cancelled: 0 },
              items: [],
              page: 0,
              size: 15,
              totalElements: 0,
              totalPages: 0,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in QR test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^WhatsApp Logs\s+S6$/i })).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: /^WhatsApp Logs\s+S6$/i }));

    await waitFor(() => {
      expect(screen.getByText(/WhatsApp Number Connection \(QR\)/i)).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /Connect WhatsApp \(QR\)/i })).toBeInTheDocument();
    });

    // Click Connect WhatsApp (QR) -> renders QR code image
    fireEvent.click(screen.getByRole('button', { name: /Connect WhatsApp \(QR\)/i }));
    await waitFor(() => {
      expect(screen.getByAltText('WhatsApp QR Code')).toBeInTheDocument();
    });

    // Simulate scan completing on bridge and user refreshing status
    qrStatus = 'CONNECTED';
    fireEvent.click(screen.getByRole('button', { name: /^Refresh$/i }));

    await waitFor(() => {
      expect(screen.getByText('+919876500001')).toBeInTheDocument();
      expect(screen.getByLabelText(/Test Recipient Phone/i)).toBeInTheDocument();
    });

    // Enable automation in one click
    fireEvent.click(screen.getByRole('button', { name: /Enable Automation/i }));
    await waitFor(() => {
      expect(screen.getByText(/WhatsApp automation enabled for this centre/i)).toBeInTheDocument();
    });

    // Send a direct test WhatsApp message
    fireEvent.change(screen.getByLabelText(/Test Recipient Phone/i), {
      target: { value: '+919876543210' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Send Test/i }));
    await waitFor(() => {
      expect(screen.getByText(/Test WhatsApp message sent to \+919876543210/i)).toBeInTheDocument();
    });

    // Queue separate messages for each ready student
    fireEvent.click(screen.getByRole('button', { name: /Select All Ready/i }));
    fireEvent.click(screen.getByRole('button', { name: /1\. Add to Queue \(2\)/i }));
    await waitFor(() => {
      expect(screen.getByText(/Queued 2 separate message\(s\) for 2 student\(s\)/i)).toBeInTheDocument();
    });

    // Process WhatsApp queue
    fireEvent.click(screen.getByRole('button', { name: /Process Queue Now/i }));
    await waitFor(() => {
      expect(screen.getByText(/Queue processed: 1 outbox event\(s\), 1 sent/i)).toBeInTheDocument();
    });

    // Disconnect QR session
    fireEvent.click(screen.getByRole('button', { name: /^Disconnect$/i }));
    await waitFor(() => {
      expect(screen.getByText(/WhatsApp QR number disconnected/i)).toBeInTheDocument();
    });
  });

  it('supports Sprint 7 monthly billing generation, offline payment receipt, adjustment waiver, and reconciliation UI', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    let generated = false;
    let paidAmount = 0;
    let waivedAmount = 0;
    const totalAmount = 3000;

    const currentInvoice = () => ({
      id: 'inv-1',
      studentId: 'stud-1',
      studentName: 'Aarav Patel',
      admissionNumber: 'ADM-001',
      invoiceNumber: 'INV-202612-0001',
      billingMonth: '2026-12',
      custom: false,
      issueDate: '2026-12-01',
      dueDate: '2026-12-10',
      originalDueDate: '2026-12-10',
      adjustedForHoliday: false,
      currencyCode: 'INR',
      subtotalAmount: 3000,
      discountAmount: 0,
      lateFeeAmount: 0,
      waivedAmount,
      totalAmount,
      paidAmount,
      refundedAmount: 0,
      balanceAmount: Math.max(0, totalAmount - paidAmount - waivedAmount),
      status:
        totalAmount - paidAmount - waivedAmount <= 0
          ? 'PAID'
          : paidAmount > 0
            ? 'PARTIALLY_PAID'
            : 'ISSUED',
      reminderStage: 'NONE',
      lastRemindedAt: null,
      notes: null,
      version: 0,
      items: [
        {
          id: 'ii-1',
          feeStructureId: 'fs-1',
          batchId: 'b-1',
          description: 'Grade 10 Maths — Monthly Tuition (2026-12-01 to 2026-12-31)',
          quantity: 1,
          unitAmount: 3000,
          discountAmount: 0,
          lineTotal: 3000,
        },
      ],
      adjustments:
        waivedAmount > 0
          ? [
              {
                id: 'adj-1',
                invoiceId: 'inv-1',
                paymentId: null,
                adjustmentType: 'WAIVER',
                amount: waivedAmount,
                reason: 'Need-based concession',
                createdAt: '2026-12-09T12:00:00Z',
              },
            ]
          : [],
    });

    const paymentsList: Array<Record<string, unknown>> = [];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({ user: MOCK_SESSION.user, centre: MOCK_CENTRE, sessionId: MOCK_SESSION.sessionId }),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD) } as Response;
      }
      if (url.includes('/api/v1/fees/invoices/generate-monthly') && method === 'POST') {
        generated = true;
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              billingMonth: '2026-12',
              eligibleStudentsEvaluated: 1,
              invoicesCreated: 1,
              skippedAlreadyBilled: 0,
              skippedNoApplicableFee: 0,
              totalAmountBilled: 3000,
              createdInvoices: [currentInvoice()],
            }),
        } as Response;
      }
      if (url.includes('/api/v1/fees/invoices?')) {
        const items = generated ? [currentInvoice()] : [];
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items,
              page: 0,
              size: 25,
              totalElements: items.length,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/fees/payments') && method === 'POST') {
        paidAmount += 2000;
        const payRow = {
          id: 'pay-1',
          studentId: 'stud-1',
          studentName: 'Aarav Patel',
          receiptNumber: 'RCPT-202612-0001',
          paymentMethod: 'UPI',
          referenceNumber: 'UTR-2000',
          amount: 2000,
          allocatedAmount: 2000,
          unallocatedAmount: 0,
          currencyCode: 'INR',
          paymentDate: '2026-12-09',
          receivedByName: 'Meera Sharma',
          verificationStatus: 'VERIFIED',
          createdAt: '2026-12-09T12:00:00Z',
          allocations: [{ id: 'pa-1', invoiceId: 'inv-1', invoiceNumber: 'INV-202612-0001', allocatedAmount: 2000, active: true }],
        };
        paymentsList.push(payRow);
        return { ok: true, status: 201, text: async () => JSON.stringify(payRow) } as Response;
      }
      if (url.includes('/api/v1/fees/payments?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: paymentsList,
              page: 0,
              size: 25,
              totalElements: paymentsList.length,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/fees/adjustments') && method === 'POST') {
        waivedAmount += 1000;
        return {
          ok: true,
          status: 201,
          text: async () =>
            JSON.stringify({
              id: 'adj-1',
              invoiceId: 'inv-1',
              paymentId: null,
              adjustmentType: 'WAIVER',
              amount: 1000,
              reason: 'Need-based concession',
              createdAt: '2026-12-09T12:05:00Z',
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/fees/reconciliation')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              currencyCode: 'INR',
              totalInvoices: generated ? 1 : 0,
              openInvoicesCount: generated && totalAmount - paidAmount - waivedAmount > 0 ? 1 : 0,
              overdueInvoicesCount: 0,
              totalBilled: generated ? 3000 : 0,
              totalDiscounts: 0,
              totalLateFees: 0,
              totalWaived: waivedAmount,
              totalVerifiedCollected: paidAmount,
              totalRefunded: 0,
              netCollected: paidAmount,
              totalOutstanding: generated ? Math.max(0, totalAmount - paidAmount - waivedAmount) : 0,
              pendingVerificationAmount: 0,
              overdueAmount: 0,
              reconciled: true,
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/fees/structures') || url.endsWith('/api/v1/fees/discounts') || url.endsWith('/api/v1/fees/reminders')) {
        return { ok: true, status: 200, text: async () => JSON.stringify([]) } as Response;
      }
      if (url.includes('/api/v1/batches?') || url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false }),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 7 test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^Fees & Payments\s+S7$/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /^Fees & Payments\s+S7$/i }));

    await waitFor(() => {
      expect(screen.getByText('RECONCILED')).toBeInTheDocument();
    });

    // Generate monthly invoices
    fireEvent.click(screen.getByRole('button', { name: /Generate Monthly Invoices/i }));
    await waitFor(() => {
      expect(screen.getByText('INV-202612-0001')).toBeInTheDocument();
    });

    // Record partial payment
    fireEvent.click(screen.getByRole('button', { name: /Record Payment/i }));
    fireEvent.change(screen.getByLabelText(/Payment Amount/i), { target: { value: '2000.00' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Payment Receipt/i }));
    await waitFor(() => {
      expect(screen.getByText(/Receipt RCPT-202612-0001 recorded/i)).toBeInTheDocument();
    });

    // Apply waiver adjustment for remaining 1000.00
    fireEvent.click(screen.getByRole('button', { name: /Adjust \/ Refund/i }));
    fireEvent.change(screen.getByLabelText(/Audit Reason/i), { target: { value: 'Need-based concession' } });
    fireEvent.click(screen.getByRole('button', { name: /Apply Adjustment/i }));
    await waitFor(() => {
      expect(screen.getByText(/Recorded WAIVER of INR 1000.00/i)).toBeInTheDocument();
    });
  });

  it('navigates to Sprint 8 Reports & Exports workspace, views Daily/Finance tabs, exports PDF, and queues async snapshot job', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    const jobsList: Array<{
      id: string;
      reportType: string;
      exportFormat: string;
      scope: string;
      status: string;
      errorMessage: null;
      rowCount: number;
      startedAt: string;
      completedAt: string;
      createdAt: string;
      parameters: Record<string, unknown>;
    }> = [];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/refresh') || url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_SESSION),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD),
        } as Response;
      }
      if (url.includes('/api/v1/batches?') || url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({ items: [], page: 0, size: 100, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false }),
        } as Response;
      }
      if (url.includes('/api/v1/reports/attendance/daily')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              date: '2026-12-09',
              timezone: 'Asia/Kolkata',
              scope: 'ALL',
              latePolicy: 'COUNT_PRESENT',
              leavePolicy: 'EXCLUDE',
              scheduledSessions: 2,
              finalizedSessions: 1,
              cancelledSessions: 0,
              totalEligible: 20,
              totalPresent: 17,
              totalAbsent: 2,
              totalLate: 0,
              totalLeave: 0,
              overallAttendanceRate: 85.0,
              notificationSummary: {
                totalAbsentAlerts: 2,
                sentCount: 1,
                deliveredCount: 1,
                readCount: 0,
                failedCount: 0,
                queuedCount: 0,
                cancelledCount: 0,
              },
              sessions: [
                {
                  sessionId: 'sess-r1',
                  batchId: 'batch-r1',
                  batchName: 'Grade 10 Math',
                  subject: 'Mathematics',
                  tutorName: 'Rohan Iyer',
                  startsAt: '2026-12-09T10:30:00Z',
                  endsAt: '2026-12-09T11:30:00Z',
                  sessionStatus: 'COMPLETED',
                  finalized: true,
                  eligibleCount: 20,
                  presentCount: 17,
                  absentCount: 2,
                  lateCount: 0,
                  leaveCount: 0,
                  unmarkedCount: 1,
                  attendanceRate: 85.0,
                  notifications: {
                    totalAbsentAlerts: 2,
                    sentCount: 1,
                    deliveredCount: 1,
                    readCount: 0,
                    failedCount: 0,
                    queuedCount: 0,
                    cancelledCount: 0,
                  },
                },
              ],
              batchBreakdown: [],
            }),
        } as Response;
      }
      if (url.includes('/api/v1/reports/finance')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              fromDate: '2026-12-01',
              toDate: '2026-12-09',
              timezone: 'Asia/Kolkata',
              currencyCode: 'INR',
              totalInvoices: 2,
              overdueInvoicesCount: 0,
              totalBilled: 4500,
              totalDiscounts: 500,
              totalLateFees: 0,
              totalWaived: 500,
              totalCollectedGross: 3000,
              totalRefunded: 0,
              netCollected: 3000,
              totalOutstanding: 1000,
              overdueAmount: 0,
              reconciled: true,
              collectionTrend: [],
              invoices: [],
            }),
        } as Response;
      }
      if (url.includes('/api/v1/reports/export')) {
        return {
          ok: true,
          status: 200,
          headers: new Headers({ 'Content-Disposition': 'attachment; filename="daily_attendance-report.pdf"' }),
          blob: async () => new Blob(['%PDF-1.4\n'], { type: 'application/pdf' }),
        } as unknown as Response;
      }
      if (url.endsWith('/api/v1/reports/jobs') && method === 'POST') {
        const job = {
          id: 'job-s8-1',
          reportType: 'FINANCE',
          exportFormat: 'XLSX',
          scope: 'ALL',
          status: 'COMPLETED',
          errorMessage: null,
          rowCount: 2,
          startedAt: '2026-12-09T12:00:00Z',
          completedAt: '2026-12-09T12:00:01Z',
          createdAt: '2026-12-09T12:00:00Z',
          parameters: {},
        };
        jobsList.push(job);
        return { ok: true, status: 202, text: async () => JSON.stringify(job) } as Response;
      }
      if (url.endsWith('/api/v1/reports/jobs') && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(jobsList) } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 8 test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^Reports & Exports\s+S8$/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /^Reports & Exports\s+S8$/i }));

    await waitFor(() => {
      expect(screen.getByText('Grade 10 Math')).toBeInTheDocument();
      expect(screen.getAllByText('85.0%').length).toBeGreaterThanOrEqual(1);
    });

    // Switch to Finance & Reconciliation tab and verify RECONCILED status
    fireEvent.click(screen.getByRole('tab', { name: /Finance & Reconciliation/i }));
    await waitFor(() => {
      expect(screen.getByText('RECONCILED')).toBeInTheDocument();
      expect(screen.getByText('INR 4500.00')).toBeInTheDocument();
    });

    // Trigger branded PDF export
    fireEvent.click(screen.getByRole('button', { name: /Download PDF/i }));
    await waitFor(() => {
      expect(screen.getByText(/Exported daily_attendance-report\.pdf|Exported finance-report\.pdf/i)).toBeInTheDocument();
    });

    // Queue async snapshot export job
    fireEvent.click(screen.getByRole('button', { name: /Queue Snapshot Job/i }));
    await waitFor(() => {
      expect(screen.getByText('Async Point-in-Time Snapshot Export Jobs')).toBeInTheDocument();
      expect(screen.getByText('COMPLETED')).toBeInTheDocument();
    });
  });

  it('supports Sprint 9 Academics workspace: creates tests, generates guarded AI draft, requires approval, and dispatches announcements/reminders', async () => {
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_SESSION));

    const testsList: Array<Record<string, unknown>> = [];
    const remarksList: Array<Record<string, unknown>> = [];
    const announcementsList: Array<Record<string, unknown>> = [];
    const remindersList: Array<Record<string, unknown>> = [];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      const method = init?.method ?? 'GET';

      if (url.endsWith('/api/v1/auth/me') || url.endsWith('/api/v1/auth/refresh')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_SESSION) } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD) } as Response;
      }
      if (url.includes('/api/v1/batches?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [{ id: 'batch-1', name: 'Grade 10 Physics', grade: 'Grade 10' }],
              page: 0,
              size: 100,
              totalElements: 1,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      if (url.includes('/api/v1/students?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              items: [{ id: 'stud-1', fullName: 'Aarav Patel', admissionNumber: 'ADM-001' }],
              page: 0,
              size: 100,
              totalElements: 1,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      if (url.includes('/enrollments?status=ACTIVE')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify([{ studentId: 'stud-1', studentName: 'Aarav Patel', admissionNumber: 'ADM-001' }]),
        } as Response;
      }
      if (url.includes('/api/v1/academics/tests') && method === 'GET' && !url.includes('/results') && !url.includes('/revisions')) {
        return { ok: true, status: 200, text: async () => JSON.stringify(testsList) } as Response;
      }
      if (url.endsWith('/api/v1/academics/tests') && method === 'POST') {
        const created = {
          id: 'test-1',
          batchId: 'batch-1',
          batchName: 'Grade 10 Physics',
          subjectId: 'sub-1',
          subjectName: 'Physics',
          title: 'Optics Assessment',
          testDate: '2026-12-09',
          maxMarks: 50,
          passingMarks: 20,
          gradingPolicy: 'PERCENTAGE',
          status: 'DRAFT',
          assignedTutorId: 'tut-1',
          cancelReason: null,
          recordedResultsCount: 0,
          passedCount: 0,
          classAveragePercentage: 0,
          version: 0,
          publishedAt: null,
          cancelledAt: null,
          createdAt: '2026-12-09T12:00:00Z',
        };
        testsList.push(created);
        return { ok: true, status: 201, text: async () => JSON.stringify(created) } as Response;
      }
      if (url.includes('/results') || url.includes('/revisions')) {
        return { ok: true, status: 200, text: async () => JSON.stringify([]) } as Response;
      }
      if (url.includes('/api/v1/academics/analytics')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              batchId: 'batch-1',
              publishedTestsCount: 1,
              totalAppearedEntries: 1,
              overallAveragePercentage: 88.0,
              passRatePercentage: 100.0,
              studentProgress: [
                {
                  studentId: 'stud-1',
                  fullName: 'Aarav Patel',
                  admissionNumber: 'ADM-001',
                  testsAppeared: 1,
                  testsAbsent: 0,
                  testsExempt: 0,
                  passedTests: 1,
                  averagePercentage: 88.0,
                  attendancePercentage: 100.0,
                  trendLabel: 'IMPROVING',
                  testHistory: [],
                },
              ],
            }),
        } as Response;
      }
      if (url.includes('/api/v1/academics/remarks') && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(remarksList) } as Response;
      }
      if (url.endsWith('/api/v1/academics/remarks/ai-draft') && method === 'POST') {
        const draft = {
          id: 'rem-ai-1',
          studentId: 'stud-1',
          studentName: 'Aarav Patel',
          batchId: 'batch-1',
          authorName: 'AI Academic Assistant',
          remarkText: 'AI Summary for Aarav Patel: Average score is 88.0% with 100.0% attendance.',
          aiGenerated: true,
          aiInsufficientData: false,
          aiDataPointsCount: 2,
          aiTrendFlag: 'ON_TRACK',
          uiDisclosureBadge: 'AI Draft • Review Required',
          approvalStatus: 'PENDING_REVIEW',
          approvedByName: null,
          approvedAt: null,
          rejectionReason: null,
          parentVisible: false,
          deliveredAt: null,
          version: 0,
          createdAt: '2026-12-09T12:10:00Z',
        };
        remarksList.push(draft);
        return { ok: true, status: 201, text: async () => JSON.stringify(draft) } as Response;
      }
      if (url.endsWith('/api/v1/academics/remarks/rem-ai-1/review') && method === 'POST') {
        const approved = {
          ...remarksList[0],
          approvalStatus: 'APPROVED',
          approvedByName: 'Meera Sharma',
          parentVisible: true,
        };
        remarksList[0] = approved;
        return { ok: true, status: 200, text: async () => JSON.stringify(approved) } as Response;
      }
      if (url.endsWith('/api/v1/announcements') && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(announcementsList) } as Response;
      }
      if (url.endsWith('/api/v1/announcements') && method === 'POST') {
        const createdAnn = {
          id: 'ann-1',
          title: 'Term Exam Notice',
          messageBody: 'Optics test starts Friday.',
          audienceScope: 'CENTRE_WIDE',
          batchId: null,
          batchName: null,
          category: 'TEST_ALERT',
          scheduledFor: '2026-12-09T12:20:00Z',
          status: 'DISPATCHED',
          dispatchedAt: '2026-12-09T12:20:00Z',
          totalTargeted: 3,
          sentCount: 1,
          skippedInactiveCount: 1,
          skippedOptOutCount: 1,
          failedCount: 0,
          recipients: [],
          createdAt: '2026-12-09T12:20:00Z',
        };
        announcementsList.push(createdAnn);
        return { ok: true, status: 201, text: async () => JSON.stringify(createdAnn) } as Response;
      }
      if (url.endsWith('/api/v1/announcements/reminders') && method === 'GET') {
        return { ok: true, status: 200, text: async () => JSON.stringify(remindersList) } as Response;
      }
      if (url.endsWith('/api/v1/announcements/reminders/evaluate') && method === 'POST') {
        const rem = {
          id: 'sr-1',
          reminderKind: 'TEST',
          referenceId: 'test-1',
          batchId: 'batch-1',
          studentId: null,
          targetDate: '2026-12-09',
          messageSummary: 'Upcoming test reminder',
          status: 'SENT',
          createdAt: '2026-12-09T12:25:00Z',
        };
        remindersList.push(rem);
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              evaluatedDate: '2026-12-09',
              testsReminded: 1,
              pendingAttendanceReminded: 0,
              upcomingClassesReminded: 0,
              unresolvedFeesReminded: 0,
              duplicatesSkipped: 0,
              reminders: [rem],
            }),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in Sprint 9 test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^Academics & AI\s+S9$/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /^Academics & AI\s+S9$/i }));

    // Create assessment test
    await waitFor(() => {
      expect(screen.getByLabelText(/Test Title/i)).toBeInTheDocument();
    });
    fireEvent.change(screen.getByLabelText(/Test Title/i), { target: { value: 'Optics Assessment' } });
    fireEvent.click(screen.getByRole('button', { name: /^Create Test$/i }));
    await waitFor(() => {
      expect(screen.getByText(/Created test "Optics Assessment"/i)).toBeInTheDocument();
    });

    // Generate guarded AI draft and verify Send to Parent stays disabled until human approval
    fireEvent.click(screen.getByRole('tab', { name: /Progress & AI Review/i }));
    await waitFor(() => {
      expect(screen.getByText('IMPROVING')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: /Generate AI Draft/i }));
    await waitFor(() => {
      expect(screen.getByText('AI Draft • Review Required')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /^Send to Parent$/i })).toBeDisabled();
    });

    fireEvent.click(screen.getByRole('button', { name: /Approve AI Summary/i }));
    await waitFor(() => {
      expect(screen.getByText('APPROVED')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /^Send to Parent$/i })).not.toBeDisabled();
    });

    // Announcements & multi-category reminders
    fireEvent.click(screen.getByRole('tab', { name: /Announcements & Reminders/i }));
    fireEvent.change(screen.getByLabelText(/Announcement Title/i), { target: { value: 'Term Exam Notice' } });
    fireEvent.change(screen.getByLabelText(/Announcement Message/i), { target: { value: 'Optics test starts Friday.' } });
    fireEvent.click(screen.getByRole('button', { name: /Dispatch Announcement/i }));
    await waitFor(() => {
      expect(screen.getByText(/1 sent, 1 inactive skipped, 1 opted-out skipped/i)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Evaluate & Send Reminders/i }));
    await waitFor(() => {
      expect(screen.getByText(/\[TEST\]/)).toBeInTheDocument();
    });
  });

  it('supports one-click Demo Login into the local dev workspace', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;

      if (url.endsWith('/api/v1/system/health')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              status: 'UP',
              service: 'tutorflow-backend',
              profile: 'dev',
              utcTimestamp: '2026-12-16T12:00:00Z',
            }),
        } as Response;
      }

      if (url.endsWith('/api/v1/dev/demo-login')) {
        const body = init?.body ? JSON.parse(String(init.body)) : {};
        expect(body.role).toBe('ADMIN');
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_SESSION),
        } as Response;
      }

      if (url.endsWith('/api/v1/dashboard/admin')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify(MOCK_ADMIN_DASHBOARD),
        } as Response;
      }

      throw new Error(`Unexpected fetch URL in Demo Login test: ${url}`);
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Demo Login \(Admin\)/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Demo Login \(Admin\)/i }));

    await waitFor(() => {
      expect(screen.getByText('ADMIN MODE • Centre-Wide')).toBeInTheDocument();
      expect(screen.getByText('Apex Science Academy • Asia/Kolkata')).toBeInTheDocument();
    });
  });
});

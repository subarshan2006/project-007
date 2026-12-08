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
    permissions: ['CENTRE_VIEW', 'CENTRE_MANAGE'],
    lastLoginAt: '2026-12-08T11:55:00Z',
  },
  centre: MOCK_CENTRE,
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
});

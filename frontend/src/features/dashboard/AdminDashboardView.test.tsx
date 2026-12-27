import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '../../shared/auth/AuthContext';
import { AdminDashboardView } from './AdminDashboardView';

const SESSION = {
  accessToken: 'jwt',
  refreshToken: 'ref',
  tokenType: 'Bearer',
  expiresInSeconds: 1800,
  accessTokenExpiresAt: '2026-12-27T18:00:00Z',
  sessionId: 'sess-1',
  user: {
    id: 'u1',
    email: 'admin@centre.in',
    fullName: 'Meera Admin',
    status: 'ACTIVE',
    emailVerified: true,
    owner: true,
    roles: ['CENTRE_ADMIN'],
    permissions: ['CENTRE_MANAGE'],
    availableModes: ['ADMIN'],
  },
  centre: {
    id: 'c1',
    code: 'apex',
    name: 'Apex Tuition Centre',
    ownerName: 'Meera Admin',
    contactEmail: 'admin@centre.in',
    phone: '+91 9876543210',
    address: 'Chennai',
    status: 'ACTIVE',
    timezone: 'Asia/Kolkata',
    currencyCode: 'INR',
    attendanceLatePolicy: 'COUNT_AS_PRESENT',
    whatsappEnabled: true,
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-01T00:00:00Z',
  },
};

describe('AdminDashboardView Real-Time KPIs & 6 Charts (Sprint U3)', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(SESSION));
  });

  it('renders live KPIs, 6 real-data charts, quick actions, and clickable navigation', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ user: SESSION.user, centre: SESSION.centre, sessionId: 'sess-1' }),
        } as Response;
      }
      if (url.endsWith('/api/v1/system/health')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ status: 'UP', service: 'tutorflow-backend', profile: 'dev', utcTimestamp: '2026-12-27T10:00:00Z' }),
        } as Response;
      }
      if (url.endsWith('/api/v1/dashboard/admin')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              centre: { id: 'c1', code: 'apex', name: 'Apex Tuition Centre', currencyCode: 'INR', timezone: 'Asia/Kolkata' },
              studentStats: { total: 42, active: 38, inactive: 2, archived: 2 },
              batchStats: { total: 4, active: 4, inactive: 0, unassignedActiveCount: 0, totalActiveEnrollments: 48 },
              tutorStats: { activeTutors: 3, todayClassesCount: 3, pendingAttendanceCount: 1 },
              todayClasses: [],
              upcomingClasses: [],
              unassignedBatches: [],
              hooks: {
                attendance: { sprintTag: 'Live', pendingAttendanceSessions: 1, todaySessionsTotal: 3, ready: true },
                fees: { sprintTag: 'Live', currencyCode: 'INR', pendingInvoicesCount: 5, overdueAmount: '4500.00', ready: true },
                notifications: { sprintTag: 'Live', queuedCount: 2, ready: true },
              },
              recentActivity: [],
              liveMetrics: {
                todayPresent: 32,
                todayAbsent: 3,
                todayLate: 2,
                todayLeave: 1,
                monthlyExpectedFees: '45000.00',
                monthlyCollectedFees: '36000.00',
                monthlyPendingFees: '9000.00',
                pendingDailyStudyCount: 2,
                upcomingExamsCount: 3,
                pendingParentCommunications: 2,
                failedWhatsAppCount: 1,
                recentAnnouncementsCount: 4,
                feeFollowUpsCount: 5,
                attendancePendingCount: 1,
              },
              charts: {
                attendanceTrend: [
                  { label: '26 Dec', presentRate: 90, presentCount: 27, totalCount: 30 },
                  { label: '27 Dec', presentRate: 91.4, presentCount: 32, totalCount: 35 },
                ],
                monthlyFeeCollection: [
                  { month: 'Nov 26', expected: 40000, collected: 38000 },
                  { month: 'Dec 26', expected: 45000, collected: 36000 },
                ],
                admissionTrend: [
                  { month: 'Nov 26', admissions: 4 },
                  { month: 'Dec 26', admissions: 6 },
                ],
                batchAttendance: [
                  { batchName: 'Grade 10 Maths', attendanceRate: 94.5, presentCount: 17, totalCount: 18 },
                ],
                dailyStudyCompletion: [
                  { label: '27 Dec', sessionsTotal: 3, updatesSubmitted: 1, completionRate: 33.3 },
                ],
                monthlyIncomeExpenses: [
                  { month: 'Dec 26', income: 36000, expenses: 0 },
                ],
              },
            }),
        } as Response;
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    const onNavigate = vi.fn();
    render(
      <AuthProvider>
        <AdminDashboardView onNavigate={onNavigate} />
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText('INR 45000.00')).toBeInTheDocument();
    });

    expect(screen.getByText('Attendance Trends (7 Days)')).toBeInTheDocument();
    expect(screen.getByText('Monthly Fee Collection')).toBeInTheDocument();
    expect(screen.getByText('Student Admission Trends')).toBeInTheDocument();
    expect(screen.getByText('Batch-Wise Attendance')).toBeInTheDocument();
    expect(screen.getByText('Daily Study Completion')).toBeInTheDocument();
    expect(screen.getByText('Monthly Income & Expenses')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Scan Study Sheet/i }));
    expect(onNavigate).toHaveBeenCalledWith('session-updates');

    fireEvent.click(screen.getByRole('button', { name: /Pending Fees/i }));
    expect(onNavigate).toHaveBeenCalledWith('fees');
  });
});

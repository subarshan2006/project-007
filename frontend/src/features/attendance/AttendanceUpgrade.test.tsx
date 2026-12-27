import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '../../shared/auth/AuthContext';
import { ModeProvider } from '../../shared/theme/ModeContext';
import { AttendanceWorkspaceView } from './AttendanceWorkspaceView';

const SESSION = {
  accessToken: 'jwt',
  refreshToken: 'ref',
  tokenType: 'Bearer',
  expiresInSeconds: 1800,
  accessTokenExpiresAt: '2026-12-27T18:00:00Z',
  sessionId: 'sess-1',
  user: {
    id: 'u1',
    email: 'tutor@centre.in',
    fullName: 'Ravi Tutor',
    status: 'ACTIVE',
    emailVerified: true,
    owner: false,
    roles: ['TUTOR'],
    permissions: ['ATTENDANCE_MARK', 'BATCH_VIEW_ASSIGNED'],
    availableModes: ['TUTOR'],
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

describe('Attendance Arrival/Departure & Roster Search (Sprint F2)', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(SESSION));
  });

  it('shows UNMARKED badge, filters roster by search, and submits arrival/departure times', async () => {
    const submittedBodies: Array<Record<string, unknown>> = [];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ user: SESSION.user, centre: SESSION.centre, sessionId: 'sess-1' }),
        } as Response;
      }
      if (url.includes('/api/v1/class-sessions')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify([
              {
                id: 'sess-1',
                batchId: 'b1',
                batchName: 'Grade 10 Maths',
                sessionDate: new Date().toISOString().slice(0, 10),
                startsAt: '2026-12-27T10:30:00Z',
                endsAt: '2026-12-27T12:00:00Z',
                status: 'SCHEDULED',
                sessionType: 'REGULAR',
                hasAttendance: false,
                attendanceFinalized: false,
              },
            ]),
        } as Response;
      }
      if (url.endsWith('/api/v1/attendance/sessions/sess-1')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              session: {
                id: 'sess-1',
                batchId: 'b1',
                batchName: 'Grade 10 Maths',
                sessionDate: '2026-12-27',
                status: 'SCHEDULED',
                sessionType: 'REGULAR',
                hasAttendance: false,
                attendanceFinalized: false,
              },
              attendanceLatePolicy: 'COUNT_AS_PRESENT',
              attendanceLeavePolicy: 'EXCLUDE_FROM_ABSENCE',
              attendanceVersion: 0,
              finalized: false,
              canMark: true,
              canCorrect: false,
              eligibleCount: 2,
              presentCount: 0,
              absentCount: 0,
              lateCount: 0,
              leaveCount: 0,
              unmarkedCount: 2,
              absentOutboxQueuedCount: 0,
              rows: [
                {
                  studentId: 'st1',
                  fullName: 'Subarshan',
                  admissionNumber: 'ST001',
                  grade: 'Grade 10',
                  enrolledFrom: '2026-12-01',
                  status: null,
                  finalized: false,
                },
                {
                  studentId: 'st2',
                  fullName: 'Superson',
                  admissionNumber: 'ST002',
                  grade: 'Grade 10',
                  enrolledFrom: '2026-12-01',
                  status: null,
                  finalized: false,
                },
              ],
              corrections: [],
            }),
        } as Response;
      }
      if (url.endsWith('/api/v1/attendance/sessions/sess-1/draft')) {
        submittedBodies.push(JSON.parse(String(init?.body)));
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              classSessionId: 'sess-1',
              finalized: false,
              attendanceVersion: 1,
              savedAt: '2026-12-27T11:00:00Z',
              totalProcessed: 1,
              presentCount: 1,
              absentCount: 0,
              lateCount: 0,
              leaveCount: 0,
              absentOutboxEventsQueued: 0,
              sheet: {
                session: { id: 'sess-1', batchId: 'b1', batchName: 'Grade 10 Maths', sessionDate: '2026-12-27', status: 'SCHEDULED', sessionType: 'REGULAR', hasAttendance: true, attendanceFinalized: false },
                attendanceLatePolicy: 'COUNT_AS_PRESENT',
                attendanceLeavePolicy: 'EXCLUDE_FROM_ABSENCE',
                attendanceVersion: 1,
                finalized: false,
                canMark: true,
                canCorrect: false,
                eligibleCount: 2,
                presentCount: 1,
                absentCount: 0,
                lateCount: 0,
                leaveCount: 0,
                unmarkedCount: 1,
                absentOutboxQueuedCount: 0,
                rows: [],
                corrections: [],
              },
            }),
        } as Response;
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    render(
      <AuthProvider>
        <ModeProvider>
          <AttendanceWorkspaceView />
        </ModeProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getAllByText('UNMARKED').length).toBe(2);
    });

    // Search student inside roster
    fireEvent.change(screen.getByLabelText('Search student in attendance sheet'), {
      target: { value: 'Subarshan' },
    });
    expect(screen.getByText('Subarshan')).toBeInTheDocument();
    expect(screen.queryByText('Superson')).not.toBeInTheDocument();

    // Mark PRESENT with arrival time & notify option
    fireEvent.click(screen.getByRole('checkbox', { name: /Send optional Arrival\/Departure WhatsApp updates/i }));
    fireEvent.click(screen.getByRole('button', { name: 'PRESENT' }));
    fireEvent.change(screen.getByLabelText('Arrival time for Subarshan'), { target: { value: '16:05' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save Draft' }));

    await waitFor(() => {
      expect(submittedBodies.length).toBe(1);
    });
    const entries = submittedBodies[0].entries as Array<Record<string, unknown>>;
    expect(entries[0].arrivalTime).toBe('16:05');
    expect(entries[0].notifyArrivalDeparture).toBe(true);
  });
});

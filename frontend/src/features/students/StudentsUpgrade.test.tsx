import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '../../shared/auth/AuthContext';
import { ModeProvider } from '../../shared/theme/ModeContext';
import { StudentsWorkspaceView } from './StudentsWorkspaceView';

const ADMIN_SESSION = {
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
    permissions: ['STUDENT_VIEW_ALL', 'STUDENT_REGISTER', 'STUDENT_ARCHIVE'],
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

describe('Student Management Upgrades (Sprint F1)', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(ADMIN_SESSION));
  });

  it('supports duplicate detection, Tanglish language option, bulk import modal, and 8-tab student profile', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ user: ADMIN_SESSION.user, centre: ADMIN_SESSION.centre, sessionId: 'sess-1' }),
        } as Response;
      }
      if (url.includes('/api/v1/students/duplicates')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify([
              {
                studentId: 's-dup',
                fullName: 'Subarshan K',
                admissionNumber: 'ST001',
                grade: 'Grade 10',
                status: 'ACTIVE',
                matchedOn: 'Matching student name',
              },
            ]),
        } as Response;
      }
      if (url.includes('/api/v1/students/s1/profile')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              student: {
                id: 's1',
                fullName: 'Subarshan K',
                admissionNumber: 'ST001',
                educationBoard: 'TN_STATE',
                grade: 'Grade 10',
                subjects: ['Mathematics'],
                joiningDate: '2026-12-01',
                preferredLanguage: 'tanglish',
                status: 'ACTIVE',
                autoGenerateFee: true,
                createdAt: '2026-12-01T00:00:00Z',
                updatedAt: '2026-12-01T00:00:00Z',
                guardians: [],
              },
              guardians: [],
              lifecycleHistory: [],
              batches: { sprintTarget: 'Batches', items: [] },
              attendance: { sprintTarget: 'Att', totalSessions: 1, presentCount: 1, absentCount: 0, lateCount: 0, leaveCount: 0, records: [] },
              dailyStudy: {
                entriesCount: 1,
                entries: [{ id: 'd1', title: 'Algebra — 20 sums', status: 'SENT', timestamp: '2026-12-27' }],
              },
              fees: { sprintTarget: 'Fees', currencyCode: 'INR', totalBilled: 1500, totalPaid: 1500, outstandingBalance: 0, invoices: [] },
              academics: { sprintTarget: 'Acad', testsCount: 0, results: [], remarks: [] },
              communications: { sprintTarget: 'Comm', notificationsCount: 0, messages: [] },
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
                  id: 's1',
                  fullName: 'Subarshan K',
                  admissionNumber: 'ST001',
                  grade: 'Grade 10',
                  subjects: ['Mathematics'],
                  joiningDate: '2026-12-01',
                  status: 'ACTIVE',
                  autoGenerateFee: true,
                  createdAt: '2026-12-01T00:00:00Z',
                  updatedAt: '2026-12-01T00:00:00Z',
                  guardians: [],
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
      if (url.includes('/api/v1/guardians?')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false }),
        } as Response;
      }
      if (url.includes('/api/v1/batches?') || url.endsWith('/api/v1/tutors')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify(url.endsWith('/api/v1/tutors') ? [] : { items: [], page: 0, size: 100, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false }),
        } as Response;
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    render(
      <AuthProvider>
        <ModeProvider>
          <StudentsWorkspaceView />
        </ModeProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText('Subarshan K')).toBeInTheDocument();
    });

    // Bulk Import modal
    fireEvent.click(screen.getByRole('button', { name: /Bulk Import/i }));
    expect(screen.getByText(/Download CSV Template/i)).toBeInTheDocument();
    expect(screen.getByText(/Download Excel \(\.xlsx\) Template/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Close' }));

    // Register student form shows duplicate warning & Tanglish option
    fireEvent.click(screen.getByRole('button', { name: /Register Student/i }));
    fireEvent.change(screen.getByLabelText(/Student Name \*/i), { target: { value: 'Subarshan K' } });
    await waitFor(() => {
      expect(screen.getByText(/Possible duplicate student record\(s\) detected/i)).toBeInTheDocument();
    });
    expect(screen.getByRole('option', { name: /Tanglish/i })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));

    // 8-Tab Student Profile
    fireEvent.click(screen.getByRole('button', { name: /View Profile/i }));
    await waitFor(() => {
      expect(screen.getByRole('tab', { name: /Daily Study/i })).toBeInTheDocument();
    });
    expect(screen.getByRole('tab', { name: /Homework/i })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Monthly Reports/i })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /Daily Study/i }));
    expect(screen.getByText('Algebra — 20 sums')).toBeInTheDocument();
  });
});

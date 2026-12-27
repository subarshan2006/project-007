import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '../shared/auth/AuthContext';
import { ModeProvider } from '../shared/theme/ModeContext';
import { AppShell } from './AppShell';

const MOCK_ADMIN_SESSION = {
  accessToken: 'jwt-1',
  refreshToken: 'ref-1',
  tokenType: 'Bearer',
  expiresInSeconds: 1800,
  accessTokenExpiresAt: '2026-12-27T18:00:00Z',
  sessionId: 'sess-1',
  user: {
    id: 'user-1',
    email: 'admin@centre.in',
    fullName: 'Meera Admin',
    phone: '+91 9876543210',
    status: 'ACTIVE',
    emailVerified: true,
    owner: true,
    roles: ['CENTRE_ADMIN'],
    permissions: [
      'CENTRE_MANAGE',
      'USERS_MANAGE_TUTORS',
      'STUDENT_VIEW_ALL',
      'BATCH_VIEW_ALL',
      'ATTENDANCE_MARK',
      'ATTENDANCE_VIEW_ALL',
      'FEES_VIEW_ALL',
      'REPORTS_VIEW_ALL',
      'ACADEMICS_MANAGE',
      'SETTINGS_MANAGE',
    ],
    availableModes: ['ADMIN', 'TUTOR'],
  },
  centre: {
    id: 'c-1',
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

describe('AppShell Navigation & Global Search (Sprint U2)', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    window.localStorage.clear();
    window.localStorage.setItem('tutorflow.auth.session.v1', JSON.stringify(MOCK_ADMIN_SESSION));
  });

  it('renders grouped sidebar, collapses cleanly, opens quick actions and mobile bottom nav', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.endsWith('/api/v1/auth/me')) {
        return {
          ok: true,
          status: 200,
          text: async () =>
            JSON.stringify({
              user: MOCK_ADMIN_SESSION.user,
              centre: MOCK_ADMIN_SESSION.centre,
              sessionId: 'sess-1',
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
                  id: 'stu-99',
                  fullName: 'Subarshan K',
                  admissionNumber: 'ST001',
                  grade: 'Grade 10',
                  subjects: ['Maths'],
                  joiningDate: '2026-12-01',
                  status: 'ACTIVE',
                  autoGenerateFee: true,
                  createdAt: '2026-12-01T00:00:00Z',
                  updatedAt: '2026-12-01T00:00:00Z',
                  guardians: [],
                },
              ],
              page: 0,
              size: 6,
              totalElements: 1,
              totalPages: 1,
              hasNext: false,
              hasPrevious: false,
            }),
        } as Response;
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    const onSelectSection = vi.fn();
    const onOpenStudentProfile = vi.fn();

    render(
      <AuthProvider>
        <ModeProvider>
          <AppShell
            activeSection="overview"
            onSelectSection={onSelectSection}
            onOpenStudentProfile={onOpenStudentProfile}
          >
            <div>Body Content</div>
          </AppShell>
        </ModeProvider>
      </AuthProvider>
    );

    await waitFor(() => {
      expect(screen.getByText('MAIN')).toBeInTheDocument();
    });
    expect(screen.getByText('ACADEMICS')).toBeInTheDocument();
    expect(screen.getByText('MANAGEMENT')).toBeInTheDocument();
    expect(screen.getByText('SYSTEM')).toBeInTheDocument();

    // Collapse sidebar
    fireEvent.click(screen.getByRole('button', { name: 'Collapse sidebar' }));
    expect(screen.queryByText('MAIN')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Expand sidebar' }));
    expect(screen.getByText('MAIN')).toBeInTheDocument();

    // Quick Action menu
    fireEvent.click(screen.getByRole('button', { name: /Quick Action/i }));
    fireEvent.click(screen.getByRole('button', { name: 'Enter Daily Study / Scan Sheet' }));
    expect(onSelectSection).toHaveBeenCalledWith('session-updates');

    // Global Student Search
    fireEvent.change(screen.getByLabelText('Global student search'), { target: { value: 'Sub' } });
    await waitFor(() => {
      expect(screen.getByText('Subarshan K')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByText('Subarshan K'));
    expect(onOpenStudentProfile).toHaveBeenCalledWith('stu-99');

    // Mobile Bottom Nav More Sheet
    fireEvent.click(screen.getByRole('button', { name: 'Bottom nav: More' }));
    expect(screen.getByText('All Modules')).toBeInTheDocument();
  });
});

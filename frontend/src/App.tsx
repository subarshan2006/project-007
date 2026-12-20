import { useEffect, useState } from 'react';
import { CalendarClock } from 'lucide-react';
import { ADMIN_NAV, AppShell, TUTOR_NAV, type NavSectionId } from './app/AppShell';
import { AttendanceWorkspaceView } from './features/attendance/AttendanceWorkspaceView';
import { AuthPortal } from './features/auth/AuthPortal';
import { BatchesWorkspaceView } from './features/batches/BatchesWorkspaceView';
import { CentreSettingsView } from './features/centre/CentreSettingsView';
import { TutorManagementView } from './features/centre/TutorManagementView';
import { AdminDashboardView } from './features/dashboard/AdminDashboardView';
import { TutorDashboardView } from './features/dashboard/TutorDashboardView';
import { FeesWorkspaceView } from './features/fees/FeesWorkspaceView';
import { WhatsAppLogsView } from './features/notifications/WhatsAppLogsView';
import { AcademicsWorkspaceView } from './features/academics/AcademicsWorkspaceView';
import { ReportsWorkspaceView } from './features/reports/ReportsWorkspaceView';
import { SessionUpdatesWorkspaceView } from './features/sessionUpdates/SessionUpdatesWorkspaceView';
import { StudentsWorkspaceView } from './features/students/StudentsWorkspaceView';
import { AuthProvider, useAuth } from './shared/auth/AuthContext';
import { ModeProvider, useWorkspaceMode } from './shared/theme/ModeContext';

function WorkspaceContent() {
  const { user, centre, initializing } = useAuth();
  const { mode } = useWorkspaceMode();
  const [activeSection, setActiveSection] = useState<NavSectionId>('overview');
  const [attendanceSessionId, setAttendanceSessionId] = useState<string | null>(null);

  const openAttendanceSession = (sessionId: string) => {
    setAttendanceSessionId(sessionId);
    setActiveSection('attendance');
  };

  useEffect(() => {
    const allowedNav = mode === 'admin' ? ADMIN_NAV : TUTOR_NAV;
    if (!allowedNav.some((item) => item.id === activeSection)) {
      setActiveSection('overview');
    }
  }, [mode, activeSection]);

  if (initializing) {
    return (
      <div className="min-h-screen bg-[var(--tf-bg-canvas)] flex items-center justify-center p-6">
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white px-6 py-4 text-sm font-medium text-[var(--tf-text-secondary)]">
          Restoring TutorFlow workspace session…
        </div>
      </div>
    );
  }

  if (!user || !centre) {
    return <AuthPortal />;
  }

  const upcomingItem = (mode === 'admin' ? ADMIN_NAV : TUTOR_NAV).find(
    (item) => item.id === activeSection
  );

  return (
    <AppShell activeSection={activeSection} onSelectSection={setActiveSection}>
      {activeSection === 'overview' &&
        (mode === 'admin' ? (
          <AdminDashboardView onNavigate={setActiveSection} onOpenAttendance={openAttendanceSession} />
        ) : (
          <TutorDashboardView onNavigate={setActiveSection} onOpenAttendance={openAttendanceSession} />
        ))}
      {activeSection === 'tutors' && mode === 'admin' && <TutorManagementView />}
      {activeSection === 'students' && <StudentsWorkspaceView />}
      {activeSection === 'batches' && <BatchesWorkspaceView />}
      {activeSection === 'attendance' && <AttendanceWorkspaceView initialSessionId={attendanceSessionId} />}
      {activeSection === 'session-updates' && <SessionUpdatesWorkspaceView />}
      {activeSection === 'whatsapp' && mode === 'admin' && (
        <WhatsAppLogsView onOpenSettings={() => setActiveSection('settings')} />
      )}
      {activeSection === 'fees' && <FeesWorkspaceView />}
      {activeSection === 'reports' && <ReportsWorkspaceView />}
      {activeSection === 'academics' && <AcademicsWorkspaceView />}
      {activeSection === 'settings' && mode === 'admin' && <CentreSettingsView />}
      {activeSection !== 'overview' &&
        activeSection !== 'tutors' &&
        activeSection !== 'students' &&
        activeSection !== 'batches' &&
        activeSection !== 'attendance' &&
        activeSection !== 'session-updates' &&
        activeSection !== 'whatsapp' &&
        activeSection !== 'fees' &&
        activeSection !== 'reports' &&
        activeSection !== 'academics' &&
        activeSection !== 'settings' && (
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-8 text-center">
          <CalendarClock className="mx-auto h-8 w-8 text-[var(--tf-mode-primary)]" aria-hidden="true" />
          <h1 className="mt-3 text-xl font-bold text-[var(--tf-navy-900)]">
            {upcomingItem?.label ?? 'Module'} — Scheduled for {upcomingItem?.sprint}
          </h1>
          <p className="mt-2 text-sm text-[var(--tf-text-secondary)] max-w-md mx-auto">
            This module will be delivered in its planned roadmap sprint on top of the isolated{' '}
            <span className="font-semibold text-[var(--tf-text-primary)]">{centre.name}</span>{' '}
            workspace.
          </p>
        </section>
      )}
    </AppShell>
  );
}

export default function App() {
  return (
    <AuthProvider>
      <ModeProvider>
        <WorkspaceContent />
      </ModeProvider>
    </AuthProvider>
  );
}

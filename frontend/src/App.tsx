import { Suspense, lazy, useEffect, useState } from 'react';
import { ADMIN_NAV, AppShell, TUTOR_NAV, type NavSectionId } from './app/AppShell';
import { CardGridSkeleton, ToastProvider } from './components/ui';
import { AuthPortal } from './features/auth/AuthPortal';
import { AuthProvider, useAuth } from './shared/auth/AuthContext';
import { ModeProvider, useWorkspaceMode } from './shared/theme/ModeContext';

const AdminDashboardView = lazy(() =>
  import('./features/dashboard/AdminDashboardView').then((m) => ({ default: m.AdminDashboardView }))
);
const TutorDashboardView = lazy(() =>
  import('./features/dashboard/TutorDashboardView').then((m) => ({ default: m.TutorDashboardView }))
);
const TutorManagementView = lazy(() =>
  import('./features/centre/TutorManagementView').then((m) => ({ default: m.TutorManagementView }))
);
const StudentsWorkspaceView = lazy(() =>
  import('./features/students/StudentsWorkspaceView').then((m) => ({ default: m.StudentsWorkspaceView }))
);
const BatchesWorkspaceView = lazy(() =>
  import('./features/batches/BatchesWorkspaceView').then((m) => ({ default: m.BatchesWorkspaceView }))
);
const AttendanceWorkspaceView = lazy(() =>
  import('./features/attendance/AttendanceWorkspaceView').then((m) => ({ default: m.AttendanceWorkspaceView }))
);
const SessionUpdatesWorkspaceView = lazy(() =>
  import('./features/sessionUpdates/SessionUpdatesWorkspaceView').then((m) => ({
    default: m.SessionUpdatesWorkspaceView,
  }))
);
const WhatsAppLogsView = lazy(() =>
  import('./features/notifications/WhatsAppLogsView').then((m) => ({ default: m.WhatsAppLogsView }))
);
const FeesWorkspaceView = lazy(() =>
  import('./features/fees/FeesWorkspaceView').then((m) => ({ default: m.FeesWorkspaceView }))
);
const ReportsWorkspaceView = lazy(() =>
  import('./features/reports/ReportsWorkspaceView').then((m) => ({ default: m.ReportsWorkspaceView }))
);
const AcademicsWorkspaceView = lazy(() =>
  import('./features/academics/AcademicsWorkspaceView').then((m) => ({ default: m.AcademicsWorkspaceView }))
);
const HomeworkWorkspaceView = lazy(() =>
  import('./features/homework/HomeworkWorkspaceView').then((m) => ({ default: m.HomeworkWorkspaceView }))
);
const SyllabusWorkspaceView = lazy(() =>
  import('./features/syllabus/SyllabusWorkspaceView').then((m) => ({ default: m.SyllabusWorkspaceView }))
);
const AnnouncementsWorkspaceView = lazy(() =>
  import('./features/announcements/AnnouncementsWorkspaceView').then((m) => ({
    default: m.AnnouncementsWorkspaceView,
  }))
);
const MeetingsWorkspaceView = lazy(() =>
  import('./features/meetings/MeetingsWorkspaceView').then((m) => ({ default: m.MeetingsWorkspaceView }))
);
const BusinessAndStaffAnalyticsView = lazy(() =>
  import('./features/analytics/BusinessAndStaffAnalyticsView').then((m) => ({
    default: m.BusinessAndStaffAnalyticsView,
  }))
);
const CentreSettingsView = lazy(() =>
  import('./features/centre/CentreSettingsView').then((m) => ({ default: m.CentreSettingsView }))
);

function WorkspaceContent() {
  const { user, centre, initializing } = useAuth();
  const { mode } = useWorkspaceMode();
  const [activeSection, setActiveSection] = useState<NavSectionId>('overview');
  const [attendanceSessionId, setAttendanceSessionId] = useState<string | null>(null);
  const [selectedStudentId, setSelectedStudentId] = useState<string | null>(null);

  const openAttendanceSession = (sessionId: string) => {
    setAttendanceSessionId(sessionId);
    setActiveSection('attendance');
  };

  const openStudentProfile = (studentId: string) => {
    setSelectedStudentId(studentId);
    setActiveSection('students');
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

  return (
    <AppShell
      activeSection={activeSection}
      onSelectSection={setActiveSection}
      onOpenStudentProfile={openStudentProfile}
    >
      <Suspense fallback={<CardGridSkeleton count={4} />}>
        {activeSection === 'overview' &&
          (mode === 'admin' ? (
            <AdminDashboardView onNavigate={setActiveSection} onOpenAttendance={openAttendanceSession} />
          ) : (
            <TutorDashboardView onNavigate={setActiveSection} onOpenAttendance={openAttendanceSession} />
          ))}
        {activeSection === 'tutors' && mode === 'admin' && <TutorManagementView />}
        {activeSection === 'students' && <StudentsWorkspaceView initialStudentId={selectedStudentId} />}
        {activeSection === 'batches' && <BatchesWorkspaceView />}
        {activeSection === 'attendance' && <AttendanceWorkspaceView initialSessionId={attendanceSessionId} />}
        {activeSection === 'session-updates' && <SessionUpdatesWorkspaceView />}
        {activeSection === 'whatsapp' && mode === 'admin' && (
          <WhatsAppLogsView onOpenSettings={() => setActiveSection('settings')} />
        )}
        {activeSection === 'fees' && <FeesWorkspaceView />}
        {activeSection === 'reports' && <ReportsWorkspaceView />}
        {activeSection === 'announcements' && <AnnouncementsWorkspaceView />}
        {activeSection === 'meetings' && <MeetingsWorkspaceView />}
        {activeSection === 'analytics' && <BusinessAndStaffAnalyticsView isAdmin={mode === 'admin'} />}
        {activeSection === 'academics' && <AcademicsWorkspaceView />}
        {activeSection === 'homework' && <HomeworkWorkspaceView />}
        {activeSection === 'syllabus' && <SyllabusWorkspaceView />}
        {activeSection === 'settings' && mode === 'admin' && <CentreSettingsView />}
      </Suspense>
    </AppShell>
  );
}

export default function App() {
  return (
    <ToastProvider>
      <AuthProvider>
        <ModeProvider>
          <WorkspaceContent />
        </ModeProvider>
      </AuthProvider>
    </ToastProvider>
  );
}

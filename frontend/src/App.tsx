import { useState } from 'react';
import { CalendarClock } from 'lucide-react';
import { ADMIN_NAV, AppShell, type NavSectionId } from './app/AppShell';
import { AuthPortal } from './features/auth/AuthPortal';
import { BatchesWorkspaceView } from './features/batches/BatchesWorkspaceView';
import { CentreOverviewView } from './features/centre/CentreOverviewView';
import { CentreSettingsView } from './features/centre/CentreSettingsView';
import { StudentsWorkspaceView } from './features/students/StudentsWorkspaceView';
import { AuthProvider, useAuth } from './shared/auth/AuthContext';
import { ModeProvider } from './shared/theme/ModeContext';

function WorkspaceContent() {
  const { user, centre, initializing } = useAuth();
  const [activeSection, setActiveSection] = useState<NavSectionId>('overview');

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

  const upcomingItem = ADMIN_NAV.find((item) => item.id === activeSection);

  return (
    <AppShell activeSection={activeSection} onSelectSection={setActiveSection}>
      {activeSection === 'overview' && (
        <CentreOverviewView onOpenSettings={() => setActiveSection('settings')} />
      )}
      {activeSection === 'students' && <StudentsWorkspaceView />}
      {activeSection === 'batches' && <BatchesWorkspaceView />}
      {activeSection === 'settings' && <CentreSettingsView />}
      {activeSection !== 'overview' &&
        activeSection !== 'students' &&
        activeSection !== 'batches' &&
        activeSection !== 'settings' && (
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-8 text-center">
          <CalendarClock className="mx-auto h-8 w-8 text-[var(--tf-blue-600)]" aria-hidden="true" />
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

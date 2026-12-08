import { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  BookOpen,
  CalendarDays,
  CheckSquare,
  GraduationCap,
  RefreshCw,
  ShieldCheck,
  Users,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type TutorDashboardDto, enableSelfAsTutor, fetchTutorDashboard } from './dashboardApi';
import type { NavSectionId } from '../../app/AppShell';

const DELEGATED_ADMIN_CAPABILITIES: { code: string; label: string }[] = [
  { code: 'STUDENT_REGISTER', label: 'Register Students' },
  { code: 'STUDENT_ARCHIVE', label: 'Archive Students' },
  { code: 'ATTENDANCE_CORRECT', label: 'Correct Attendance' },
  { code: 'PAYMENT_RECORD', label: 'Record Payments' },
  { code: 'BATCH_MANAGE', label: 'Manage Batches' },
];

export function TutorDashboardView({
  onNavigate,
  onOpenAttendance,
}: {
  onNavigate: (section: NavSectionId) => void;
  onOpenAttendance?: (sessionId: string) => void;
}) {
  const { user, refreshUser } = useAuth();
  const [dashboard, setDashboard] = useState<TutorDashboardDto | null>(null);
  const [loading, setLoading] = useState(true);
  const [enablingSelf, setEnablingSelf] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadTutorDashboard = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await fetchTutorDashboard();
      setDashboard(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to load Tutor Mode dashboard.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadTutorDashboard();
  }, [loadTutorDashboard]);

  const handleEnableSelfAsTutor = async () => {
    setEnablingSelf(true);
    setError(null);
    try {
      await enableSelfAsTutor([]);
      await refreshUser();
      await loadTutorDashboard();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to enable tutor profile.');
    } finally {
      setEnablingSelf(false);
    }
  };

  if (!user) {
    return null;
  }

  const delegatedBadges = DELEGATED_ADMIN_CAPABILITIES.filter(
    (item) => user.permissions.includes(item.code) && !user.roles.includes('CENTRE_ADMIN')
  );

  return (
    <div className="space-y-6">
      {/* Light Cerulean Tutor Header */}
      <section className="rounded-xl border border-[#BAE6FD] bg-white p-6 shadow-xs border-l-4 border-l-[var(--tf-sky-600)]">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-flex items-center gap-1 rounded-full bg-[var(--tf-sky-100)] px-3 py-1 text-xs font-bold text-[var(--tf-sky-800)]">
                <GraduationCap className="h-3.5 w-3.5" aria-hidden="true" />
                Tutor Workspace • Assigned Scope Only
              </span>
              {dashboard?.hasTutorProfile && dashboard.tutorProfile && (
                <StatusBadge tone="present">{dashboard.tutorProfile.status}</StatusBadge>
              )}
            </div>
            <h1 className="mt-2 text-2xl font-bold text-[var(--tf-navy-900)]">
              Welcome, {user.fullName}
            </h1>
            <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
              Focused teaching dashboard for your assigned classes, pending attendance, and student progress.
            </p>
          </div>

          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => onNavigate('batches')}
              className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-sky-700)] px-4 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-sky-800)]"
            >
              <CalendarDays className="h-4 w-4" aria-hidden="true" />
              View Assigned Batches
            </button>
            <button
              type="button"
              onClick={() => void loadTutorDashboard()}
              disabled={loading}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
            >
              <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
              Refresh
            </button>
          </div>
        </div>

        {delegatedBadges.length > 0 && (
          <div className="mt-4 flex flex-wrap items-center gap-2 border-t border-[var(--tf-border-subtle)] pt-3">
            <span className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--tf-sky-800)]">
              <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
              Delegated Centre Permissions:
            </span>
            {delegatedBadges.map((b) => (
              <span
                key={b.code}
                className="rounded-md bg-[var(--tf-sky-50)] border border-[#BAE6FD] px-2 py-0.5 text-xs font-medium text-[var(--tf-sky-800)]"
              >
                {b.label}
              </span>
            ))}
          </div>
        )}
      </section>

      {error && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] p-3 text-sm text-[#991B1B]"
        >
          <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {/* Solo Teacher / Owner Enablement Prompt */}
      {dashboard && !dashboard.hasTutorProfile && (
        <section className="rounded-xl border border-[#7DD3FC] bg-[var(--tf-sky-50)] p-5 flex flex-wrap items-center justify-between gap-4">
          <div>
            <h2 className="text-base font-bold text-[var(--tf-sky-800)]">
              Enable Your Tutor Profile for Dual-Mode Teaching
            </h2>
            <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
              You signed in with Admin privileges. Enable a linked tutor profile on this same account to assign
              batches to yourself and mark attendance cleanly in Tutor Mode.
            </p>
          </div>
          <button
            type="button"
            disabled={enablingSelf}
            onClick={() => void handleEnableSelfAsTutor()}
            className="rounded-lg bg-[var(--tf-sky-700)] px-4 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-sky-800)] disabled:opacity-60"
          >
            {enablingSelf ? 'Enabling…' : 'Enable Myself as Tutor'}
          </button>
        </section>
      )}

      {/* Assigned Scope Summary Cards */}
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>Assigned Batches</span>
            <GraduationCap className="h-4 w-4 text-[var(--tf-sky-700)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.summary.assignedBatchCount ?? 0}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">Scoped exclusively to your teaching roster</p>
        </div>

        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>My Assigned Students</span>
            <Users className="h-4 w-4 text-[var(--tf-sky-700)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.summary.assignedStudentCount ?? 0}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">Active students in your assigned batches</p>
        </div>

        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>My Classes Today</span>
            <CalendarDays className="h-4 w-4 text-[var(--tf-sky-700)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.summary.todayClassesCount ?? 0}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
            {dashboard?.summary.upcomingClassesCount ?? 0} upcoming sessions over next 7 days
          </p>
        </div>

        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>Pending Attendance</span>
            <CheckSquare className="h-4 w-4 text-[var(--tf-sky-700)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.summary.pendingAttendanceCount ?? 0}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">Ready for Sprint 5 attendance marking</p>
        </div>
      </div>

      {/* Pending Attendance & Today's Classes + Assigned Batches */}
      <div className="grid gap-6 lg:grid-cols-2">
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
          <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
            Pending Attendance & Today&apos;s Classes
          </h2>
          {dashboard && dashboard.pendingAttendanceSessions.length > 0 ? (
            <div className="space-y-2">
              {dashboard.pendingAttendanceSessions.map((s) => (
                <div
                  key={s.id}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[#BAE6FD] bg-[var(--tf-sky-50)] p-3 text-sm"
                >
                  <div>
                    <div className="font-semibold text-[var(--tf-navy-900)]">{s.batchName}</div>
                    <div className="text-xs text-[var(--tf-text-secondary)]">
                      {s.sessionDate} • {s.room ? `Room ${s.room}` : 'Assigned Session'}
                    </div>
                  </div>
                  <div className="flex items-center gap-2">
                    <StatusBadge tone="late">{s.hasAttendance ? 'DRAFT SAVED' : 'ATTENDANCE PENDING'}</StatusBadge>
                    {onOpenAttendance && (
                      <button
                        type="button"
                        onClick={() => onOpenAttendance(s.id)}
                        className="rounded bg-[var(--tf-sky-700)] px-2.5 py-1 text-xs font-semibold text-white hover:bg-[var(--tf-sky-800)]"
                      >
                        Mark Now
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          ) : (
            <p className="text-sm text-[var(--tf-text-muted)]">
              No pending attendance sessions right now. Upcoming scheduled classes:{' '}
              {dashboard?.upcomingClasses.length ?? 0}.
            </p>
          )}
        </section>

        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">Assigned Batches</h2>
            <button
              type="button"
              onClick={() => onNavigate('students')}
              className="text-xs font-semibold text-[var(--tf-sky-700)] hover:underline"
            >
              View My Students
            </button>
          </div>
          {dashboard && dashboard.assignedBatches.length > 0 ? (
            <div className="space-y-2">
              {dashboard.assignedBatches.map((b) => (
                <div
                  key={b.id}
                  className="flex items-center justify-between rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm"
                >
                  <div>
                    <div className="font-semibold text-[var(--tf-text-primary)]">{b.name}</div>
                    <div className="text-xs text-[var(--tf-text-secondary)]">
                      {b.grade} • {b.subjects.join(', ') || 'General'}
                    </div>
                  </div>
                  <span className="rounded-md bg-[var(--tf-sky-100)] px-2 py-0.5 text-xs font-semibold text-[var(--tf-sky-800)]">
                    {b.activeEnrollmentCount} students
                  </span>
                </div>
              ))}
            </div>
          ) : (
            <p className="text-sm text-[var(--tf-text-muted)]">No active batches assigned to you yet.</p>
          )}

          <div className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3 flex items-center justify-between">
            <div>
              <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--tf-navy-800)]">
                <BookOpen className="h-3.5 w-3.5 text-[var(--tf-sky-700)]" aria-hidden="true" />
                Tests, Marks & Student Remarks
              </div>
              <p className="text-[11px] text-[var(--tf-text-secondary)]">
                Recent tests: {dashboard?.hooks.academics.recentTestsCount ?? 0} • Remarks queued:{' '}
                {dashboard?.hooks.academics.pendingRemarksCount ?? 0}
              </p>
            </div>
            <StatusBadge tone="finalized">{dashboard?.hooks.academics.sprintTag ?? 'Sprint 9'}</StatusBadge>
          </div>
        </section>
      </div>
    </div>
  );
}

import { useCallback, useEffect, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  Bell,
  Building2,
  CalendarDays,
  CheckSquare,
  GraduationCap,
  RefreshCw,
  UserCog,
  Users,
  Wallet,
} from 'lucide-react';
import { fetchSystemHealth, type SystemHealth } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type AdminDashboardDto, fetchAdminDashboard } from './dashboardApi';
import type { NavSectionId } from '../../app/AppShell';

export function AdminDashboardView({
  onNavigate,
  onOpenAttendance,
}: {
  onNavigate: (section: NavSectionId) => void;
  onOpenAttendance?: (sessionId: string) => void;
}) {
  const { centre } = useAuth();
  const [dashboard, setDashboard] = useState<AdminDashboardDto | null>(null);
  const [health, setHealth] = useState<SystemHealth | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError(null);
    const [dashRes, healthRes] = await Promise.allSettled([
      fetchAdminDashboard(),
      fetchSystemHealth(),
    ]);

    if (dashRes.status === 'fulfilled') {
      setDashboard(dashRes.value);
    } else {
      setError(
        dashRes.reason instanceof Error ? dashRes.reason.message : 'Unable to load admin dashboard metrics.'
      );
    }

    if (healthRes.status === 'fulfilled') {
      setHealth(healthRes.value);
    } else {
      setHealth(null);
    }
    setLoading(false);
  }, []);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  if (!centre) {
    return null;
  }

  return (
    <div className="space-y-6">
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 shadow-xs">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <StatusBadge tone={centre.status === 'ACTIVE' ? 'present' : 'late'}>
                <Building2 className="h-3.5 w-3.5" aria-hidden="true" />
                {centre.status}
              </StatusBadge>
              <StatusBadge tone="finalized">{centre.code}</StatusBadge>
              {health ? (
                <StatusBadge tone="present">
                  <Activity className="h-3.5 w-3.5" aria-hidden="true" />
                  API {health.status}
                </StatusBadge>
              ) : (
                <StatusBadge tone="neutral">Metrics Ready</StatusBadge>
              )}
            </div>
            <h1 className="mt-2 text-2xl font-bold text-[var(--tf-navy-900)]">
              {centre.name} — Admin Control Center
            </h1>
            <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
              Owner: <strong className="text-[var(--tf-text-primary)]">{centre.ownerName}</strong> • Timezone:{' '}
              <span className="font-mono">{centre.timezone}</span> • Currency:{' '}
              <span className="font-mono">{centre.currencyCode}</span>
            </p>
          </div>

          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => onNavigate('tutors')}
              className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] px-3.5 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-blue-700)]"
            >
              <UserCog className="h-4 w-4" aria-hidden="true" />
              Manage Staff & Access
            </button>
            <button
              type="button"
              onClick={() => onNavigate('settings')}
              className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3.5 py-2 text-sm font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
            >
              Centre Settings & Sessions
            </button>
            <button
              type="button"
              onClick={() => void loadData()}
              disabled={loading}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
            >
              <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
              Refresh
            </button>
          </div>
        </div>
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

      {/* Centre-Wide KPIs */}
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>Students</span>
            <Users className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.studentStats.active ?? '—'}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
            Active • Total {dashboard?.studentStats.total ?? 0} ({dashboard?.studentStats.archived ?? 0} archived)
          </p>
        </div>

        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>Batches & Enrollments</span>
            <CalendarDays className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.batchStats.active ?? '—'}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
            Active batches • {dashboard?.batchStats.totalActiveEnrollments ?? 0} student enrollments
          </p>
        </div>

        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>Tutors & Classes Today</span>
            <GraduationCap className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.tutorStats.activeTutors ?? '—'}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
            Active tutors • {dashboard?.tutorStats.todayClassesCount ?? 0} classes scheduled today
          </p>
        </div>

        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-muted)]">
            <span>Pending Attendance</span>
            <CheckSquare className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
          </div>
          <div className="mt-2 text-3xl font-bold text-[var(--tf-navy-900)]">
            {dashboard?.tutorStats.pendingAttendanceCount ?? 0}
          </div>
          <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
            Unmarked sessions ready for {dashboard?.hooks.attendance.sprintTag ?? 'Sprint 5'}
          </p>
        </div>
      </div>

      {/* Main Two-Column Operational Panels */}
      <div className="grid gap-6 lg:grid-cols-2">
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
              Today&apos;s Classes & Upcoming Schedule
            </h2>
            <button
              type="button"
              onClick={() => onNavigate('batches')}
              className="text-xs font-semibold text-[var(--tf-blue-600)] hover:underline"
            >
              View All Batches
            </button>
          </div>
          {dashboard && dashboard.todayClasses.length > 0 ? (
            <div className="space-y-2">
              {dashboard.todayClasses.map((s) => (
                <div
                  key={s.id}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm"
                >
                  <div>
                    <div className="font-semibold text-[var(--tf-text-primary)]">{s.batchName}</div>
                    <div className="text-xs text-[var(--tf-text-secondary)]">
                      Tutor: {s.tutorName || 'Unassigned'} {s.room ? `• Room: ${s.room}` : ''}
                    </div>
                  </div>
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-xs text-[var(--tf-text-secondary)]">{s.sessionDate}</span>
                    <StatusBadge tone={s.attendanceFinalized ? 'present' : 'late'}>
                      {s.attendanceFinalized ? 'FINALIZED' : s.hasAttendance ? 'DRAFT' : 'AWAITING ATTENDANCE'}
                    </StatusBadge>
                    {onOpenAttendance && (
                      <button
                        type="button"
                        onClick={() => onOpenAttendance(s.id)}
                        className="rounded border border-[var(--tf-border-input)] px-2 py-0.5 text-xs font-semibold text-[var(--tf-navy-900)] hover:bg-[var(--tf-bg-subtle)]"
                      >
                        Register
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          ) : (
            <p className="text-sm text-[var(--tf-text-muted)]">
              No classes scheduled for today yet. Upcoming week sessions: {dashboard?.upcomingClasses.length ?? 0}.
            </p>
          )}
        </section>

        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
              Attention Needed & Sprint Hooks
            </h2>
            <StatusBadge tone={dashboard?.batchStats.unassignedActiveCount ? 'late' : 'present'}>
              {dashboard?.batchStats.unassignedActiveCount
                ? `${dashboard.batchStats.unassignedActiveCount} Unassigned Batches`
                : 'All Batches Assigned'}
            </StatusBadge>
          </div>

          {dashboard && dashboard.unassignedBatches.length > 0 && (
            <div className="rounded-lg border border-[#FCD34D] bg-[#FFFBEB] p-3 text-xs text-[#92400E] space-y-1">
              <div className="font-semibold">Unassigned active batches requiring tutor coverage:</div>
              <ul className="list-disc pl-4">
                {dashboard.unassignedBatches.map((b) => (
                  <li key={b.id}>
                    {b.name} ({b.grade}) — {b.activeEnrollmentCount} active students
                  </li>
                ))}
              </ul>
            </div>
          )}

          <div className="grid gap-3 sm:grid-cols-3 pt-1">
            <div className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3">
              <div className="flex items-center justify-between text-xs font-semibold text-[var(--tf-navy-800)]">
                <span>Attendance</span>
                <CheckSquare className="h-3.5 w-3.5 text-[var(--tf-blue-600)]" aria-hidden="true" />
              </div>
              <div className="mt-1 text-lg font-bold text-[var(--tf-navy-900)]">
                {dashboard?.hooks.attendance.pendingAttendanceSessions ?? 0} pending
              </div>
              <div className="text-[11px] text-[var(--tf-text-muted)]">Sprint 5 Hook</div>
            </div>

            <div className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3">
              <div className="flex items-center justify-between text-xs font-semibold text-[var(--tf-navy-800)]">
                <span>Fees Ledger</span>
                <Wallet className="h-3.5 w-3.5 text-[var(--tf-blue-600)]" aria-hidden="true" />
              </div>
              <div className="mt-1 text-lg font-bold text-[var(--tf-navy-900)]">
                {dashboard?.hooks.fees.currencyCode ?? centre.currencyCode} {dashboard?.hooks.fees.overdueAmount ?? '0.00'}
              </div>
              <button
                type="button"
                onClick={() => onNavigate('fees')}
                className="text-[11px] font-semibold text-[var(--tf-blue-700)] hover:underline"
              >
                Open Fees Ledger
              </button>
            </div>

            <div className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3">
              <div className="flex items-center justify-between text-xs font-semibold text-[var(--tf-navy-800)]">
                <span>WhatsApp Queue</span>
                <Bell className="h-3.5 w-3.5 text-[var(--tf-blue-600)]" aria-hidden="true" />
              </div>
              <div className="mt-1 text-lg font-bold text-[var(--tf-navy-900)]">
                {dashboard?.hooks.notifications.queuedCount ?? 0} queued
              </div>
              <button
                type="button"
                onClick={() => onNavigate('whatsapp')}
                className="text-[11px] font-semibold text-[var(--tf-blue-700)] hover:underline"
              >
                Open WhatsApp Logs
              </button>
            </div>
          </div>
        </section>
      </div>

      {/* Recent Audit Activity */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
        <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">Recent Centre Activity</h2>
        {dashboard && dashboard.recentActivity.length > 0 ? (
          <div className="divide-y divide-[var(--tf-border-subtle)] text-sm">
            {dashboard.recentActivity.map((log) => (
              <div key={log.id} className="py-2 flex flex-wrap items-center justify-between gap-2">
                <div>
                  <span className="font-mono text-xs font-semibold text-[var(--tf-navy-900)]">{log.action}</span>{' '}
                  <span className="text-xs text-[var(--tf-text-secondary)]">
                    • {log.entityType} ({log.entityId})
                  </span>
                </div>
                <span className="font-mono text-xs text-[var(--tf-text-muted)]">{log.createdAt}</span>
              </div>
            ))}
          </div>
        ) : (
          <p className="text-sm text-[var(--tf-text-muted)]">No recent audit activity recorded yet.</p>
        )}
      </section>
    </div>
  );
}

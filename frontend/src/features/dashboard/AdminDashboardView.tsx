import { useCallback, useEffect, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  Bell,
  BookOpen,
  Building2,
  CalendarDays,
  Camera,
  CheckCircle2,
  CheckSquare,
  ClipboardList,
  Clock,
  GraduationCap,
  Megaphone,
  MessageSquareWarning,
  RefreshCw,
  UserCog,
  UserPlus,
  Users,
  Wallet,
} from 'lucide-react';
import type { NavSectionId } from '../../app/AppShell';
import { BarChartCard, TrendLineChartCard } from '../../components/charts/DashboardCharts';
import { Button, Card, CardContent, CardGridSkeleton, CardHeader, CardTitle, EmptyState } from '../../components/ui';
import { fetchSystemHealth, type SystemHealth } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type AdminDashboardDto, fetchAdminDashboard } from './dashboardApi';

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

  const metrics = dashboard?.liveMetrics;
  const charts = dashboard?.charts;
  const currency = centre.currencyCode ?? 'INR';

  const quickActions: Array<{
    label: string;
    section: NavSectionId;
    icon: React.ComponentType<{ className?: string }>;
  }> = [
    { label: 'Add Student', section: 'students', icon: UserPlus },
    { label: 'Mark Attendance', section: 'attendance', icon: CheckSquare },
    { label: 'Enter Daily Study', section: 'session-updates', icon: ClipboardList },
    { label: 'Scan Study Sheet', section: 'session-updates', icon: Camera },
    { label: 'Mark Fee as Paid', section: 'fees', icon: Wallet },
    { label: 'Send Announcement', section: 'academics', icon: Megaphone },
    { label: 'Generate Report', section: 'reports', icon: BarChart3 },
  ];

  return (
    <div className="space-y-6">
      {/* Header & Centre Controls */}
      <Card>
        <CardContent className="p-5 sm:p-6">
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
                  <StatusBadge tone="neutral">Live Workspace</StatusBadge>
                )}
              </div>
              <h1 className="mt-2.5 text-xl sm:text-2xl font-bold text-[#0F172A] tracking-tight">
                {centre.name} — Dashboard
              </h1>
              <p className="mt-1 text-xs sm:text-sm text-[#64748B]">
                Owner: <strong className="text-[#0F172A]">{centre.ownerName}</strong> • Timezone:{' '}
                <span className="font-mono">{centre.timezone}</span> • Currency:{' '}
                <span className="font-mono">{currency}</span>
              </p>
            </div>

            <div className="flex flex-wrap gap-2">
              <Button
                variant="primary"
                size="sm"
                onClick={() => onNavigate('tutors')}
                leftIcon={<UserCog className="h-4 w-4" aria-hidden="true" />}
              >
                Manage Staff & Access
              </Button>
              <Button
                variant="secondary"
                size="sm"
                onClick={() => onNavigate('settings')}
              >
                Centre Settings & Sessions
              </Button>
              <Button
                variant="secondary"
                size="sm"
                loading={loading}
                onClick={() => void loadData()}
                leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
              >
                Refresh
              </Button>
            </div>
          </div>

          {/* Quick Actions Bar */}
          <div className="mt-5 pt-4 border-t border-[#E2E8F0] flex flex-wrap gap-2">
            {quickActions.map((qa) => {
              const Icon = qa.icon;
              return (
                <button
                  key={qa.label}
                  type="button"
                  onClick={() => onNavigate(qa.section)}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] px-3 py-1.5 text-xs font-semibold text-[#0F172A] hover:border-[#4F46E5] hover:bg-[#EEF2FF] hover:text-[#4F46E5] transition-colors"
                >
                  <Icon className="h-3.5 w-3.5 text-[#4F46E5]" aria-hidden="true" />
                  {qa.label}
                </button>
              );
            })}
          </div>
        </CardContent>
      </Card>

      {error && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-xl border border-[#FCA5A5] bg-[#FEF2F2] p-3.5 text-sm text-[#DC2626]"
        >
          <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {loading && !dashboard ? (
        <CardGridSkeleton count={8} />
      ) : (
        <>
          {/* Primary Clickable KPI Grid */}
          <div className="grid gap-3.5 sm:grid-cols-2 lg:grid-cols-4">
            <button
              type="button"
              onClick={() => onNavigate('students')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Active Students</span>
                <Users className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-2xl font-bold text-[#0F172A]">
                {dashboard?.studentStats.active ?? '—'}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                Total {dashboard?.studentStats.total ?? 0} • {dashboard?.studentStats.archived ?? 0} archived
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('tutors')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Active Staff / Tutors</span>
                <GraduationCap className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-2xl font-bold text-[#0F172A]">
                {dashboard?.tutorStats.activeTutors ?? '—'}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                {dashboard?.tutorStats.todayClassesCount ?? 0} classes scheduled today
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('batches')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Active Batches</span>
                <CalendarDays className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-2xl font-bold text-[#0F172A]">
                {dashboard?.batchStats.active ?? '—'}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                {dashboard?.batchStats.totalActiveEnrollments ?? 0} active enrollments
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('attendance')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Today&apos;s Attendance</span>
                <CheckSquare className="h-4 w-4 text-[#16A34A]" aria-hidden="true" />
              </div>
              <div className="mt-2 flex items-baseline gap-3">
                <span className="text-2xl font-bold text-[#16A34A]">{metrics?.todayPresent ?? 0}</span>
                <span className="text-xs font-semibold text-[#DC2626]">
                  {metrics?.todayAbsent ?? 0} absent
                </span>
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                {metrics?.todayLate ?? 0} late • {metrics?.todayLeave ?? 0} approved leave
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('fees')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Monthly Expected Fees</span>
                <Wallet className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-xl font-bold font-mono text-[#0F172A]">
                {currency} {metrics?.monthlyExpectedFees ?? '0.00'}
              </div>
              <p className="mt-1 text-xs text-[#16A34A] font-medium">
                Collected: {currency} {metrics?.monthlyCollectedFees ?? '0.00'}
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('fees')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Pending Fees</span>
                <AlertTriangle className="h-4 w-4 text-[#D97706]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-xl font-bold font-mono text-[#D97706]">
                {currency} {metrics?.monthlyPendingFees ?? dashboard?.hooks.fees.overdueAmount ?? '0.00'}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                {dashboard?.hooks.fees.pendingInvoicesCount ?? 0} pending invoices
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('session-updates')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Pending Daily Study</span>
                <ClipboardList className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-2xl font-bold text-[#0F172A]">
                {metrics?.pendingDailyStudyCount ?? 0}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                Today&apos;s classes awaiting study update
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('academics')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-4 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold text-[#64748B]">
                <span>Exams & Parent Comms</span>
                <BookOpen className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-2xl font-bold text-[#0F172A]">
                {metrics?.upcomingExamsCount ?? 0}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                Upcoming exams • {metrics?.pendingParentCommunications ?? dashboard?.hooks.notifications.queuedCount ?? 0} queued messages
              </p>
            </button>
          </div>

          {/* 6 Real Database-Backed Charts */}
          {charts && (
            <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
              <TrendLineChartCard
                title="Attendance Trends (7 Days)"
                subtitle="Daily student attendance %"
                valueSuffix="%"
                strokeColor="#16A34A"
                data={charts.attendanceTrend.map((p) => ({ label: p.label, value: p.presentRate }))}
              />
              <BarChartCard
                title="Monthly Fee Collection"
                subtitle={`Expected vs collected (${currency})`}
                primaryLabel="Collected"
                secondaryLabel="Expected"
                primaryColor="#4F46E5"
                secondaryColor="#CBD5E1"
                valueFormatter={(v) => `${Math.round(v)}`}
                data={charts.monthlyFeeCollection.map((p) => ({
                  label: p.month,
                  primary: p.collected,
                  secondary: p.expected,
                }))}
              />
              <TrendLineChartCard
                title="Student Admission Trends"
                subtitle="New admissions per month"
                strokeColor="#4F46E5"
                data={charts.admissionTrend.map((p) => ({ label: p.month, value: p.admissions }))}
              />
              <BarChartCard
                title="Batch-Wise Attendance"
                subtitle="Last 14 days present %"
                primaryLabel="Attendance %"
                primaryColor="#16A34A"
                valueFormatter={(v) => `${v}%`}
                data={charts.batchAttendance.map((p) => ({
                  label: p.batchName,
                  primary: p.attendanceRate,
                }))}
              />
              <TrendLineChartCard
                title="Daily Study Completion"
                subtitle="7-day class update submission %"
                valueSuffix="%"
                strokeColor="#D97706"
                data={charts.dailyStudyCompletion.map((p) => ({ label: p.label, value: p.completionRate }))}
              />
              <BarChartCard
                title="Monthly Income & Expenses"
                subtitle={`Collected revenue vs recorded expenses (${currency})`}
                primaryLabel="Income"
                secondaryLabel="Expenses"
                primaryColor="#16A34A"
                secondaryColor="#DC2626"
                valueFormatter={(v) => `${Math.round(v)}`}
                data={charts.monthlyIncomeExpenses.map((p) => ({
                  label: p.month,
                  primary: p.income,
                  secondary: p.expenses,
                }))}
              />
            </div>
          )}

          {/* Today's Activities & Scheduled Classes */}
          <div className="grid gap-6 lg:grid-cols-2">
            <Card>
              <CardHeader>
                <CardTitle>Today&apos;s Scheduled Classes</CardTitle>
                <button
                  type="button"
                  onClick={() => onNavigate('batches')}
                  className="text-xs font-semibold text-[#4F46E5] hover:underline"
                >
                  View All Batches
                </button>
              </CardHeader>
              <CardContent>
                {dashboard && dashboard.todayClasses.length > 0 ? (
                  <div className="space-y-2.5">
                    {dashboard.todayClasses.map((s) => (
                      <div
                        key={s.id}
                        className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[#E2E8F0] p-3 text-sm"
                      >
                        <div>
                          <div className="font-semibold text-[#0F172A]">{s.batchName}</div>
                          <div className="text-xs text-[#64748B]">
                            Tutor: {s.tutorName || 'Unassigned'} {s.room ? `• Room: ${s.room}` : ''}
                          </div>
                        </div>
                        <div className="flex items-center gap-2">
                          <span className="font-mono text-xs text-[#64748B]">{s.sessionDate}</span>
                          <StatusBadge tone={s.attendanceFinalized ? 'present' : 'late'}>
                            {s.attendanceFinalized ? 'FINALIZED' : s.hasAttendance ? 'DRAFT' : 'AWAITING ATTENDANCE'}
                          </StatusBadge>
                          {onOpenAttendance && (
                            <Button
                              variant="secondary"
                              size="sm"
                              onClick={() => onOpenAttendance(s.id)}
                            >
                              Register
                            </Button>
                          )}
                        </div>
                      </div>
                    ))}
                  </div>
                ) : (
                  <EmptyState
                    title="No classes scheduled for today"
                    description={`Upcoming sessions in the next 7 days: ${dashboard?.upcomingClasses.length ?? 0}.`}
                  />
                )}
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <CardTitle>Today&apos;s Activities & Attention Needed</CardTitle>
                <StatusBadge tone={dashboard?.batchStats.unassignedActiveCount ? 'late' : 'present'}>
                  {dashboard?.batchStats.unassignedActiveCount
                    ? `${dashboard.batchStats.unassignedActiveCount} Unassigned Batches`
                    : 'All Batches Covered'}
                </StatusBadge>
              </CardHeader>
              <CardContent className="space-y-3">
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

                <div className="grid gap-2.5 sm:grid-cols-2 text-xs">
                  <button
                    type="button"
                    onClick={() => onNavigate('attendance')}
                    className="flex items-center justify-between rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 hover:border-[#4F46E5] text-left"
                  >
                    <div>
                      <div className="font-semibold text-[#0F172A]">Attendance Pending</div>
                      <div className="text-[#64748B]">Sessions awaiting finalization</div>
                    </div>
                    <span className="text-base font-bold text-[#D97706]">
                      {dashboard?.hooks.attendance.pendingAttendanceSessions ?? 0}
                    </span>
                  </button>

                  <button
                    type="button"
                    onClick={() => onNavigate('session-updates')}
                    className="flex items-center justify-between rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 hover:border-[#4F46E5] text-left"
                  >
                    <div>
                      <div className="font-semibold text-[#0F172A]">Daily Study Pending</div>
                      <div className="text-[#64748B]">Today&apos;s missing logs</div>
                    </div>
                    <span className="text-base font-bold text-[#4F46E5]">
                      {metrics?.pendingDailyStudyCount ?? 0}
                    </span>
                  </button>

                  <button
                    type="button"
                    onClick={() => onNavigate('fees')}
                    className="flex items-center justify-between rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 hover:border-[#4F46E5] text-left"
                  >
                    <div>
                      <div className="font-semibold text-[#0F172A]">Fee Follow-ups</div>
                      <div className="text-[#64748B]">Overdue: {currency} {dashboard?.hooks.fees.overdueAmount ?? '0.00'}</div>
                    </div>
                    <span className="text-base font-bold text-[#0F172A]">
                      {metrics?.feeFollowUpsCount ?? dashboard?.hooks.fees.pendingInvoicesCount ?? 0}
                    </span>
                  </button>

                  <button
                    type="button"
                    onClick={() => onNavigate('whatsapp')}
                    className="flex items-center justify-between rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 hover:border-[#4F46E5] text-left"
                  >
                    <div className="flex items-center gap-2">
                      <MessageSquareWarning className="h-4 w-4 text-[#DC2626] shrink-0" aria-hidden="true" />
                      <div>
                        <div className="font-semibold text-[#0F172A]">Failed WhatsApp</div>
                        <div className="text-[#64748B]">Queued: {dashboard?.hooks.notifications.queuedCount ?? 0}</div>
                      </div>
                    </div>
                    <span className="text-base font-bold text-[#DC2626]">
                      {metrics?.failedWhatsAppCount ?? 0}
                    </span>
                  </button>

                  <button
                    type="button"
                    onClick={() => onNavigate('academics')}
                    className="flex items-center justify-between rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 hover:border-[#4F46E5] text-left"
                  >
                    <div className="flex items-center gap-2">
                      <Bell className="h-4 w-4 text-[#4F46E5] shrink-0" aria-hidden="true" />
                      <div>
                        <div className="font-semibold text-[#0F172A]">Recent Announcements</div>
                        <div className="text-[#64748B]">Last 7 days</div>
                      </div>
                    </div>
                    <span className="text-base font-bold text-[#0F172A]">
                      {metrics?.recentAnnouncementsCount ?? 0}
                    </span>
                  </button>

                  <div className="flex items-center justify-between rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 text-left">
                    <div className="flex items-center gap-2">
                      <Clock className="h-4 w-4 text-[#64748B] shrink-0" aria-hidden="true" />
                      <div>
                        <div className="font-semibold text-[#0F172A]">Upcoming Exams</div>
                        <div className="text-[#64748B]">Next 14 days</div>
                      </div>
                    </div>
                    <span className="text-base font-bold text-[#0F172A]">
                      {metrics?.upcomingExamsCount ?? 0}
                    </span>
                  </div>
                </div>
              </CardContent>
            </Card>
          </div>

          {/* Recent Audit Activity */}
          <Card>
            <CardHeader>
              <CardTitle>Recent Centre Activity</CardTitle>
              <CheckCircle2 className="h-4 w-4 text-[#16A34A]" aria-hidden="true" />
            </CardHeader>
            <CardContent>
              {dashboard && dashboard.recentActivity.length > 0 ? (
                <div className="divide-y divide-[#E2E8F0] text-sm">
                  {dashboard.recentActivity.map((log) => (
                    <div key={log.id} className="py-2.5 flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <span className="font-mono text-xs font-semibold text-[#0F172A]">{log.action}</span>{' '}
                        <span className="text-xs text-[#64748B]">
                          • {log.entityType} ({log.entityId})
                        </span>
                      </div>
                      <span className="font-mono text-xs text-[#64748B]">{log.createdAt}</span>
                    </div>
                  ))}
                </div>
              ) : (
                <p className="text-sm text-[#64748B]">No recent audit activity recorded yet.</p>
              )}
            </CardContent>
          </Card>
        </>
      )}
    </div>
  );
}

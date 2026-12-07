import { useEffect, useState } from 'react';
import { Activity, CheckCircle2, AlertTriangle, RefreshCw, Database, Shield } from 'lucide-react';
import { AppShell } from './app/AppShell';
import { ModeProvider, useWorkspaceMode } from './shared/theme/ModeContext';
import { fetchSystemHealth, type SystemHealth } from './shared/api/apiClient';
import { StatusBadge } from './shared/ui/StatusBadge';

function FoundationWorkspace() {
  const { mode } = useWorkspaceMode();
  const [health, setHealth] = useState<SystemHealth | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState<boolean>(true);

  const loadHealth = async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await fetchSystemHealth();
      setHealth(data);
    } catch (err) {
      setHealth(null);
      setError(err instanceof Error ? err.message : 'Unable to reach TutorFlow backend API');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadHealth();
  }, []);

  return (
    <div className="space-y-6">
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 shadow-xs">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">
              TutorFlow — Sprint 0 Architecture Foundation
            </h1>
            <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
              Multi-tenant tuition centre SaaS baseline with Blue Design System tokens, modular
              monolith boundaries, and Admin/Tutor mode shell preview.
            </p>
          </div>
          <button
            type="button"
            onClick={() => void loadHealth()}
            className="inline-flex items-center gap-2 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white transition-colors hover:bg-[var(--tf-mode-primary-hover)]"
          >
            <RefreshCw className="h-4 w-4" aria-hidden="true" />
            Check Backend Health
          </button>
        </div>
      </section>

      <div className="grid gap-6 md:grid-cols-2">
        {/* Backend Connectivity Card */}
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
              <Activity className="h-4 w-4 text-[var(--tf-blue-600)]" />
              Backend Connectivity
            </h2>
            {loading ? (
              <StatusBadge tone="neutral">Checking…</StatusBadge>
            ) : health ? (
              <StatusBadge tone="present">API {health.status}</StatusBadge>
            ) : (
              <StatusBadge tone="absent">Offline</StatusBadge>
            )}
          </div>

          <div className="mt-4 text-sm">
            {health && (
              <dl className="space-y-2 text-[var(--tf-text-secondary)]">
                <div className="flex justify-between">
                  <dt>Service</dt>
                  <dd className="font-mono text-xs text-[var(--tf-text-primary)]">{health.service}</dd>
                </div>
                <div className="flex justify-between">
                  <dt>Profile</dt>
                  <dd className="font-mono text-xs text-[var(--tf-text-primary)]">{health.profile}</dd>
                </div>
                <div className="flex justify-between">
                  <dt>UTC Clock</dt>
                  <dd className="font-mono text-xs text-[var(--tf-text-primary)]">{health.utcTimestamp}</dd>
                </div>
              </dl>
            )}
            {error && (
              <div className="mt-2 flex items-start gap-2 rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] p-3 text-xs text-[#991B1B]">
                <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" />
                <span>{error}</span>
              </div>
            )}
          </div>
        </section>

        {/* Active Mode & Tenant Guardrails */}
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
            <Shield className="h-4 w-4 text-[var(--tf-blue-600)]" />
            Active Workspace Context
          </h2>
          <p className="mt-2 text-sm text-[var(--tf-text-secondary)]">
            Currently previewing{' '}
            <strong className="text-[var(--tf-text-primary)]">
              {mode === 'admin' ? 'Admin Mode (Deep Navy + Royal Blue)' : 'Tutor Mode (Cerulean Sky)'}
            </strong>
            . Mode switching never alters authentication identity or bypasses server permissions.
          </p>
          <div className="mt-4 flex flex-wrap gap-2">
            <StatusBadge tone="finalized">Tenant Scoped</StatusBadge>
            <StatusBadge tone="present">UTC Persistence</StatusBadge>
            <StatusBadge tone="leave">Flyway Baseline</StatusBadge>
          </div>
        </section>
      </div>

      {/* Blue Design System Semantic Preview */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
        <div className="flex items-center gap-2 mb-3">
          <Database className="h-4 w-4 text-[var(--tf-blue-600)]" />
          <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
            Domain Semantic Palette (WCAG 2.1 AA Verified)
          </h2>
        </div>
        <div className="flex flex-wrap gap-2.5">
          <StatusBadge tone="present">
            <CheckCircle2 className="h-3.5 w-3.5" /> Present / Paid
          </StatusBadge>
          <StatusBadge tone="absent">Absent / Overdue</StatusBadge>
          <StatusBadge tone="late">Late Arrival</StatusBadge>
          <StatusBadge tone="leave">Approved Leave</StatusBadge>
          <StatusBadge tone="finalized">Attendance Finalized</StatusBadge>
          <StatusBadge tone="aiDraft">AI Draft • Review Required</StatusBadge>
        </div>
      </section>
    </div>
  );
}

export default function App() {
  return (
    <ModeProvider>
      <AppShell>
        <FoundationWorkspace />
      </AppShell>
    </ModeProvider>
  );
}

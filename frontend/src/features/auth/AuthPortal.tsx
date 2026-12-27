import React, { useEffect, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  KeyRound,
  Lock,
  MailCheck,
  ShieldCheck,
} from 'lucide-react';
import { ApiError, fetchSystemHealth, type SystemHealth } from '../../shared/api/apiClient';
import {
  activateAccount,
  confirmPasswordReset,
  loginWithDemo,
  loginWithPassword,
  requestPasswordReset,
  resendActivation,
} from '../../shared/auth/authApi';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';

type AuthTab = 'login' | 'activate' | 'reset';

export function AuthPortal() {
  const { setAuthenticatedSession } = useAuth();
  const [tab, setTab] = useState<AuthTab>('login');
  const [health, setHealth] = useState<SystemHealth | null>(null);
  const [healthLoading, setHealthLoading] = useState(true);
  const [healthError, setHealthError] = useState<string | null>(null);

  const [banner, setBanner] = useState<{ tone: 'present' | 'absent' | 'late'; text: string } | null>(null);
  const [submitting, setSubmitting] = useState(false);

  // Login state
  const [loginEmail, setLoginEmail] = useState('');
  const [loginPassword, setLoginPassword] = useState('');

  // Activation state
  const [activationToken, setActivationToken] = useState('');
  const [resendEmail, setResendEmail] = useState('');

  // Password reset state
  const [resetEmail, setResetEmail] = useState('');
  const [resetToken, setResetToken] = useState('');
  const [newPassword, setNewPassword] = useState('');

  useEffect(() => {
    let active = true;
    (async () => {
      setHealthLoading(true);
      try {
        const data = await fetchSystemHealth();
        if (active) {
          setHealth(data);
          setHealthError(null);
        }
      } catch (err) {
        if (active) {
          setHealth(null);
          setHealthError(err instanceof Error ? err.message : 'Unable to reach backend API');
        }
      } finally {
        if (active) {
          setHealthLoading(false);
        }
      }
    })();
    return () => {
      active = false;
    };
  }, []);

  const clearErrors = () => {
    setBanner(null);
  };

  const handleApiFailure = (err: unknown) => {
    if (err instanceof ApiError) {
      const retryNote = err.retryAfterSeconds ? ` Retry in ${err.retryAfterSeconds}s.` : '';
      setBanner({ tone: 'absent', text: `${err.message}${retryNote}` });
      return;
    }
    setBanner({
      tone: 'absent',
      text: err instanceof Error ? err.message : 'Request could not be completed.',
    });
  };

  const handleLoginSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    clearErrors();
    setSubmitting(true);
    try {
      const session = await loginWithPassword(loginEmail, loginPassword, '');
      setAuthenticatedSession(session);
    } catch (err) {
      handleApiFailure(err);
    } finally {
      setSubmitting(false);
    }
  };

  const handleDemoLogin = async (role: 'ADMIN' | 'TUTOR') => {
    clearErrors();
    setSubmitting(true);
    try {
      const session = await loginWithDemo(role);
      setAuthenticatedSession(session);
    } catch (err) {
      handleApiFailure(err);
    } finally {
      setSubmitting(false);
    }
  };

  const showDemoLogin =
    health?.profile !== 'prod' && (import.meta.env.DEV || health?.profile === 'dev');

  const handleActivateSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    clearErrors();
    setSubmitting(true);
    try {
      const res = await activateAccount(activationToken);
      setLoginEmail(res.email);
      setTab('login');
      setBanner({
        tone: 'present',
        text: `Account activated for ${res.centreName} (${res.tenantCode}). You can now sign in.`,
      });
    } catch (err) {
      handleApiFailure(err);
    } finally {
      setSubmitting(false);
    }
  };

  const handleResendActivation = async (e: React.FormEvent) => {
    e.preventDefault();
    clearErrors();
    setSubmitting(true);
    try {
      const res = await resendActivation(resendEmail);
      setBanner({ tone: 'late', text: res.message });
    } catch (err) {
      handleApiFailure(err);
    } finally {
      setSubmitting(false);
    }
  };

  const handleResetRequest = async (e: React.FormEvent) => {
    e.preventDefault();
    clearErrors();
    setSubmitting(true);
    try {
      const res = await requestPasswordReset(resetEmail);
      setBanner({ tone: 'present', text: res.message });
    } catch (err) {
      handleApiFailure(err);
    } finally {
      setSubmitting(false);
    }
  };

  const handleResetConfirm = async (e: React.FormEvent) => {
    e.preventDefault();
    clearErrors();
    setSubmitting(true);
    try {
      const res = await confirmPasswordReset(resetToken, newPassword);
      setTab('login');
      setBanner({ tone: 'present', text: res.message });
    } catch (err) {
      handleApiFailure(err);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="min-h-screen bg-[var(--tf-bg-canvas)] flex flex-col justify-center py-10 px-4 sm:px-6 lg:px-8">
      <div className="mx-auto w-full max-w-5xl grid gap-6 lg:grid-cols-12 items-stretch">
        {/* Left Navy Brand & Isolation Summary */}
        <section className="lg:col-span-5 rounded-2xl bg-[var(--tf-navy-900)] text-white p-8 flex flex-col justify-between shadow-sm">
          <div>
            <div className="inline-flex items-center gap-2 rounded-full bg-[var(--tf-navy-800)] px-3 py-1 text-xs font-semibold text-[var(--tf-blue-200)]">
              <ShieldCheck className="h-4 w-4" aria-hidden="true" />
              Smart Tuition Management System
            </div>
            <h1 className="mt-5 text-3xl font-bold tracking-tight">TutorFlow</h1>
            <p className="mt-3 text-sm leading-relaxed text-[var(--tf-blue-200)]">
              Unified workspace for your tuition centre. Manage students, batches, attendance,
              daily study progress, fees, and parent WhatsApp updates from one place.
            </p>

            <ul className="mt-8 space-y-3 text-sm text-slate-200">
              <li className="flex items-start gap-2.5">
                <CheckCircle2 className="h-4 w-4 text-[#86EFAC] shrink-0 mt-0.5" aria-hidden="true" />
                <span>Role-based access for Tuition Owner/Admin and Staff/Tutors</span>
              </li>
              <li className="flex items-start gap-2.5">
                <CheckCircle2 className="h-4 w-4 text-[#86EFAC] shrink-0 mt-0.5" aria-hidden="true" />
                <span>Aligned to your tuition centre&apos;s Asia/Kolkata schedule</span>
              </li>
              <li className="flex items-start gap-2.5">
                <CheckCircle2 className="h-4 w-4 text-[#86EFAC] shrink-0 mt-0.5" aria-hidden="true" />
                <span>Audited logins, profile changes, and active session controls</span>
              </li>
            </ul>
          </div>

          <div className="mt-8 rounded-xl bg-[var(--tf-navy-850)] border border-white/10 p-4">
            <div className="flex items-center justify-between gap-2">
              <span className="flex items-center gap-2 text-xs font-semibold text-[var(--tf-blue-200)]">
                <Activity className="h-3.5 w-3.5" aria-hidden="true" />
                Backend Connectivity
              </span>
              {healthLoading ? (
                <StatusBadge tone="neutral">Checking…</StatusBadge>
              ) : health ? (
                <StatusBadge tone="present">API {health.status}</StatusBadge>
              ) : (
                <StatusBadge tone="absent">Offline</StatusBadge>
              )}
            </div>
            {health && (
              <p className="mt-2 font-mono text-[11px] text-slate-300">
                {health.service} • {health.profile} • {health.utcTimestamp}
              </p>
            )}
            {healthError && (
              <p className="mt-2 text-xs text-[#FCA5A5]">{healthError}</p>
            )}
          </div>
        </section>

        {/* Right Interactive Auth Card */}
        <section className="lg:col-span-7 rounded-2xl border border-[var(--tf-border-subtle)] bg-white p-6 sm:p-8 shadow-xs">
          <div role="tablist" aria-label="Authentication workflows" className="flex flex-wrap gap-2 border-b border-[var(--tf-border-subtle)] pb-4">
            {(
              [
                { id: 'login', label: 'Sign In', icon: Lock },
                { id: 'activate', label: 'Activate Account', icon: MailCheck },
                { id: 'reset', label: 'Reset Password', icon: KeyRound },
              ] as const
            ).map((item) => {
              const Icon = item.icon;
              const active = tab === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  role="tab"
                  aria-selected={active}
                  onClick={() => {
                    clearErrors();
                    setTab(item.id);
                  }}
                  className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-2 text-xs font-semibold transition-colors ${
                    active
                      ? 'bg-[var(--tf-blue-600)] text-white'
                      : 'bg-[var(--tf-bg-subtle)] text-[var(--tf-text-secondary)] hover:text-[var(--tf-text-primary)]'
                  }`}
                >
                  <Icon className="h-3.5 w-3.5" aria-hidden="true" />
                  {item.label}
                </button>
              );
            })}
          </div>

          {banner && (
            <div
              role="alert"
              className={`mt-4 flex items-start gap-2.5 rounded-lg border p-3 text-sm ${
                banner.tone === 'present'
                  ? 'border-[#86EFAC] bg-[#DCFCE7] text-[#166534]'
                  : banner.tone === 'late'
                    ? 'border-[#FCD34D] bg-[#FEF3C7] text-[#92400E]'
                    : 'border-[#FCA5A5] bg-[#FEE2E2] text-[#991B1B]'
              }`}
            >
              {banner.tone === 'present' ? (
                <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
              ) : (
                <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
              )}
              <span>{banner.text}</span>
            </div>
          )}

          {tab === 'login' && (
            <form onSubmit={handleLoginSubmit} className="mt-6 space-y-4">
              <div>
                <h2 className="text-xl font-bold text-[var(--tf-navy-900)]">Sign in to your centre</h2>
                <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
                  Access your tuition centre workspace as Owner/Admin or Tutor.
                </p>
              </div>

              <div>
                <label htmlFor="login-email" className="block text-sm font-medium text-[var(--tf-text-primary)]">
                  Email address
                </label>
                <input
                  id="login-email"
                  type="email"
                  required
                  value={loginEmail}
                  onChange={(e) => setLoginEmail(e.target.value)}
                  placeholder="owner@academy.in"
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm text-[var(--tf-text-primary)] focus:border-[var(--tf-blue-600)] focus:outline-none"
                />
              </div>

              <div>
                <label htmlFor="login-password" className="block text-sm font-medium text-[var(--tf-text-primary)]">
                  Password
                </label>
                <input
                  id="login-password"
                  type="password"
                  required
                  value={loginPassword}
                  onChange={(e) => setLoginPassword(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm text-[var(--tf-text-primary)] focus:border-[var(--tf-blue-600)] focus:outline-none"
                />
              </div>

              <button
                type="submit"
                disabled={submitting}
                className="w-full rounded-lg bg-[var(--tf-blue-600)] px-4 py-2.5 text-sm font-semibold text-white transition-colors hover:bg-[var(--tf-blue-700)] disabled:opacity-60"
              >
                {submitting ? 'Signing in…' : 'Sign In'}
              </button>

              {showDemoLogin && (
                <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3.5">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-[var(--tf-navy-900)]">
                      Quick Demo Login (Local Dev)
                    </span>
                    <span className="text-[11px] text-[var(--tf-text-secondary)]">
                      Apex Demo Academy
                    </span>
                  </div>
                  <div className="mt-2.5 grid grid-cols-1 sm:grid-cols-2 gap-2">
                    <button
                      type="button"
                      disabled={submitting}
                      onClick={() => handleDemoLogin('ADMIN')}
                      className="rounded-lg border border-[var(--tf-blue-600)] bg-white px-3 py-2 text-xs font-semibold text-[var(--tf-blue-700)] transition-colors hover:bg-[var(--tf-blue-50)] disabled:opacity-60"
                    >
                      Demo Login (Admin)
                    </button>
                    <button
                      type="button"
                      disabled={submitting}
                      onClick={() => handleDemoLogin('TUTOR')}
                      className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold text-[var(--tf-text-primary)] transition-colors hover:bg-slate-50 disabled:opacity-60"
                    >
                      Demo Login (Tutor)
                    </button>
                  </div>
                </div>
              )}
            </form>
          )}

          {tab === 'activate' && (
            <div className="mt-6 space-y-6">
              <form onSubmit={handleActivateSubmit} className="space-y-4">
                <div>
                  <h2 className="text-xl font-bold text-[var(--tf-navy-900)]">Activate owner account</h2>
                  <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
                    Enter your single-use activation token to unlock your tuition centre workspace.
                  </p>
                </div>
                <div>
                  <label htmlFor="activate-token" className="block text-sm font-medium text-[var(--tf-text-primary)]">
                    Activation Token
                  </label>
                  <input
                    id="activate-token"
                    type="text"
                    required
                    value={activationToken}
                    onChange={(e) => setActivationToken(e.target.value)}
                    placeholder="Paste verification token"
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
                  />
                </div>
                <button
                  type="submit"
                  disabled={submitting}
                  className="w-full rounded-lg bg-[var(--tf-blue-600)] px-4 py-2.5 text-sm font-semibold text-white hover:bg-[var(--tf-blue-700)] disabled:opacity-60"
                >
                  {submitting ? 'Activating…' : 'Activate Account'}
                </button>
              </form>

              <form onSubmit={handleResendActivation} className="border-t border-[var(--tf-border-subtle)] pt-4 space-y-3">
                <h3 className="text-sm font-semibold text-[var(--tf-navy-800)]">Resend activation link</h3>
                <div className="flex flex-col sm:flex-row gap-2">
                  <input
                    type="email"
                    required
                    value={resendEmail}
                    onChange={(e) => setResendEmail(e.target.value)}
                    placeholder="owner@academy.in"
                    aria-label="Email for activation resend"
                    className="flex-1 rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
                  />
                  <button
                    type="submit"
                    disabled={submitting}
                    className="rounded-lg border border-[var(--tf-border-input)] bg-[var(--tf-bg-subtle)] px-4 py-2 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-slate-200"
                  >
                    Resend Token
                  </button>
                </div>
              </form>
            </div>
          )}

          {tab === 'reset' && (
            <div className="mt-6 space-y-6">
              <form onSubmit={handleResetRequest} className="space-y-3">
                <div>
                  <h2 className="text-xl font-bold text-[var(--tf-navy-900)]">Request password reset</h2>
                  <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
                    We will send single-use reset instructions if an active account matches your email.
                  </p>
                </div>
                <div className="flex flex-col sm:flex-row gap-2">
                  <input
                    type="email"
                    required
                    value={resetEmail}
                    onChange={(e) => setResetEmail(e.target.value)}
                    placeholder="owner@academy.in"
                    aria-label="Account email for password reset"
                    className="flex-1 rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
                  />
                  <button
                    type="submit"
                    disabled={submitting}
                    className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-blue-700)]"
                  >
                    Request Reset
                  </button>
                </div>
              </form>

              <form onSubmit={handleResetConfirm} className="border-t border-[var(--tf-border-subtle)] pt-5 space-y-3">
                <h3 className="text-sm font-semibold text-[var(--tf-navy-800)]">Confirm new password</h3>
                <div>
                  <label htmlFor="reset-token" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                    Reset Token
                  </label>
                  <input
                    id="reset-token"
                    type="text"
                    required
                    value={resetToken}
                    onChange={(e) => setResetToken(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
                  />
                </div>
                <div>
                  <label htmlFor="reset-new-password" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                    New Password
                  </label>
                  <input
                    id="reset-new-password"
                    type="password"
                    required
                    value={newPassword}
                    onChange={(e) => setNewPassword(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
                  />
                </div>
                <button
                  type="submit"
                  disabled={submitting}
                  className="w-full rounded-lg bg-[var(--tf-navy-900)] px-4 py-2.5 text-sm font-semibold text-white hover:bg-[var(--tf-navy-800)]"
                >
                  Update Password & Revoke Old Sessions
                </button>
              </form>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}

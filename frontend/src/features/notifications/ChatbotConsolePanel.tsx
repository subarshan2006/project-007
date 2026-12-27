import React, { useCallback, useEffect, useState } from 'react';
import { Bot, CheckCircle2, Send, UserCheck } from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type ChatbotInboxDto,
  type ChatbotReplyDto,
  fetchChatbotInbox,
  resolveChatbotHandover,
  simulateParentChatbot,
} from './notificationsApi';

export function ChatbotConsolePanel() {
  const [phone, setPhone] = useState('');
  const [messageText, setMessageText] = useState('MENU');
  const [reply, setReply] = useState<ChatbotReplyDto | null>(null);
  const [inbox, setInbox] = useState<ChatbotInboxDto | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadInbox = useCallback(async () => {
    try {
      const data = await fetchChatbotInbox();
      setInbox(data);
    } catch {
      // Optional load
    }
  }, []);

  useEffect(() => {
    void loadInbox();
  }, [loadInbox]);

  const handleSimulate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!phone.trim() || !messageText.trim()) return;
    setBusy(true);
    setError(null);
    try {
      const res = await simulateParentChatbot({ phone, messageText });
      setReply(res);
      await loadInbox();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Simulation failed.');
    } finally {
      setBusy(false);
    }
  };

  const handleResolve = async (sessionId: string) => {
    setBusy(true);
    try {
      await resolveChatbotHandover(sessionId, 'Addressed by tuition staff');
      await loadInbox();
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Bot className="h-5 w-5 text-indigo-600" />
          <div>
            <h3 className="text-base font-semibold text-slate-900">
              WhatsApp Parent Chatbot Simulator &amp; Staff Handover Inbox
            </h3>
            <p className="text-xs text-slate-500">
              Test verified guardian commands (1-10, MENU, AUDIO, STOP) in sandbox mode without sending live WhatsApp messages, and manage handover/leave requests.
            </p>
          </div>
        </div>
      </div>

      {error && (
        <div className="rounded-lg border border-red-200 bg-red-50 p-2.5 text-xs text-red-700">
          {error}
        </div>
      )}

      <div className="grid gap-5 lg:grid-cols-2">
        {/* Dev Simulator */}
        <form onSubmit={handleSimulate} className="rounded-lg border border-slate-200 bg-slate-50 p-4 space-y-3">
          <div className="text-xs font-semibold text-slate-800">Dev Mode Command Simulator</div>
          <div className="grid gap-2 sm:grid-cols-2">
            <div>
              <label className="block text-[11px] font-semibold text-slate-600">Guardian WhatsApp Phone *</label>
              <input
                type="tel"
                required
                aria-label="Simulate guardian phone"
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
                placeholder="+919876543210"
                className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs font-mono"
              />
            </div>
            <div>
              <label className="block text-[11px] font-semibold text-slate-600">Inbound Message *</label>
              <input
                type="text"
                required
                aria-label="Simulate inbound message"
                value={messageText}
                onChange={(e) => setMessageText(e.target.value)}
                placeholder="MENU, FEES, 1, LEAVE, STOP..."
                className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs"
              />
            </div>
          </div>

          <div className="flex flex-wrap gap-1.5 text-[11px]">
            {['MENU', '1 Attendance', '2 Fees', '4 Today Study', '8 Leave', '10 Contact Tutor'].map((cmd) => (
              <button
                key={cmd}
                type="button"
                onClick={() => setMessageText(cmd.split(' ')[0])}
                className="rounded border border-slate-300 bg-white px-2 py-0.5 hover:bg-indigo-50"
              >
                {cmd}
              </button>
            ))}
          </div>

          <Button type="submit" variant="primary" size="sm" loading={busy} leftIcon={<Send className="h-3.5 w-3.5" />}>
            Run Chatbot Command
          </Button>

          {reply && (
            <div className="rounded-lg border border-emerald-200 bg-white p-3 space-y-1.5 text-xs">
              <div className="flex flex-wrap items-center gap-2">
                <StatusBadge tone={reply.guardianVerified ? 'present' : 'absent'}>
                  {reply.guardianVerified ? 'Guardian Verified' : 'Unverified'}
                </StatusBadge>
                <StatusBadge tone="finalized">{reply.command}</StatusBadge>
                {reply.studentName && <span className="font-semibold">{reply.studentName}</span>}
              </div>
              <pre className="whitespace-pre-wrap font-sans text-slate-800">{reply.replyText}</pre>
            </div>
          )}
        </form>

        {/* Handover & Leave Requests Inbox */}
        <div className="rounded-lg border border-slate-200 bg-slate-50 p-4 space-y-3">
          <div className="flex items-center justify-between text-xs font-semibold text-slate-800">
            <span>Open Handovers ({inbox?.openHandovers.length ?? 0}) &amp; Leave Requests ({inbox?.leaveRequests.length ?? 0})</span>
          </div>

          {(!inbox || (inbox.openHandovers.length === 0 && inbox.leaveRequests.length === 0)) ? (
            <p className="text-xs text-slate-500">No open parent handover or leave requests.</p>
          ) : (
            <div className="space-y-2 max-h-64 overflow-y-auto">
              {inbox.openHandovers.map((h) => (
                <div key={h.sessionId} className="rounded border border-amber-200 bg-white p-2.5 text-xs space-y-1.5">
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-semibold text-slate-900">
                      <UserCheck className="h-3.5 w-3.5 inline mr-1 text-amber-600" />
                      {h.guardianName} ({h.guardianPhone})
                    </span>
                    <Button
                      variant="secondary"
                      size="sm"
                      disabled={busy}
                      leftIcon={<CheckCircle2 className="h-3 w-3" />}
                      onClick={() => void handleResolve(h.sessionId)}
                    >
                      Resolve
                    </Button>
                  </div>
                  {h.note && <div className="text-slate-600">{h.note}</div>}
                </div>
              ))}
              {inbox.leaveRequests.map((l) => (
                <div key={l.id} className="rounded border border-slate-200 bg-white p-2.5 text-xs flex justify-between gap-2">
                  <div>
                    <strong>{l.studentName}</strong> — Leave on <span className="font-mono">{l.leaveDate}</span>
                    {l.reason && <div className="text-slate-500">{l.reason}</div>}
                  </div>
                  <StatusBadge tone="late">{l.status}</StatusBadge>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

import React from 'react';

export type BadgeTone =
  | 'present'
  | 'absent'
  | 'late'
  | 'leave'
  | 'finalized'
  | 'aiDraft'
  | 'neutral';

const TONE_STYLES: Record<BadgeTone, string> = {
  present: 'bg-[#DCFCE7] text-[#166534] border-[#86EFAC]',
  absent: 'bg-[#FEE2E2] text-[#991B1B] border-[#FCA5A5]',
  late: 'bg-[#FEF3C7] text-[#92400E] border-[#FCD34D]',
  leave: 'bg-[#E0F2FE] text-[#075985] border-[#7DD3FC]',
  finalized: 'bg-[#DBEAFE] text-[#1E40AF] border-[#93C5FD]',
  aiDraft: 'bg-[#E0E7FF] text-[#4338CA] border-dashed border-[#818CF8]',
  neutral: 'bg-[#F1F5F9] text-[#475569] border-[#CBD5E1]',
};

export function StatusBadge({
  tone,
  children,
}: {
  tone: BadgeTone;
  children: React.ReactNode;
}) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${TONE_STYLES[tone]}`}
    >
      {children}
    </span>
  );
}

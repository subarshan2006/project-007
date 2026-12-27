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
  present: 'bg-[#DCFCE7] text-[#16A34A] border-[#86EFAC]',
  absent: 'bg-[#FEE2E2] text-[#DC2626] border-[#FCA5A5]',
  late: 'bg-[#FEF3C7] text-[#D97706] border-[#FCD34D]',
  leave: 'bg-[#EEF2FF] text-[#4F46E5] border-[#C7D2FE]',
  finalized: 'bg-[#EEF2FF] text-[#4338CA] border-[#A5B4FC]',
  aiDraft: 'bg-[#EEF2FF] text-[#4338CA] border-dashed border-[#818CF8]',
  neutral: 'bg-[#F1F5F9] text-[#64748B] border-[#E2E8F0]',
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

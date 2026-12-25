const STYLES = {
  ACTIVE: 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30',
  SUCCESS: 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30',
  MATCHED: 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30',
  PAID: 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30',
  PENDING: 'bg-amber-500/15 text-amber-300 border-amber-500/30',
  PENDING_REVIEW: 'bg-amber-500/15 text-amber-300 border-amber-500/30',
  PENDING_APPROVAL: 'bg-amber-500/15 text-amber-300 border-amber-500/30',
  PROCESSING: 'bg-sky-500/15 text-sky-300 border-sky-500/30',
  REVERSED: 'bg-violet-500/15 text-violet-300 border-violet-500/30',
  FROZEN: 'bg-rose-500/15 text-rose-300 border-rose-500/30',
  FAILED: 'bg-rose-500/15 text-rose-300 border-rose-500/30',
  DISCREPANCY_FOUND: 'bg-rose-500/15 text-rose-300 border-rose-500/30',
  SUSPENDED: 'bg-rose-500/15 text-rose-300 border-rose-500/30',
  CANCELLED: 'bg-slate-500/15 text-slate-300 border-slate-500/30',
  CLOSED: 'bg-slate-500/15 text-slate-300 border-slate-500/30',
};

export function StatusBadge({ status }) {
  const cls = STYLES[status] || 'bg-slate-700/40 text-slate-300 border-slate-600/40';
  return (
    <span className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold tracking-wide ${cls}`}>
      {String(status || 'UNKNOWN').replaceAll('_', ' ')}
    </span>
  );
}

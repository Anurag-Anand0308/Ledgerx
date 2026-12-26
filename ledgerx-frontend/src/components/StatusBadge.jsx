const STYLES = {
  ACTIVE: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  SUCCESS: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  MATCHED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  PAID: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  PENDING: 'bg-amber-50 text-amber-800 border-amber-200',
  PENDING_REVIEW: 'bg-amber-50 text-amber-800 border-amber-200',
  PENDING_APPROVAL: 'bg-amber-50 text-amber-800 border-amber-200',
  PROCESSING: 'bg-blue-50 text-blue-700 border-blue-200',
  REVERSED: 'bg-violet-50 text-violet-700 border-violet-200',
  FROZEN: 'bg-rose-50 text-rose-700 border-rose-200',
  FAILED: 'bg-rose-50 text-rose-700 border-rose-200',
  DISCREPANCY_FOUND: 'bg-rose-50 text-rose-700 border-rose-200',
  SUSPENDED: 'bg-rose-50 text-rose-700 border-rose-200',
  CANCELLED: 'bg-slate-100 text-slate-600 border-slate-200',
  CLOSED: 'bg-slate-100 text-slate-600 border-slate-200',
};

export function StatusBadge({ status }) {
  const cls = STYLES[status] || 'bg-slate-100 text-slate-700 border-slate-200';
  return (
    <span className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold tracking-wide ${cls}`}>
      {String(status || 'UNKNOWN').replaceAll('_', ' ')}
    </span>
  );
}

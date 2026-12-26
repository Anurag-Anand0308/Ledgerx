export function formatInr(amountStr) {
  if (amountStr === null || amountStr === undefined || amountStr === '') {
    return '₹0.00';
  }
  const num = Number(amountStr);
  if (Number.isNaN(num)) {
    return `₹${amountStr}`;
  }
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(num);
}

export function formatIst(isoString) {
  if (!isoString) {
    return '—';
  }
  return new Intl.DateTimeFormat('en-IN', {
    timeZone: 'Asia/Kolkata',
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(new Date(isoString));
}

/**
 * Returns { text, className, direction } for wallet-perspective money flow.
 * FAILED / PENDING_REVIEW transactions stay neutral since no funds moved.
 */
export function getSignedAmountDisplay(tx, viewerWalletCode) {
  const base = formatInr(tx?.amount);
  if (!tx || tx.status === 'FAILED' || tx.status === 'PENDING_REVIEW') {
    return { text: base, className: 'text-slate-400', direction: 'none' };
  }

  let direction = 'none';
  if (viewerWalletCode) {
    if (tx.targetWalletCode === viewerWalletCode && tx.sourceWalletCode !== viewerWalletCode) {
      direction = 'in';
    } else if (tx.sourceWalletCode === viewerWalletCode && tx.targetWalletCode !== viewerWalletCode) {
      direction = 'out';
    }
  } else if (tx.type === 'DEPOSIT') {
    direction = 'in';
  } else if (tx.type === 'WITHDRAWAL') {
    direction = 'out';
  }

  if (direction === 'in') {
    return { text: `+ ${base}`, className: 'text-emerald-600', direction };
  }
  if (direction === 'out') {
    return { text: `\u2212 ${base}`, className: 'text-rose-600', direction };
  }
  return { text: base, className: 'text-slate-900', direction: 'none' };
}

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

function firstName(name, fallback) {
  const trimmed = (name || '').trim();
  if (!trimmed) return fallback;
  return trimmed.split(/\s+/)[0];
}

/**
 * Human-readable "who & why" headline for transaction lists and receipts.
 * Falls back gracefully to wallet code / type when display names are unavailable.
 */
export function getTransactionHeadline(tx, viewerWalletCode) {
  if (!tx) return 'Transaction';

  const srcName = tx.sourceDisplayName || tx.sourceWalletCode || 'System';
  const tgtName = tx.targetDisplayName || tx.targetWalletCode || 'System';
  const isOutgoing = viewerWalletCode && tx.sourceWalletCode === viewerWalletCode && tx.targetWalletCode !== viewerWalletCode;
  const isIncoming = viewerWalletCode && tx.targetWalletCode === viewerWalletCode && tx.sourceWalletCode !== viewerWalletCode;

  switch (tx.type) {
    case 'DEPOSIT':
      return 'Deposit to Wallet';
    case 'WITHDRAWAL':
      return 'Withdrawal';
    case 'P2P_TRANSFER':
      if (isOutgoing) return `Sent to ${firstName(tx.targetDisplayName, tx.targetWalletCode || 'Recipient')}`;
      if (isIncoming) return `Received from ${firstName(tx.sourceDisplayName, tx.sourceWalletCode || 'Sender')}`;
      return `${firstName(srcName, 'Sender')} \u2192 ${firstName(tgtName, 'Recipient')}`;
    case 'MERCHANT_PAYMENT':
      if (isOutgoing) return `Paid to ${tx.targetDisplayName || tx.targetWalletCode || 'Merchant'}`;
      if (isIncoming) return `Payment from ${firstName(tx.sourceDisplayName, tx.sourceWalletCode || 'Customer')}`;
      return `${firstName(srcName, 'Customer')} \u2192 ${tgtName}`;
    case 'REFUND':
      if (isIncoming) return `Refund from ${tx.sourceDisplayName || tx.sourceWalletCode || 'Merchant'}`;
      if (isOutgoing) return `Refund to ${firstName(tx.targetDisplayName, tx.targetWalletCode || 'Customer')}`;
      return `Refund: ${srcName} \u2192 ${firstName(tgtName, 'Customer')}`;
    case 'REVERSAL':
      if (isIncoming) return `Reversal from ${tx.sourceDisplayName || 'System'}`;
      if (isOutgoing) return `Reversal to ${firstName(tx.targetDisplayName, 'Customer')}`;
      return 'Reversal';
    default:
      return String(tx.type || 'Transaction').replaceAll('_', ' ');
  }
}

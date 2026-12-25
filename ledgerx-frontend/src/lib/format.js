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

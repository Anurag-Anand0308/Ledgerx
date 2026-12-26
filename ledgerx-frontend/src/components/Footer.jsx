export function Footer() {
  const year = new Date().getFullYear();

  return (
    <footer className="border-t border-slate-200 bg-white py-4 text-xs text-slate-500">
      <div className="mx-auto flex max-w-7xl flex-col items-center justify-between gap-2 px-4 sm:flex-row sm:px-6">
        <p>&copy; {year} <span className="font-semibold text-slate-700">LedgerX</span>. All rights reserved.</p>
        <p className="text-slate-400">Educational portfolio project &middot; Simulated INR funds only</p>
      </div>
    </footer>
  );
}

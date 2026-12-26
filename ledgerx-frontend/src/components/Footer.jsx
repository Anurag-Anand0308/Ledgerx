export function Footer() {
  const year = new Date().getFullYear();

  return (
    <footer className="border-t border-slate-800/80 bg-slate-950/90 py-4 text-xs text-slate-500">
      <div className="mx-auto flex max-w-7xl flex-col items-center justify-between gap-2 px-4 sm:flex-row sm:px-6">
        <p>&copy; {year} LedgerX. All rights reserved.</p>
        <p className="text-slate-600">Educational portfolio project &middot; Simulated INR funds only</p>
      </div>
    </footer>
  );
}

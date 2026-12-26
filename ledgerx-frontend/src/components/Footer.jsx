export function Footer() {
  const year = new Date().getFullYear();

  return (
    <footer className="border-t border-obsidian-700/80 bg-obsidian-950/90 py-4 text-xs text-ivory-400">
      <div className="mx-auto flex max-w-7xl flex-col items-center justify-between gap-2 px-4 sm:flex-row sm:px-6">
        <p>&copy; {year} <span className="text-gold-400/90">LedgerX</span>. All rights reserved.</p>
        <p className="text-ivory-600">Educational portfolio project &middot; Simulated INR funds only</p>
      </div>
    </footer>
  );
}

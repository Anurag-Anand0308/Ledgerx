import { History, LogOut, ShieldCheck, Store, UserCircle2, Wallet } from 'lucide-react';
import { NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { Footer } from './Footer';

export function AppLayout({ children }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = async () => {
    await logout();
    navigate('/login');
  };

  const navItems =
    user?.role === 'CUSTOMER'
      ? [
          { to: '/dashboard', label: 'Wallet Dashboard', icon: Wallet },
          { to: '/transactions', label: 'Transaction History', icon: History },
        ]
      : user?.role === 'MERCHANT'
        ? [
            { to: '/merchant', label: 'Merchant Console', icon: Store },
            { to: '/transactions', label: 'Transaction History', icon: History },
          ]
        : [{ to: '/admin', label: 'Admin Console', icon: ShieldCheck }];

  return (
    <div className="flex min-h-screen flex-col bg-slate-50 text-slate-900">
      <header className="sticky top-0 z-30 border-b border-slate-200 bg-white/95 backdrop-blur">
        <div className="mx-auto flex max-w-7xl items-center justify-between px-4 py-3.5 sm:px-6">
          <div className="flex items-center gap-6">
            <div className="flex items-center gap-2.5">
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-blue-600 shadow-sm">
                <Wallet className="h-5 w-5 text-white" />
              </div>
              <div>
                <p className="text-base font-bold tracking-tight text-slate-900">LedgerX</p>
                <p className="text-[10px] font-medium uppercase tracking-widest text-slate-500">INR Simulated Wallet</p>
              </div>
            </div>

            <nav className="hidden items-center gap-1.5 sm:flex">
              {navItems.map(({ to, label, icon: Icon }) => (
                <NavLink
                  key={to}
                  to={to}
                  className={({ isActive }) =>
                    `inline-flex items-center gap-2 rounded-lg px-3 py-1.5 text-sm font-medium transition ${
                      isActive
                        ? 'bg-blue-50 text-blue-700 ring-1 ring-blue-200'
                        : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                    }`
                  }
                >
                  <Icon className="h-4 w-4" />
                  {label}
                </NavLink>
              ))}
            </nav>
          </div>

          <div className="flex items-center gap-3">
            <NavLink
              to="/profile"
              className={({ isActive }) =>
                `flex items-center gap-2.5 rounded-xl px-2.5 py-1.5 text-right transition ${
                  isActive ? 'bg-blue-50 ring-1 ring-blue-200' : 'hover:bg-slate-100'
                }`
              }
              title="View and edit profile"
            >
              <div className="hidden sm:block">
                <p className="text-sm font-semibold text-slate-900">{user?.fullName}</p>
                <p className="text-xs text-slate-500">{user?.role}</p>
              </div>
              <UserCircle2 className="h-6 w-6 text-blue-600" />
            </NavLink>
            <button onClick={handleLogout} className="lx-btn-secondary !px-3 !py-2">
              <LogOut className="h-4 w-4" />
              <span className="hidden sm:inline">Sign Out</span>
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto w-full max-w-7xl flex-1 px-4 py-6 sm:px-6">{children}</main>
      <Footer />
    </div>
  );
}

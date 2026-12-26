/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{js,jsx}'],
  theme: {
    extend: {
      colors: {
        bank: {
          50: '#EFF6FF',
          100: '#DBEAFE',
          200: '#BFDBFE',
          500: '#3B82F6',
          600: '#2563EB', // Primary Royal Blue
          700: '#1D4ED8', // Hover
          800: '#1E40AF', // Active / Pressed
        },
        canvas: '#F8FAFC',
        surface: '#FFFFFF',
      },
    },
  },
  plugins: [],
};

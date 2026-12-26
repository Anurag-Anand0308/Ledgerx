/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{js,jsx}'],
  theme: {
    extend: {
      colors: {
        obsidian: {
          950: '#0C0C0D', // Primary background
          900: '#111113', // Recessed / input surface
          850: '#161618', // Card surface
          800: '#1D1D21', // Elevated / hover surface
          700: '#2B2B2F', // Subtle border
          600: '#3A3A40', // Strong border
        },
        gold: {
          300: '#ECD08C',
          400: '#E2BA6A', // Hover
          500: '#D4A853', // Primary accent
          600: '#B88F3F', // Pressed
          700: '#8F6D2C',
        },
        ivory: {
          50: '#FAF9F6',  // Primary text
          200: '#DCDAD3', // Secondary bright text
          400: '#9E9D99', // Muted text
          500: '#7C7B77', // Subtle label text
          600: '#5C5B57', // Tertiary / placeholder text
        },
      },
    },
  },
  plugins: [],
};

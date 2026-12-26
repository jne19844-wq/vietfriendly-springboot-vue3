/** @type {import('tailwindcss').Config} */
export default {
  content: [
    './index.html',
    './src/**/*.{vue,js,ts,jsx,tsx}'
  ],
  theme: {
    extend: {
      textColor: {
        jade: 'rgb(var(--vf-accent) / <alpha-value>)'
      },
      backgroundColor: { ink: '#1B3930' },
      colors: {
        paper: 'rgb(var(--vf-paper) / <alpha-value>)',
        cream: 'rgb(var(--vf-cream) / <alpha-value>)',
        ink: 'rgb(var(--vf-ink) / <alpha-value>)',
        muted: 'rgb(var(--vf-muted) / <alpha-value>)',
        line: 'rgb(var(--vf-line) / <alpha-value>)',
        jade: '#135A4B',
        pine: '#0B483B',
        mint: 'rgb(var(--vf-mint) / <alpha-value>)',
        linen: 'rgb(var(--vf-linen) / <alpha-value>)',
        brand: {
          50: '#fff1f2',
          100: '#ffe4e6',
          500: '#f43f5e',
          600: '#e11d48',
          700: '#be123c'
        }
      }
    }
  },
  plugins: []
};

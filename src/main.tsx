import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App';
import './styles.css';

// Old WebView safety: crypto.randomUUID may be missing.
if (!(globalThis.crypto as any)?.randomUUID) {
  (globalThis.crypto as any).randomUUID = () =>
    'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
      const r = (Math.random() * 16) | 0;
      return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
    });
}
window.addEventListener('error', (e) => {
  const el = document.getElementById('root');
  if (el && !el.hasChildNodes()) el.innerHTML = '<pre style="padding:20px;white-space:pre-wrap">' + String(e.message) + '</pre>';
});
createRoot(document.getElementById('root')!).render(
  <StrictMode><App /></StrictMode>,
);

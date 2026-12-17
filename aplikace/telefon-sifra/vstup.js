// AES-GCM bez WebCrypto: prohlížeč ho na adrese http:// nenabízí.
import { gcm } from '@noble/ciphers/aes.js';
const b64 = b => btoa(String.fromCharCode(...b)), zb64 = s => Uint8Array.from(atob(s), z => z.charCodeAt(0)), t = s => new TextEncoder().encode(s);
export const klic = s => zb64(s.replace(/-/g, '+').replace(/_/g, '/'));
export function zavri(k, ucel, text, iv = crypto.getRandomValues(new Uint8Array(12))) { const c = gcm(k, iv, t(ucel)).encrypt(t(text)), v = new Uint8Array(12 + c.length); v.set(iv); v.set(c, 12); return kusy(v); }
export const otevri = (k, ucel, s) => { const v = zb64(s); return new TextDecoder().decode(gcm(k, v.subarray(0, 12), t(ucel)).decrypt(v.subarray(12))); };
// Dlouhé pole by se do fromCharCode najednou nevešlo.
const kusy = v => { let s = ''; for (let i = 0; i < v.length; i += 8192) s += String.fromCharCode(...v.subarray(i, i + 8192)); return btoa(s); };

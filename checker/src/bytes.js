export const utf8 = s => new TextEncoder().encode(s);
export const hex = b => Array.from(b, x => x.toString(16).padStart(2, '0')).join('');
export const unhex = s => Uint8Array.from(s.match(/../g) ?? [], x => parseInt(x, 16));
export const concat = (...a) => { const o = new Uint8Array(a.reduce((n, x) => n + x.length, 0)); let i = 0; for (const x of a) { o.set(x, i); i += x.length; } return o; };
export const equal = (a, b) => a.length === b.length && a.every((x, i) => x === b[i]);
export const unb64 = s => {
  if (typeof s !== 'string' || !/^[A-Za-z0-9+/]*={0,2}$/.test(s)) throw new Error('bad base64');
  return Uint8Array.from(atob(s), c => c.charCodeAt(0));
};
export const sha256 = async b => new Uint8Array(await crypto.subtle.digest('SHA-256', b));

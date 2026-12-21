import roots from './google-roots.json' with { type: 'json' };
import revoked from './revoked.json' with { type: 'json' };
import app from './app-identity.json' with { type: 'json' };
import { unb64 } from './bytes.js';
export const policy = {
  roots: roots.map(p => unb64(p.replace(/-----[^-]+-----|\s/g, ''))),
  revoked: new Set(revoked.serials), revokedAsOf: revoked.asOf, app,
};

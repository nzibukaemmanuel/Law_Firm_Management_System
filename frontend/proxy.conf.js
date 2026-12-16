/**
 * Where `ng serve` forwards /api calls. In order: LEXORA_API (a full address), else SERVER_PORT from the repository's
 * `.env` (the same file the backend reads, so the two cannot disagree), else http://localhost:8081.
 *   PowerShell:  $env:LEXORA_API = "http://localhost:8085"; npx ng serve
 */
const fs = require('fs');
const path = require('path');

function portFromEnvFile() {
  try {
    const text = fs.readFileSync(path.join(__dirname, '..', '.env'), 'utf8');
    const m = text.match(/^\s*SERVER_PORT\s*=\s*(\d+)\s*$/m);
    return m ? m[1] : null;
  } catch {
    return null;
  }
}

const port = portFromEnvFile();
const target = process.env.LEXORA_API || `http://localhost:${port || 8081}`;
console.log(`[lexora] /api is forwarded to ${target}`);

module.exports = {
  '/api': { target, secure: false },
};

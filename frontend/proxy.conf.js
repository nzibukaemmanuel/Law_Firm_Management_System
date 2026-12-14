/**
 * Where `ng serve` forwards /api calls. Set LEXORA_API to point at an API that is not on the default port, e.g.
 *   PowerShell:  $env:LEXORA_API = "http://localhost:8085"; npx ng serve
 *   bash:        LEXORA_API=http://localhost:8085 npx ng serve
 */
const target = process.env.LEXORA_API || 'http://localhost:8081';

module.exports = {
  '/api': { target, secure: false },
};

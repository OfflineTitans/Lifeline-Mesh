'use strict';
// Prints the responder public key (and creates backend/keys.json if missing). Never commit keys.json.
const path = require('path');
const lib = require('../lib');
const keys = lib.loadOrCreateKeys(path.join(__dirname, '..', 'keys.json'));
console.log('Responder public key (paste into the phones: Settings > Responder public key):\n');
console.log(lib.responderPublicKey(keys));
console.log('\nPrivate keys stay in backend/keys.json (mode 600). Do not share or commit them.');

import admin from 'firebase-admin';
import fs from 'node:fs';
import path from 'node:path';

let initialized = false;

export function getFirebaseAdmin() {
  if (!initialized) {
    const databaseURL =
      process.env.FIREBASE_DATABASE_URL ||
      'https://meet-social-media-india-default-rtdb.firebaseio.com';
    const credPath =
      process.env.GOOGLE_APPLICATION_CREDENTIALS ||
      (fs.existsSync(path.resolve('./secrets/service-account.json'))
        ? './secrets/service-account.json'
        : null);

    if (credPath && fs.existsSync(path.resolve(credPath))) {
      const serviceAccount = JSON.parse(fs.readFileSync(path.resolve(credPath), 'utf8'));
      admin.initializeApp({
        credential: admin.credential.cert(serviceAccount),
        databaseURL,
      });
    } else if (process.env.FIREBASE_SERVICE_ACCOUNT_JSON) {
      const serviceAccount = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT_JSON);
      admin.initializeApp({
        credential: admin.credential.cert(serviceAccount),
        databaseURL,
      });
    } else {
      admin.initializeApp({
        credential: admin.credential.applicationDefault(),
        databaseURL,
      });
    }
    initialized = true;
  }
  return admin;
}

export function getRtdb() {
  return getFirebaseAdmin().database();
}

export function getMessaging() {
  return getFirebaseAdmin().messaging();
}

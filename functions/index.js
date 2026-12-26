// Svartå FBK – hälytyssovelluksen palvelintoiminnot.
// Toiminnot: päällikön testihälytys kaikille puhelimille ja ilmoitus ylläpitäjälle uudesta hyväksyntäpyynnöstä.
// Testiviesti on keksitty esimerkki, ei oikean hälytyksen sisältöä.
const { onDocumentCreated, onDocumentWritten } = require("firebase-functions/v2/firestore");
const { setGlobalOptions } = require("firebase-functions/v2");
const admin = require("firebase-admin");

admin.initializeApp();
setGlobalOptions({ region: "europe-north1", maxInstances: 2 });

exports.testihalytys = onDocumentCreated("testAlarms/{id}", async (event) => {
  const snap = event.data;
  if (!snap) return;
  const d = snap.data() || {};
  await admin.messaging().send({
    topic: "halytys",
    data: { type: "test", text: String(d.text || ""), sentAt: String(Date.now()) },
    android: { priority: "high", ttl: 10 * 60 * 1000 },
  });
  await snap.ref.delete();
});

// Uusi puhelin pyytää hyväksyntää: ilmoitus ylläpitäjien puhelimiin. Mukana vain pyydetty kutsumanimi.
exports.hyvaksyntapyynto = onDocumentWritten("devices/{uid}", async (event) => {
  const before = event.data && event.data.before && event.data.before.exists ? event.data.before.data() : null;
  const after = event.data && event.data.after && event.data.after.exists ? event.data.after.data() : null;
  if (!after || after.approved) return;
  const newRequest = !before || before.approved ||
    String(before.requestedAt && before.requestedAt.toMillis ? before.requestedAt.toMillis() : "") !==
    String(after.requestedAt && after.requestedAt.toMillis ? after.requestedAt.toMillis() : "");
  if (!newRequest) return;
  await admin.messaging().send({
    topic: "yllapito",
    data: { type: "approval", name: String(after.requestedName || "") },
    android: { priority: "high", ttl: 24 * 60 * 60 * 1000 },
  });
});

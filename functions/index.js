// Svartå FBK – hälytyssovelluksen palvelintoiminnot.
// Ainoa toiminto: päällikön testihälytys kaikille puhelimille.
// Testiviesti on keksitty esimerkki, ei oikean hälytyksen sisältöä.
const { onDocumentCreated } = require("firebase-functions/v2/firestore");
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

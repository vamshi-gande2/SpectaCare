/**
 * Optional free Firebase Cloud Function (Spark / Node.js) relay for SpectaCare Phase 4.
 * Receives anonymized missed-reminder count + topic name (zero camera images or PII)
 * and publishes a push notification to the subscribed family companion topic.
 */
const { onRequest } = require("firebase-functions/v2/https");
const admin = require("firebase-admin");

admin.initializeApp();

exports.sendSpectaCareFamilyAlert = onRequest(async (req, res) => {
  if (req.method !== "POST") {
    res.status(405).json({ error: "Method not allowed" });
    return;
  }

  const { topic, memberName, consecutiveMissed, message } = req.body || {};
  if (!topic || !/^spectacare_family_[a-z0-9._~%-]+$/.test(topic)) {
    res.status(400).json({ error: "Invalid topic" });
    return;
  }

  const title = "SpectaCare Family Reminder";
  const body =
    message ||
    `SpectaCare alert for ${memberName || "Family Member"}: ${consecutiveMissed || 1} consecutive reminders missed.`;

  await admin.messaging().send({
    topic,
    notification: { title, body },
    data: {
      title,
      message: body,
      consecutiveMissed: String(consecutiveMissed || 1),
    },
  });

  res.status(200).json({ status: "sent", topic });
});

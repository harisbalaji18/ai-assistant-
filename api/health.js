"use strict";

module.exports = async function handler(req, res) {
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({ error: "Method not allowed" });
  }

  const configured = Boolean(
    process.env.GEMINI_API_KEY && process.env.GEMINI_API_KEY.trim().length > 0
  );

  res.setHeader("Cache-Control", "no-store");
  return res.status(200).json({
    ok: true,
    aiConfigured: configured,
    appVersion: "1.3",
    apkPath: "/downloads/Voxa-v1.3.apk",
    apkSizeLabel: "26.5 MB",
    firebaseWebConfig: {
      apiKey:
        process.env.FIREBASE_WEB_API_KEY ||
        "AIzaSyBFOATXb0zHKX1QTbDFdl2UQUS1hj72xLM",
      authDomain:
        process.env.FIREBASE_AUTH_DOMAIN ||
        "gen-lang-client-0327028539.firebaseapp.com",
      projectId:
        process.env.FIREBASE_PROJECT_ID || "gen-lang-client-0327028539",
      storageBucket:
        process.env.FIREBASE_STORAGE_BUCKET ||
        "gen-lang-client-0327028539.firebasestorage.app",
      messagingSenderId:
        process.env.FIREBASE_MESSAGING_SENDER_ID || "577022421772",
      databaseId:
        process.env.FIREBASE_DATABASE_ID ||
        "ai-studio-android-voxa-1b17f0ec-0f54-4f9e-859b-093cb94c307b",
    },
  });
};
